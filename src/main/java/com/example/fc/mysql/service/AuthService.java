package com.example.fc.mysql.service;

import com.example.fc.mysql.DatabaseManager;
import com.example.fc.mysql.dao.UserDAO;
import com.example.fc.mysql.model.User;
import com.example.util.JwtUtil;

import java.sql.*;

/**
 * 认证服务 v3（修复 SMS 登录与密码登录的关联问题）
 * 
 * 相比 v2 的变化：
 * 1. login() 区分"没有密码"和"密码错误"两种情况
 * 2. login() 支持用户名或手机号作为登录标识
 * 3. 新增 setPassword() 方法：SMS 用户首次设置密码 / 修改已有密码
 * 4. 新增 hasPassword() 辅助方法
 */
public class AuthService {
    
    private final UserDAO userDAO;
    
    public AuthService() {
        this.userDAO = new UserDAO();
    }
    
    // ==================== 用户名/手机号 + 密码登录（支持自动注册） ====================
    
    /**
     * 登录 - 支持用户名或手机号 + 密码
     * 
     * @param account 用户名或手机号
     * @param password 密码（明文）
     * @param platform 平台
     * @return JSON: {token, user, is_new_user}
     */
    public String login(String account, String password, String platform) {
        if (account == null || account.isEmpty() || password == null || password.isEmpty()) {
            return "{\"error\":\"账号和密码不能为空\"}";
        }
        
        // 先尝试用用户名查找，再用手机号查找
        User user = userDAO.getUserByUsername(account);
        if (user == null) {
            user = userDAO.getUserByPhone(account);
        }
        
        boolean isNewUser = false;
        
        if (user == null) {
            // 用户不存在 → 自动注册（默认创建为纯用户名+密码用户）
            user = new User();
            // 判断输入是手机号还是用户名
            if (account.matches("^1[3-9]\\d{9}$")) {
                user.setPhone(account);
                user.setUsername(UserDAO.generateUsername(account));
                user.setNickname(UserDAO.generateNickname(account));
            } else {
                user.setUsername(account);
                user.setNickname(account);
            }
            user.setPasswordHash(UserDAO.hashPassword(password));
            user.setPoints(0);
            user.setStatus(0);
            user.setGender(0);
            
            Long userId = userDAO.createUser(user);
            if (userId == null) {
                return "{\"error\":\"注册失败，请稍后重试\"}";
            }
            user.setUserId(userId);
            isNewUser = true;
        } else {
            // 用户存在 → 检查密码情况
            
            // 检查状态
            if (user.getStatus() != null && user.getStatus() == 1) {
                return "{\"error\":\"账号已被禁用\"}";
            }
            
            // 检查是否设置了密码
            String passwordHash = user.getPasswordHash();
            if (passwordHash == null || passwordHash.isEmpty()) {
                // 用户通过 SMS/微信等方式注册，未设置密码
                return "{\"error\":\"该账号未设置密码，请使用验证码登录，或在设置密码后再使用密码登录\",\"need_set_password\":true}";
            }
            
            // 验证密码
            String inputHash = UserDAO.hashPassword(password);
            if (!inputHash.equals(passwordHash)) {
                return "{\"error\":\"用户名或密码错误\"}";
            }
        }
        
        // 生成登录响应，附带 is_new_user 标记
        String token = JwtUtil.generateToken(user.getUserId(), user.getUsername(), platform != null ? platform : "web");
        userDAO.updateLastLogin(user.getUserId());
        
        StringBuilder json = new StringBuilder();
        json.append("{");
        json.append("\"success\":true,");
        json.append("\"is_new_user\":").append(isNewUser).append(",");
        json.append("\"token\":\"").append(token).append("\",");
        json.append("\"expires_in\":").append(7 * 24 * 3600).append(",");
        json.append("\"user\":").append(user.toSecureJson());
        json.append("}");
        
        return json.toString();
    }
    
    // ==================== 设置密码（SMS 用户首次设置 / 修改密码） ====================
    
    /**
     * 设置密码
     * 
     * 场景1：首次设置（旧密码为空）
     *   - 需要验证短信验证码，确保是本人操作
     *   - 或者已通过 JWT 登录（已验证身份）
     * 
     * 场景2：修改密码（旧密码不为空）
     *   - 需要验证旧密码
     * 
     * @param userId 用户ID（从 JWT 中获取）
     * @param oldPassword 旧密码（修改时必填，首次设置时为空）
     * @param newPassword 新密码
     * @return JSON 结果
     */
    public String setPassword(Long userId, String oldPassword, String newPassword) {
        if (userId == null) {
            return "{\"error\":\"用户未登录\"}";
        }
        if (newPassword == null || newPassword.isEmpty()) {
            return "{\"error\":\"新密码不能为空\"}";
        }
        if (newPassword.length() < 6) {
            return "{\"error\":\"密码长度不能少于6位\"}";
        }
        
        User user = userDAO.getUserById(userId);
        if (user == null) {
            return "{\"error\":\"用户不存在\"}";
        }
        
        String currentHash = user.getPasswordHash();
        boolean isFirstTimeSet = (currentHash == null || currentHash.isEmpty());
        
        if (!isFirstTimeSet) {
            // 修改密码：需要验证旧密码
            if (oldPassword == null || oldPassword.isEmpty()) {
                return "{\"error\":\"请输入旧密码\"}";
            }
            String oldHash = UserDAO.hashPassword(oldPassword);
            if (!oldHash.equals(currentHash)) {
                return "{\"error\":\"旧密码不正确\"}";
            }
        }
        
        // 更新密码
        String newHash = UserDAO.hashPassword(newPassword);
        boolean success = userDAO.updatePassword(userId, newHash);
        
        if (success) {
            return "{\"success\":true,\"message\":\"密码设置成功\"}";
        } else {
            return "{\"error\":\"密码设置失败，请稍后重试\"}";
        }
    }
    
    /**
     * 检查用户是否已设置密码
     * @param userId 用户ID
     * @return JSON: {has_password: true/false}
     */
    public String hasPassword(Long userId) {
        if (userId == null) {
            return "{\"error\":\"用户未登录\"}";
        }
        
        User user = userDAO.getUserById(userId);
        if (user == null) {
            return "{\"error\":\"用户不存在\"}";
        }
        
        String passwordHash = user.getPasswordHash();
        boolean hasPwd = (passwordHash != null && !passwordHash.isEmpty());
        
        return "{\"has_password\":" + hasPwd + "}";
    }
    
    // ==================== 用户注册 ====================
    
    /**
     * 用户注册
     * @param username 用户名
     * @param password 密码（明文）
     * @param phone 手机号（可选）
     * @return JSON: {token, user}
     */
    public String register(String username, String password, String phone) {
        if (username == null || username.isEmpty() || password == null || password.isEmpty()) {
            return "{\"error\":\"用户名和密码不能为空\"}";
        }
        
        // 检查用户名是否存在
        if (userDAO.getUserByUsername(username) != null) {
            return "{\"error\":\"用户名已存在\"}";
        }
        
        // 检查手机号是否已注册（如果提供了手机号）
        if (phone != null && !phone.isEmpty() && userDAO.getUserByPhone(phone) != null) {
            return "{\"error\":\"手机号已被注册\"}";
        }
        
        // 创建用户
        User user = new User();
        user.setUsername(username);
        user.setPasswordHash(UserDAO.hashPassword(password));
        user.setPhone(phone);
        user.setNickname(username);
        user.setPoints(0);
        user.setStatus(0);
        user.setGender(0);
        
        Long userId = userDAO.createUser(user);
        if (userId == null) {
            return "{\"error\":\"注册失败\"}";
        }
        user.setUserId(userId);
        
        return generateLoginResponse(user, "web");
    }
    
    // ==================== 微信登录 ====================
    
    /**
     * 微信登录（小程序）
     * @param code 微信授权码
     * @param platform 平台
     * @return JSON: {token, user, is_new_user}
     */
    public String wechatLogin(String code, String platform) {
        if (code == null || code.isEmpty()) {
            return "{\"error\":\"授权码不能为空\"}";
        }
        
        // TODO: 调用微信接口用 code 换取 openid
        // 这里需要接入微信 API，暂时用模拟逻辑
        String openid = getWechatOpenidFromCode(code);
        if (openid == null) {
            return "{\"error\":\"微信授权失败\"}";
        }
        
        // 查找或创建用户
        User user = userDAO.getUserByWechatMiniOpenid(openid);
        boolean isNewUser = false;
        
        if (user == null) {
            user = new User();
            user.setWechatMiniOpenid(openid);
            user.setUsername(UserDAO.generateUsername(null));
            user.setNickname("微信用户" + openid.substring(0, Math.min(8, openid.length())));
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
        
        // 检查状态
        if (user.getStatus() != null && user.getStatus() == 1) {
            return "{\"error\":\"账号已被禁用\"}";
        }
        
        StringBuilder json = new StringBuilder();
        json.append("{");
        json.append("\"success\":true,");
        json.append("\"is_new_user\":").append(isNewUser).append(",");
        json.append("\"token\":\"").append(JwtUtil.generateToken(user.getUserId(), user.getUsername(), platform)).append("\",");
        json.append("\"user\":").append(user.toSecureJson());
        json.append("}");
        
        // 更新登录时间
        userDAO.updateLastLogin(user.getUserId());
        
        return json.toString();
    }
    
    // ==================== Token 验证 ====================
    
    /**
     * 验证 Token（JWT合法性 + 黑名单）
     * @param token JWT token
     * @return userId，验证失败返回 null
     */
    public Long validateTokenAndGetUserId(String token) {
        if (token == null || token.isEmpty()) {
            return null;
        }
        
        // 1. 验证 JWT 格式和签名（validateToken 返回 Claims 或 null）
        if (JwtUtil.validateToken(token) == null) {
            return null;
        }
        
        // 2. 检查是否过期
        if (JwtUtil.isTokenExpired(token)) {
            return null;
        }
        
        // 3. 检查黑名单
        if (isTokenBlacklisted(token)) {
            return null;
        }
        
        // 4. 获取用户ID
        Long userId = JwtUtil.getUserIdFromToken(token);
        if (userId == null) {
            return null;
        }
        
        // 5. 检查用户状态
        User user = userDAO.getUserById(userId);
        if (user == null || (user.getStatus() != null && user.getStatus() == 1)) {
            return null;
        }
        
        return userId;
    }
    
    /**
     * 检查 Token 是否在黑名单中
     */
    private boolean isTokenBlacklisted(String token) {
        String sql = "SELECT COUNT(*) as cnt FROM token_blacklist WHERE token = ?";
        try (Connection conn = DatabaseManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, token);
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    return rs.getInt("cnt") > 0;
                }
            }
        } catch (SQLException e) {
            System.err.println("isTokenBlacklisted error: " + e.getMessage());
        }
        return false;
    }
    
    // ==================== 登出 ====================
    
    /**
     * 登出（将 token 加入黑名单）
     * @param token JWT token
     * @param userId 用户ID（用于记录日志）
     * @return JSON 结果
     */
    public String logout(String token, Long userId) {
        if (token == null || token.isEmpty()) {
            return "{\"success\":false,\"error\":\"token不能为空\"}";
        }
        
        // 获取 token 过期时间
        Timestamp expireAt = getTokenExpireTime(token);
        
        String sql = "INSERT INTO token_blacklist (token, user_id, reason, expire_at) VALUES (?, ?, 'logout', ?)";
        try (Connection conn = DatabaseManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, token);
            if (userId != null) {
                stmt.setLong(2, userId);
            } else {
                stmt.setNull(2, Types.BIGINT);
            }
            if (expireAt != null) {
                stmt.setTimestamp(3, expireAt);
            } else {
                // 默认7天后过期
                stmt.setTimestamp(3, new Timestamp(System.currentTimeMillis() + 7 * 24 * 3600 * 1000L));
            }
            stmt.executeUpdate();
            return "{\"success\":true,\"message\":\"已退出登录\"}";
        } catch (SQLException e) {
            // 如果已经存在（重复登出），返回成功
            if (e.getMessage() != null && e.getMessage().contains("Duplicate")) {
                return "{\"success\":true,\"message\":\"已退出登录\"}";
            }
            System.err.println("logout error: " + e.getMessage());
            return "{\"success\":false,\"error\":\"退出失败\"}";
        }
    }
    
    // ==================== 获取用户信息 ====================
    
    /**
     * 获取用户信息
     * @param userId 用户ID
     * @return JSON: {user}
     */
    public String getUserInfo(Long userId) {
        User user = userDAO.getUserById(userId);
        if (user == null) {
            return "{\"error\":\"用户不存在\"}";
        }
        
        StringBuilder json = new StringBuilder();
        json.append("{");
        json.append("\"success\":true,");
        json.append("\"user\":").append(user.toSecureJson());
        json.append("}");
        
        return json.toString();
    }
    
    // ==================== 刷新 Token ====================
    
    /**
     * 刷新 Token
     * @param oldToken 旧 token
     * @return JSON: {token, user}
     */
    public String refreshToken(String oldToken) {
        if (oldToken == null || oldToken.isEmpty()) {
            return "{\"error\":\"token不能为空\"}";
        }
        
        // 验证旧 token（validateToken 返回 Claims 或 null）
        if (JwtUtil.validateToken(oldToken) == null || isTokenBlacklisted(oldToken)) {
            return "{\"error\":\"token无效\"}";
        }
        
        Long userId = JwtUtil.getUserIdFromToken(oldToken);
        User user = userDAO.getUserById(userId);
        if (user == null) {
            return "{\"error\":\"用户不存在\"}";
        }
        
        // 生成新 token（复用旧 token 的平台信息）
        String platform = getPlatformFromToken(oldToken);
        String newToken = JwtUtil.refreshToken(oldToken);
        
        // 将旧 token 加入黑名单
        logout(oldToken, userId);
        
        StringBuilder json = new StringBuilder();
        json.append("{");
        json.append("\"success\":true,");
        json.append("\"token\":\"").append(newToken).append("\",");
        json.append("\"expires_in\":").append(7 * 24 * 3600).append(",");
        json.append("\"user\":").append(user.toSecureJson());
        json.append("}");
        
        return json.toString();
    }
    
    // ==================== 更新用户信息 ====================
    
    /**
     * 更新用户信息
     * @param userId 用户ID
     * @param nickname 昵称
     * @param avatar 头像
     * @param gender 性别
     * @return JSON 结果
     */
    public String updateUserInfo(Long userId, String nickname, String avatar, Integer gender) {
        User user = userDAO.getUserById(userId);
        if (user == null) {
            return "{\"error\":\"用户不存在\"}";
        }
        
        if (nickname != null) user.setNickname(nickname);
        if (avatar != null) user.setAvatar(avatar);
        if (gender != null) user.setGender(gender);
        
        boolean success = userDAO.updateUser(user);
        if (success) {
            user = userDAO.getUserById(userId);
            StringBuilder json = new StringBuilder();
            json.append("{");
            json.append("\"success\":true,");
            json.append("\"user\":").append(user.toSecureJson());
            json.append("}");
            return json.toString();
        } else {
            return "{\"error\":\"更新失败\"}";
        }
    }
    
    // ==================== 私有辅助方法 ====================
    
    /**
     * 生成登录响应
     */
    private String generateLoginResponse(User user, String platform) {
        String token = JwtUtil.generateToken(user.getUserId(), user.getUsername(), platform != null ? platform : "web");
        
        // 更新登录时间
        userDAO.updateLastLogin(user.getUserId());
        
        StringBuilder json = new StringBuilder();
        json.append("{");
        json.append("\"success\":true,");
        json.append("\"token\":\"").append(token).append("\",");
        json.append("\"expires_in\":").append(7 * 24 * 3600).append(",");
        json.append("\"user\":").append(user.toSecureJson());
        json.append("}");
        
        return json.toString();
    }
    
    /**
     * 从微信授权码获取 OpenID（需要接入微信API）
     * TODO: 实现真实的微信 API 调用
     */
    private String getWechatOpenidFromCode(String code) {
        // 实际应该调用微信接口：
        // GET https://api.weixin.qq.com/sns/jscode2session?appid=APPID&secret=SECRET&js_code=CODE&grant_type=authorization_code
        // 返回 { openid: "xxx", session_key: "xxx", unionid: "xxx" }
        
        // 临时返回模拟数据（仅供开发测试）
        if (code != null && code.startsWith("test_")) {
            return code.substring(5); // test_xxx -> xxx
        }
        
        return null;
    }
    
    /**
     * 获取 Token 过期时间（从 JWT claims 中提取）
     */
    private Timestamp getTokenExpireTime(String token) {
        try {
            io.jsonwebtoken.Claims claims = JwtUtil.validateToken(token);
            if (claims != null && claims.getExpiration() != null) {
                return new Timestamp(claims.getExpiration().getTime());
            }
        } catch (Exception e) {
            // ignore
        }
        return null;
    }
    
    /**
     * 从 Token 获取平台信息
     */
    private String getPlatformFromToken(String token) {
        try {
            return JwtUtil.getPlatformFromToken(token);
        } catch (Exception e) {
            return "web";
        }
    }
    
    // ==================== 手机号+密码登录（支持国家区号） ====================
    
    /**
     * 手机号+密码登录
     * 支持不同国家区号，前端拼接 country_code + phone 后存储
     * 
     * @param phone 手机号（不含区号）
     * @param countryCode 国家区号（如 "86"、"852"）
     * @param password 密码（明文）
     * @param platform 平台
     * @return JSON: {token, user}
     */
    public String passwordLogin(String phone, String countryCode, String password, String platform) {
        if (phone == null || phone.isEmpty() || password == null || password.isEmpty()) {
            return "{\"error\":\"手机号和密码不能为空\"}";
        }
        
        // 拼接完整手机号（含区号）用于存储和查找
        String fullPhone = (countryCode != null && !countryCode.isEmpty() && !"86".equals(countryCode))
                ? "+" + countryCode + phone
                : phone; // 中国+86 默认不拼接前缀，保持向后兼容
        
        // 先尝试用完整手机号查找，再用纯手机号查找（兼容旧数据）
        User user = userDAO.getUserByPhone(fullPhone);
        if (user == null && !fullPhone.equals(phone)) {
            user = userDAO.getUserByPhone(phone);
        }
        
        if (user == null) {
            return "{\"error\":\"该手机号未注册，请先注册\"}";
        }
        
        // 检查账号状态
        if (user.getStatus() != null && user.getStatus() == 1) {
            return "{\"error\":\"账号已被禁用\"}";
        }
        
        // 检查是否设置了密码
        String passwordHash = user.getPasswordHash();
        if (passwordHash == null || passwordHash.isEmpty()) {
            return "{\"error\":\"该账号未设置密码，请使用验证码登录，或先设置密码\",\"need_set_password\":true}";
        }
        
        // 验证密码
        String inputHash = UserDAO.hashPassword(password);
        if (!inputHash.equals(passwordHash)) {
            return "{\"error\":\"手机号或密码错误\"}";
        }
        
        // 登录成功
        String token = JwtUtil.generateToken(user.getUserId(), user.getUsername(), platform != null ? platform : "web");
        userDAO.updateLastLogin(user.getUserId());
        
        StringBuilder json = new StringBuilder();
        json.append("{");
        json.append("\"success\":true,");
        json.append("\"token\":\"").append(token).append("\",");
        json.append("\"expires_in\":").append(7 * 24 * 3600).append(",");
        json.append("\"user\":").append(user.toSecureJson());
        json.append("}");
        
        return json.toString();
    }
    
    // ==================== 忘记密码 - 发送验证码 ====================
    
    /**
     * 忘记密码 - 发送短信验证码
     * 复用现有短信服务发送验证码
     * 
     * @param phone 手机号
     * @param countryCode 国家区号
     * @return JSON 结果
     */
    public String forgotPasswordSendCode(String phone, String countryCode) {
        if (phone == null || phone.isEmpty()) {
            return "{\"error\":\"手机号不能为空\"}";
        }
        
        // 拼接完整手机号
        String fullPhone = (countryCode != null && !countryCode.isEmpty() && !"86".equals(countryCode))
                ? "+" + countryCode + phone
                : phone;
        
        // 检查手机号是否已注册
        User user = userDAO.getUserByPhone(fullPhone);
        if (user == null) {
            user = userDAO.getUserByPhone(phone);
        }
        if (user == null) {
            return "{\"error\":\"该手机号未注册\"}";
        }
        
        // 复用现有短信服务发送验证码
        try {
            SmsService smsService = new SmsService();
            String result = smsService.sendSmsCode(fullPhone);
            return result;
        } catch (Exception e) {
            System.err.println("forgotPasswordSendCode error: " + e.getMessage());
            return "{\"error\":\"发送验证码失败，请稍后重试\"}";
        }
    }
    
    // ==================== 忘记密码 - 重置密码 ====================
    
    /**
     * 忘记密码 - 通过短信验证码重置密码
     * 
     * @param phone 手机号
     * @param countryCode 国家区号
     * @param smsCode 短信验证码
     * @param newPassword 新密码
     * @return JSON 结果
     */
    public String forgotPasswordReset(String phone, String countryCode, String smsCode, String newPassword) {
        if (phone == null || phone.isEmpty()) {
            return "{\"error\":\"手机号不能为空\"}";
        }
        if (smsCode == null || smsCode.isEmpty()) {
            return "{\"error\":\"验证码不能为空\"}";
        }
        if (newPassword == null || newPassword.isEmpty()) {
            return "{\"error\":\"新密码不能为空\"}";
        }
        if (newPassword.length() < 8) {
            return "{\"error\":\"密码长度不能少于8位\"}";
        }
        
        // 拼接完整手机号
        String fullPhone = (countryCode != null && !countryCode.isEmpty() && !"86".equals(countryCode))
                ? "+" + countryCode + phone
                : phone;
        
        // 查找用户
        User user = userDAO.getUserByPhone(fullPhone);
        if (user == null) {
            user = userDAO.getUserByPhone(phone);
        }
        if (user == null) {
            return "{\"error\":\"该手机号未注册\"}";
        }
        
        // 验证短信验证码
        try {
            SmsAuthService smsAuthService = new SmsAuthService();
            String loginResult = smsAuthService.smsLogin(fullPhone, smsCode, "web");
            
            // 检查短信验证是否成功
            if (loginResult.contains("\"error\"")) {
                // 验证码错误，但不执行登录，只返回验证结果
                return "{\"error\":\"验证码错误或已过期\"}";
            }
        } catch (Exception e) {
            System.err.println("forgotPasswordReset sms verify error: " + e.getMessage());
            return "{\"error\":\"验证码校验失败，请稍后重试\"}";
        }
        
        // 验证码正确，更新密码
        String newHash = UserDAO.hashPassword(newPassword);
        boolean success = userDAO.updatePassword(user.getUserId(), newHash);
        
        if (success) {
            return "{\"success\":true,\"message\":\"密码重置成功，请使用新密码登录\"}";
        } else {
            return "{\"error\":\"密码重置失败，请稍后重试\"}";
        }
    }
}