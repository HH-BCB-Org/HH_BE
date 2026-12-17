package com.example.fc.mysql.service;

import com.example.fc.mysql.dao.UserDAO;
import com.example.fc.mysql.model.User;
import com.example.util.JwtUtil;

import java.sql.SQLException;

/**
 * 短信认证服务 v2（适配新体系 users 表 + JWT）
 * 
 * 注意：此服务依赖 SmsService 的 sendSmsCode 和 verifySmsCode 方法
 * SmsService 保持不变（已使用 dypnsapi 版本）
 */
public class SmsAuthService {
    
    private final UserDAO userDAO;
    private final SmsService smsService;
    
    public SmsAuthService() {
        this.userDAO = new UserDAO();
        this.smsService = new SmsService();
    }
    
    /**
     * 发送短信验证码
     * @param phone 手机号
     * @return JSON 结果
     */
    public String sendCode(String phone) {
        return smsService.sendSmsCode(phone);
    }
    
    /**
     * 短信验证码登录
     * @param phone 手机号
     * @param code 验证码
     * @param platform 平台标识 (wechat_mini/web/app)
     * @return JSON: {token, user}
     */
    public String smsLogin(String phone, String code, String platform) throws SQLException {
        // 1. 验证验证码
        boolean verified = smsService.verifySmsCode(phone, code);
        if (!verified) {
            return "{\"error\":\"验证码错误或已过期\"}";
        }
        
        // 2. 查找或创建用户
        User user = userDAO.getUserByPhone(phone);
        boolean isNewUser = false;
        
        if (user == null) {
            // 新用户自动注册
            user = new User();
            user.setPhone(phone);
            user.setUsername(UserDAO.generateUsername(phone));
            user.setNickname(UserDAO.generateNickname(phone));
            user.setPoints(0);
            user.setStatus(0);
            user.setGender(0);
            
            Long userId = userDAO.createUser(user);
            if (userId == null) {
                return "{\"error\":\"创建用户失败\"}";
            }
            user.setUserId(userId);
            isNewUser = true;
        }
        
        // 3. 检查用户状态
        if (user.getStatus() != null && user.getStatus() == 1) {
            return "{\"error\":\"账号已被禁用\"}";
        }
        
        // 4. 生成 JWT
        String token = JwtUtil.generateToken(user.getUserId(), user.getUsername(), platform != null ? platform : "wechat_mini");
        
        // 5. 更新最后登录时间
        userDAO.updateLastLogin(user.getUserId());
        
        // 6. 返回结果
        StringBuilder json = new StringBuilder();
        json.append("{");
        json.append("\"success\":true,");
        json.append("\"is_new_user\":").append(isNewUser).append(",");
        json.append("\"token\":\"").append(token).append("\",");
        json.append("\"expires_in\":").append(7 * 24 * 3600).append(","); // 7天秒数
        json.append("\"user\":").append(user.toSecureJson());
        json.append("}");
        
        return json.toString();
    }
    
    /**
     * 发送验证码（带频率限制检查）
     * 限制：同一手机号60秒内只能发送一次
     * @param phone 手机号
     * @return JSON 结果
     */
    public String sendCodeWithLimit(String phone) {
        if (phone == null || phone.isEmpty()) {
            return "{\"error\":\"手机号不能为空\"}";
        }
        
        // 检查发送频率
        if (isRateLimited(phone)) {
            return "{\"error\":\"发送太频繁，请稍后再试\"}";
        }
        
        return sendCode(phone);
    }
    
    /**
     * 检查发送频率限制
     * @param phone 手机号
     * @return true 表示受限
     */
    private boolean isRateLimited(String phone) {
        String sql = "SELECT COUNT(*) as cnt FROM sms_send_log " +
                     "WHERE phone = ? AND sent_at > DATE_SUB(NOW(), INTERVAL 60 SECOND)";
        try (java.sql.Connection conn = com.example.fc.mysql.DatabaseManager.getConnection();
             java.sql.PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, phone);
            try (java.sql.ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    return rs.getInt("cnt") > 0;
                }
            }
        } catch (java.sql.SQLException e) {
            System.err.println("isRateLimited error: " + e.getMessage());
            // 出错时放过请求
            return false;
        }
        return false;
    }
    
    /**
     * 记录短信发送（发送成功后调用）
     */
    public void logSmsSend(String phone) {
        String sql = "INSERT INTO sms_send_log (phone) VALUES (?)";
        try (java.sql.Connection conn = com.example.fc.mysql.DatabaseManager.getConnection();
             java.sql.PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, phone);
            stmt.executeUpdate();
        } catch (java.sql.SQLException e) {
            System.err.println("logSmsSend error: " + e.getMessage());
        }
    }
}
