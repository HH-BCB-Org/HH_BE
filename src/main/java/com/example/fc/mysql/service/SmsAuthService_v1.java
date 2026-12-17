package com.example.fc.mysql.service;

import com.example.fc.mysql.DatabaseManager;
import com.example.fc.mysql.model.UserInfo;

import java.sql.*;
import java.util.*;

/**
 * 手机号验证码登录服务
 * 
 * 流程：
 * 1. 验证码校验 → 委托 SmsService
 * 2. 按 phone_number 查 user_info → 存在则登录
 * 3. 不存在 → 自动注册（openId = "sms_" + phone）
 * 4. 创建 session（token 存 user_sessions 表）
 * 5. 返回 token + 用户信息
 * 
 * 与你现有的微信登录、UserService 完全兼容，
 * 都是通过 user_sessions 表管理 token。
 */
public class SmsAuthService_v1 {

    private final SmsService smsService = new SmsService();

    /**
     * Token 有效期：7天（与现有会话保持一致）
     */
    private static final long TOKEN_EXPIRE_MILLIS = 7L * 24 * 60 * 60 * 1000;

    /**
     * 手机号验证码登录（新用户自动注册）
     * 
     * @param phone    手机号
     * @param code     验证码
     * @param platform 登录平台（web/app/miniprogram），仅作日志记录
     * @return JSON 字符串
     */
    public String smsLogin(String phone, String code, String platform) {
        Map<String, Object> result = new HashMap<>();

        try {
            // 1. 校验验证码
            boolean verified = smsService.verifySmsCode(phone, code);
            if (!verified) {
                result.put("code", 400);
                result.put("message", "验证码错误或已过期");
                return toJson(result);
            }

            // 2. 按手机号查找用户
            UserInfo user = findUserByPhone(phone);

            if (user == null) {
                // 3. 新用户 → 自动注册
                user = autoRegister(phone);
                if (user == null) {
                    result.put("code", 500);
                    result.put("message", "自动注册失败");
                    return toJson(result);
                }
                System.out.println("[SmsAuthService] 新用户自动注册: phone=" + phone
                        + ", platform=" + platform);
            } else {
                // 检查账号状态
                if (user.getStatus() != null && user.getStatus() == 0) {
                    result.put("code", 403);
                    result.put("message", "账号已被禁用");
                    return toJson(result);
                }
                System.out.println("[SmsAuthService] 用户登录: openId=" + user.getOpenId()
                        + ", platform=" + platform);
            }

            // 4. 创建会话，生成 token
            String token = createSession(user.getOpenId());

            // 5. 更新最后登录时间
            updateLastLogin(user.getOpenId());

            // 6. 组装返回数据
            result.put("code", 200);
            result.put("message", "登录成功");

            Map<String, Object> data = new HashMap<>();
            data.put("token", token);
            data.put("openId", user.getOpenId());
            data.put("nick_name", user.getNickName());
            data.put("avatar_url", user.getAvatarUrl());
            data.put("phone_number", user.getPhoneNumber());
            result.put("data", data);

        } catch (SQLException e) {
            result.put("code", 500);
            result.put("message", "数据库错误: " + e.getMessage());
            System.err.println("[SmsAuthService] 数据库异常: " + e.getMessage());
            e.printStackTrace();
        } catch (Exception e) {
            result.put("code", 500);
            result.put("message", "系统错误: " + e.getMessage());
            System.err.println("[SmsAuthService] 系统异常: " + e.getMessage());
            e.printStackTrace();
        }

        return toJson(result);
    }

    // ========== 私有方法 ==========

    /**
     * 按手机号查找用户
     * user_info 表的 phone_number 字段
     */
    private UserInfo findUserByPhone(String phone) throws SQLException {
        String sql = "SELECT id, openid, unionid, nick_name, avatar_url, gender, " +
                     "country, province, city, phone_number, country_code, " +
                     "created_at, updated_at, last_login, status " +
                     "FROM user_info WHERE phone_number = ? AND status = 1";

        try (Connection conn = DatabaseManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setString(1, phone);

            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    return mapResultSetToUserInfo(rs);
                }
            }
        }
        return null;
    }

    /**
     * 自动注册：为手机号创建新用户
     * openId 格式：sms_{phone}（区别于微信用户的真实 openid）
     */
    private UserInfo autoRegister(String phone) throws SQLException {
        String openId = "sms_" + phone;
        String nickName = "用户" + phone.substring(7); // 用户 + 手机后4位

        String sql = "INSERT INTO user_info (openid, nick_name, phone_number, country_code, gender, status) " +
                     "VALUES (?, ?, ?, '86', 0, 1)";

        try (Connection conn = DatabaseManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {

            stmt.setString(1, openId);
            stmt.setString(2, nickName);
            stmt.setString(3, phone);
            stmt.executeUpdate();

            try (ResultSet rs = stmt.getGeneratedKeys()) {
                if (rs.next()) {
                    UserInfo user = new UserInfo();
                    user.setId(rs.getLong(1));
                    user.setOpenId(openId);
                    user.setNickName(nickName);
                    user.setPhoneNumber(phone);
                    user.setCountryCode("86");
                    user.setGender(0);
                    user.setStatus(1);
                    return user;
                }
            }
        }
        return null;
    }

    /**
     * 创建会话（与 UserService.loginOrRegister 的逻辑一致）
     * token = UUID，存入 user_sessions 表
     */
    private String createSession(String openId) throws SQLException {
        String token = UUID.randomUUID().toString().replace("-", "");
        Timestamp expiresAt = new Timestamp(System.currentTimeMillis() + TOKEN_EXPIRE_MILLIS);

        String sql = "INSERT INTO user_sessions (openid, session_key, token, expires_at) " +
                     "VALUES (?, NULL, ?, ?)";

        try (Connection conn = DatabaseManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setString(1, openId);
            stmt.setString(2, token);
            stmt.setTimestamp(3, expiresAt);
            stmt.executeUpdate();
        }

        return token;
    }

    /**
     * 更新最后登录时间
     */
    private void updateLastLogin(String openId) {
        String sql = "UPDATE user_info SET last_login = CURRENT_TIMESTAMP WHERE openid = ?";

        try (Connection conn = DatabaseManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setString(1, openId);
            stmt.executeUpdate();
        } catch (SQLException e) {
            System.err.println("[SmsAuthService] 更新最后登录时间失败: " + e.getMessage());
        }
    }

    /**
     * ResultSet → UserInfo（与 UserInfoDAO 的映射保持一致）
     */
    private UserInfo mapResultSetToUserInfo(ResultSet rs) throws SQLException {
        UserInfo user = new UserInfo();

        user.setId(rs.getLong("id"));
        user.setOpenId(rs.getString("openid"));
        user.setUnionId(rs.getString("unionid"));
        user.setNickName(rs.getString("nick_name"));
        user.setAvatarUrl(rs.getString("avatar_url"));
        user.setGender(rs.getInt("gender"));
        user.setCountry(rs.getString("country"));
        user.setProvince(rs.getString("province"));
        user.setCity(rs.getString("city"));
        user.setPhoneNumber(rs.getString("phone_number"));
        user.setCountryCode(rs.getString("country_code"));
        user.setCreatedAt(rs.getTimestamp("created_at"));
        user.setUpdatedAt(rs.getTimestamp("updated_at"));
        user.setLastLogin(rs.getTimestamp("last_login"));
        user.setStatus(rs.getInt("status"));

        return user;
    }

    /**
     * 简易 JSON 序列化
     */
    private String toJson(Map<String, Object> map) {
        StringBuilder sb = new StringBuilder("{");
        boolean first = true;
        for (Map.Entry<String, Object> entry : map.entrySet()) {
            if (!first) sb.append(",");
            sb.append("\"").append(entry.getKey()).append("\":");
            Object value = entry.getValue();
            if (value instanceof Map) {
                @SuppressWarnings("unchecked")
                Map<String, Object> subMap = (Map<String, Object>) value;
                sb.append(toJson(subMap));
            } else if (value instanceof String) {
                sb.append("\"").append(escapeJson((String) value)).append("\"");
            } else {
                sb.append(value);
            }
            first = false;
        }
        sb.append("}");
        return sb.toString();
    }

    /**
     * 转义 JSON 字符串中的特殊字符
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
