package com.example.fc.mysql.service;

import com.example.fc.mysql.DatabaseManager;
import com.example.fc.mysql.dao.UserDAO;
import com.example.fc.mysql.model.User;
import com.example.util.JwtUtil;


import java.sql.*;
import java.util.UUID;

/**
 * 扫码登录服务
 * 支持 Web 端生成二维码，手机小程序扫码确认登录
 */
public class QrcodeAuthService {
    
    // 二维码有效期（分钟）
    private static final int QRCODE_EXPIRE_MINUTES = 5;
    
    // 默认FC基础URL
    private static final String DEFAULT_BASE_URL = "https://fc-wechn-be-api-shktbiwkyf.cn-shenzhen.fcapp.run";
    
    // 状态常量
    public static final int STATUS_PENDING = 0;     // 待扫码
    public static final int STATUS_SCANNED = 1;     // 已扫码待确认
    public static final int STATUS_CONFIRMED = 2;   // 已确认
    public static final int STATUS_EXPIRED = 3;     // 已过期
    
    private final UserDAO userDAO;
    
    public QrcodeAuthService() {
        this.userDAO = new UserDAO();
    }
    
    /**
     * 生成登录二维码
     * @return JSON: {"ticket": "xxx", "qr_content": "xxx"}
     */
    public String createQrCode(String platform) {
        String ticket = UUID.randomUUID().toString().replace("-", "");
        Timestamp expireAt = new Timestamp(System.currentTimeMillis() + QRCODE_EXPIRE_MINUTES * 60 * 1000L);
        
        // 获取基础URL
        String baseUrl = getBaseUrl();
        String qrContent = baseUrl + "/api/auth/qrcode/scan?ticket=" + ticket;
        
        // 保存到数据库
        String sql = "INSERT INTO login_qrcode (ticket, status, platform, expire_at) VALUES (?, 0, ?, ?)";
        try (Connection conn = DatabaseManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, ticket);
            stmt.setString(2, platform != null ? platform : "web");
            stmt.setTimestamp(3, expireAt);
            stmt.executeUpdate();
            
            // 返回JSON
            StringBuilder json = new StringBuilder();
            json.append("{");
            json.append("\"ticket\":\"").append(ticket).append("\",");
            json.append("\"qr_content\":\"").append(qrContent).append("\",");
            json.append("\"expire_in\":").append(QRCODE_EXPIRE_MINUTES * 60);
            json.append("}");
            return json.toString();
            
        } catch (SQLException e) {
            System.err.println("createQrCode error: " + e.getMessage());
            return "{\"error\":\"创建二维码失败\"}";
        }
    }
    
    /**
     * 查询二维码状态
     * @param ticket 二维码凭证
     * @return JSON 状态信息
     */
    public String checkQrCodeStatus(String ticket) {
        if (ticket == null || ticket.isEmpty()) {
            return "{\"error\":\"ticket不能为空\"}";
        }
        
        String sql = "SELECT * FROM login_qrcode WHERE ticket = ?";
        try (Connection conn = DatabaseManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, ticket);
            try (ResultSet rs = stmt.executeQuery()) {
                if (!rs.next()) {
                    return "{\"status\":3,\"message\":\"二维码不存在\"}";
                }
                
                int status = rs.getInt("status");
                Timestamp expireAt = rs.getTimestamp("expire_at");
                Long userId = rs.getObject("user_id") != null ? rs.getLong("user_id") : null;
                
                // 检查是否过期（如果状态还是0且已过有效期）
                if (status == 0 && expireAt != null && expireAt.getTime() < System.currentTimeMillis()) {
                    // 更新状态为过期
                    updateStatus(ticket, STATUS_EXPIRED);
                    return "{\"status\":3,\"message\":\"二维码已过期\"}";
                }
                
                StringBuilder json = new StringBuilder();
                json.append("{");
                json.append("\"status\":").append(status).append(",");
                json.append("\"ticket\":\"").append(ticket).append("\",");
                
                // 根据状态返回不同信息
                switch (status) {
                    case STATUS_PENDING:
                        json.append("\"message\":\"待扫码\"");
                        break;
                    case STATUS_SCANNED:
                        json.append("\"message\":\"已扫码，请确认\"");
                        // 返回扫码者昵称（不暴露完整用户信息）
                        if (userId != null) {
                            User user = userDAO.getUserById(userId);
                            if (user != null) {
                                String nickname = user.getNickname() != null ? user.getNickname() : "微信用户";
                                json.append(",\"scanner_nickname\":\"").append(escapeJson(nickname)).append("\"");
                            }
                        }
                        break;
                    case STATUS_CONFIRMED:
                        json.append("\"message\":\"已确认\"");
                        // 生成 JWT 并返回
                        if (userId != null) {
                            User user = userDAO.getUserById(userId);
                            if (user != null) {
                                String platform = rs.getString("platform");
                                String token = JwtUtil.generateToken(userId, user.getUsername(), platform != null ? platform : "web");
                                json.append(",\"token\":\"").append(token).append("\",");
                                json.append("\"user\":").append(user.toSecureJson());
                            }
                        }
                        break;
                    case STATUS_EXPIRED:
                        json.append("\"message\":\"已过期\"");
                        break;
                    default:
                        json.append("\"message\":\"未知状态\"");
                        break;
                }
                
                json.append("}");
                return json.toString();
                
            }
        } catch (SQLException e) {
            System.err.println("checkQrCodeStatus error: " + e.getMessage());
            return "{\"error\":\"查询状态失败\"}";
        }
    }
    
    /**
     * 手机扫码（需要已登录）
     * @param ticket 二维码凭证
     * @param authHeader Authorization header (Bearer token)
     * @return JSON 结果
     */
    public String scanQrCode(String ticket, String authHeader) {
        if (ticket == null || ticket.isEmpty()) {
            return "{\"error\":\"ticket不能为空\"}";
        }
        
        // 从 token 获取用户ID
        String token = JwtUtil.extractTokenFromHeader(authHeader);
        if (token == null) {
            return "{\"error\":\"未登录或token无效\"}";
        }
        
        Long userId = JwtUtil.getUserIdFromToken(token);
        if (userId == null) {
            return "{\"error\":\"token解析失败\"}";
        }
        
        // 检查二维码状态
        String sql = "SELECT * FROM login_qrcode WHERE ticket = ?";
        try (Connection conn = DatabaseManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, ticket);
            try (ResultSet rs = stmt.executeQuery()) {
                if (!rs.next()) {
                    return "{\"error\":\"二维码不存在\"}";
                }
                
                int status = rs.getInt("status");
                Timestamp expireAt = rs.getTimestamp("expire_at");
                
                // 检查是否过期
                if (expireAt != null && expireAt.getTime() < System.currentTimeMillis()) {
                    updateStatus(ticket, STATUS_EXPIRED);
                    return "{\"error\":\"二维码已过期\"}";
                }
                
                // 检查状态是否正确（只有待扫码才能扫码）
                if (status != STATUS_PENDING) {
                    if (status == STATUS_SCANNED) {
                        return "{\"error\":\"二维码已被其他设备扫码\"}";
                    }
                    return "{\"error\":\"二维码状态不正确\"}";
                }
                
                // 关联用户并更新状态
                return updateQrCodeWithUser(ticket, userId, STATUS_SCANNED);
                
            }
        } catch (SQLException e) {
            System.err.println("scanQrCode error: " + e.getMessage());
            return "{\"error\":\"扫码失败\"}";
        }
    }
    
    /**
     * 确认登录（手机端）
     * @param ticket 二维码凭证
     * @param authHeader Authorization header
     * @return JSON 结果
     */
    public String confirmQrCode(String ticket, String authHeader) {
        if (ticket == null || ticket.isEmpty()) {
            return "{\"error\":\"ticket不能为空\"}";
        }
        
        // 从 token 获取用户ID
        String token = JwtUtil.extractTokenFromHeader(authHeader);
        if (token == null) {
            return "{\"error\":\"未登录或token无效\"}";
        }
        
        Long userId = JwtUtil.getUserIdFromToken(token);
        if (userId == null) {
            return "{\"error\":\"token解析失败\"}";
        }
        
        // 检查二维码状态
        String sql = "SELECT * FROM login_qrcode WHERE ticket = ?";
        try (Connection conn = DatabaseManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, ticket);
            try (ResultSet rs = stmt.executeQuery()) {
                if (!rs.next()) {
                    return "{\"error\":\"二维码不存在\"}";
                }
                
                int status = rs.getInt("status");
                Timestamp expireAt = rs.getTimestamp("expire_at");
                
                // 检查是否过期
                if (expireAt != null && expireAt.getTime() < System.currentTimeMillis()) {
                    updateStatus(ticket, STATUS_EXPIRED);
                    return "{\"error\":\"二维码已过期\"}";
                }
                
                // 检查状态（必须是已扫码状态才能确认）
                if (status != STATUS_SCANNED) {
                    return "{\"error\":\"请先扫码后再确认\"}";
                }
                
                // 关联用户并更新状态为已确认
                return updateQrCodeWithUser(ticket, userId, STATUS_CONFIRMED);
                
            }
        } catch (SQLException e) {
            System.err.println("confirmQrCode error: " + e.getMessage());
            return "{\"error\":\"确认失败\"}";
        }
    }
    
    /**
     * 更新二维码状态和关联用户
     */
    private String updateQrCodeWithUser(String ticket, Long userId, int status) {
        String sql = "UPDATE login_qrcode SET status = ?, user_id = ?, updated_at = NOW() WHERE ticket = ?";
        try (Connection conn = DatabaseManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, status);
            stmt.setLong(2, userId);
            stmt.setString(3, ticket);
            int updated = stmt.executeUpdate();
            
            if (updated > 0) {
                if (status == STATUS_CONFIRMED) {
                    // 已确认，生成JWT返回
                    User user = userDAO.getUserById(userId);
                    if (user != null) {
                        String token = JwtUtil.generateToken(userId, user.getUsername(), "web");
                        StringBuilder json = new StringBuilder();
                        json.append("{");
                        json.append("\"success\":true,");
                        json.append("\"message\":\"登录成功\",");
                        json.append("\"token\":\"").append(token).append("\",");
                        json.append("\"user\":").append(user.toSecureJson());
                        json.append("}");
                        return json.toString();
                    }
                }
                return "{\"success\":true,\"message\":\"" + (status == STATUS_SCANNED ? "扫码成功" : "确认成功") + "\"}";
            } else {
                return "{\"error\":\"更新失败\"}";
            }
        } catch (SQLException e) {
            System.err.println("updateQrCodeWithUser error: " + e.getMessage());
            return "{\"error\":\"更新失败\"}";
        }
    }
    
    /**
     * 更新二维码状态
     */
    private void updateStatus(String ticket, int status) {
        String sql = "UPDATE login_qrcode SET status = ?, updated_at = NOW() WHERE ticket = ?";
        try (Connection conn = DatabaseManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, status);
            stmt.setString(2, ticket);
            stmt.executeUpdate();
        } catch (SQLException e) {
            System.err.println("updateStatus error: " + e.getMessage());
        }
    }
    
    /**
     * 获取基础URL
     */
    private String getBaseUrl() {
        String baseUrl = System.getenv("APP_BASE_URL");
        return baseUrl != null && !baseUrl.isEmpty() ? baseUrl : DEFAULT_BASE_URL;
    }
    
    /**
     * JSON 字符串转义
     */
    private String escapeJson(String str) {
        if (str == null) return "";
        return str.replace("\\", "\\\\")
                  .replace("\"", "\\\"")
                  .replace("\n", "\\n")
                  .replace("\r", "\\r")
                  .replace("\t", "\\t");
    }
}
