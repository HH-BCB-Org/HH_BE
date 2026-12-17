package com.example.fc.mysql.dao;

import com.example.fc.mysql.DatabaseManager;
import com.example.fc.mysql.model.User;

import java.math.BigDecimal;
import java.security.MessageDigest;
import java.sql.*;
import java.util.Random;

/**
 * 用户数据访问层，使用 DatabaseManager.getConnection()
 */
public class UserDAO {
    
    private static final Random RANDOM = new Random();
    
    /**
     * 根据用户ID查询用户
     */
    public User getUserById(Long userId) {
        String sql = "SELECT * FROM users WHERE user_id = ?";
        try (Connection conn = DatabaseManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setLong(1, userId);
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    return extractUser(rs);
                }
            }
        } catch (SQLException e) {
            System.err.println("getUserById error: " + e.getMessage());
        }
        return null;
    }
    
    /**
     * 根据用户名查询用户
     */
    public User getUserByUsername(String username) {
        String sql = "SELECT * FROM users WHERE username = ?";
        try (Connection conn = DatabaseManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, username);
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    return extractUser(rs);
                }
            }
        } catch (SQLException e) {
            System.err.println("getUserByUsername error: " + e.getMessage());
        }
        return null;
    }
    
    /**
     * 根据手机号查询用户
     */
    public User getUserByPhone(String phone) {
        String sql = "SELECT * FROM users WHERE phone = ?";
        try (Connection conn = DatabaseManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, phone);
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    return extractUser(rs);
                }
            }
        } catch (SQLException e) {
            System.err.println("getUserByPhone error: " + e.getMessage());
        }
        return null;
    }
    
    /**
     * 根据微信小程序OpenID查询用户
     */
    public User getUserByWechatMiniOpenid(String openid) {
        String sql = "SELECT * FROM users WHERE wechat_mini_openid = ?";
        try (Connection conn = DatabaseManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, openid);
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    return extractUser(rs);
                }
            }
        } catch (SQLException e) {
            System.err.println("getUserByWechatMiniOpenid error: " + e.getMessage());
        }
        return null;
    }
    
    /**
     * 创建用户，返回新用户ID
     */
    public Long createUser(User user) {
        String sql = "INSERT INTO users (username, password_hash, phone, nickname, avatar, gender, points, status, " +
                     "wechat_mini_openid, wechat_mp_openid, wechat_unionid) " +
                     "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        try (Connection conn = DatabaseManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            stmt.setString(1, user.getUsername());
            stmt.setString(2, user.getPasswordHash());
            stmt.setString(3, user.getPhone());
            stmt.setString(4, user.getNickname());
            stmt.setString(5, user.getAvatar());
            stmt.setInt(6, user.getGender() != null ? user.getGender() : 0);
            stmt.setInt(7, user.getPoints() != null ? user.getPoints() : 0);
            stmt.setInt(8, user.getStatus() != null ? user.getStatus() : 0);
            stmt.setString(9, user.getWechatMiniOpenid());
            stmt.setString(10, user.getWechatMpOpenid());
            stmt.setString(11, user.getWechatUnionid());
            
            int affected = stmt.executeUpdate();
            if (affected > 0) {
                try (ResultSet rs = stmt.getGeneratedKeys()) {
                    if (rs.next()) {
                        return rs.getLong(1);
                    }
                }
            }
        } catch (SQLException e) {
            System.err.println("createUser error: " + e.getMessage());
        }
        return null;
    }
    
    /**
     * 更新用户信息
     */
    public boolean updateUser(User user) {
        String sql = "UPDATE users SET username = ?, phone = ?, nickname = ?, avatar = ?, gender = ?, " +
                     "wechat_mini_openid = ?, wechat_mp_openid = ?, wechat_unionid = ? " +
                     "WHERE user_id = ?";
        try (Connection conn = DatabaseManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, user.getUsername());
            stmt.setString(2, user.getPhone());
            stmt.setString(3, user.getNickname());
            stmt.setString(4, user.getAvatar());
            stmt.setInt(5, user.getGender() != null ? user.getGender() : 0);
            stmt.setString(6, user.getWechatMiniOpenid());
            stmt.setString(7, user.getWechatMpOpenid());
            stmt.setString(8, user.getWechatUnionid());
            stmt.setLong(9, user.getUserId());
            
            return stmt.executeUpdate() > 0;
        } catch (SQLException e) {
            System.err.println("updateUser error: " + e.getMessage());
        }
        return false;
    }
    
    /**
     * 更新最后登录时间
     */
    public void updateLastLogin(Long userId) {
        String sql = "UPDATE users SET last_login = NOW() WHERE user_id = ?";
        try (Connection conn = DatabaseManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setLong(1, userId);
            stmt.executeUpdate();
        } catch (SQLException e) {
            System.err.println("updateLastLogin error: " + e.getMessage());
        }
    }
    
    /**
     * 获取用户积分
     */
    public int getPoints(Long userId) {
        String sql = "SELECT points FROM users WHERE user_id = ?";
        try (Connection conn = DatabaseManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setLong(1, userId);
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    return rs.getInt("points");
                }
            }
        } catch (SQLException e) {
            System.err.println("getPoints error: " + e.getMessage());
        }
        return 0;
    }
    
    /**
     * 增加积分
     */
    public boolean addPoints(Long userId, int points) {
        String sql = "UPDATE users SET points = points + ? WHERE user_id = ? AND points + ? >= 0";
        try (Connection conn = DatabaseManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, points);
            stmt.setLong(2, userId);
            stmt.setInt(3, points);
            return stmt.executeUpdate() > 0;
        } catch (SQLException e) {
            System.err.println("addPoints error: " + e.getMessage());
        }
        return false;
    }
    
    /**
     * 扣减积分
     */
    public boolean reducePoints(Long userId, int points) {
        return addPoints(userId, -points);
    }
    
    /**
     * 更新密码
     */
    public boolean updatePassword(Long userId, String passwordHash) {
        String sql = "UPDATE users SET password_hash = ? WHERE user_id = ?";
        try (Connection conn = DatabaseManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, passwordHash);
            stmt.setLong(2, userId);
            return stmt.executeUpdate() > 0;
        } catch (SQLException e) {
            System.err.println("updatePassword error: " + e.getMessage());
        }
        return false;
    }
    
    /**
     * 从 ResultSet 提取 User 对象
     */
    private User extractUser(ResultSet rs) throws SQLException {
        User user = new User();
        user.setUserId(rs.getLong("user_id"));
        user.setUsername(rs.getString("username"));
        user.setPasswordHash(rs.getString("password_hash"));
        user.setPhone(rs.getString("phone"));
        user.setNickname(rs.getString("nickname"));
        user.setAvatar(rs.getString("avatar"));
        user.setGender(rs.getInt("gender"));
        user.setPoints(rs.getInt("points"));
        user.setStatus(rs.getInt("status"));
        user.setWechatMiniOpenid(rs.getString("wechat_mini_openid"));
        user.setWechatMpOpenid(rs.getString("wechat_mp_openid"));
        user.setWechatUnionid(rs.getString("wechat_unionid"));
        user.setCreatedAt(rs.getTimestamp("created_at"));
        user.setUpdatedAt(rs.getTimestamp("updated_at"));
        user.setLastLogin(rs.getTimestamp("last_login"));
        return user;
    }
    
    /**
     * SHA-256 密码哈希
     */
    public static String hashPassword(String password) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(password.getBytes("UTF-8"));
            StringBuilder hexString = new StringBuilder();
            for (byte b : hash) {
                String hex = Integer.toHexString(0xff & b);
                if (hex.length() == 1) hexString.append('0');
                hexString.append(hex);
            }
            return hexString.toString();
        } catch (Exception e) {
            throw new RuntimeException("Password hashing failed", e);
        }
    }
    
    /**
     * 生成随机用户名
     */
    public static String generateUsername(String phone) {
        if (phone == null || phone.length() < 4) {
            phone = String.valueOf(System.currentTimeMillis());
        }
        String suffix = phone.substring(phone.length() - 4);
        int random = 100 + RANDOM.nextInt(900); // 100-999
        return "u" + suffix + random;
    }
    
    /**
     * 生成随机昵称
     */
    public static String generateNickname(String phone) {
        if (phone == null || phone.length() < 4) {
            phone = "8888";
        }
        String suffix = phone.substring(phone.length() - 4);
        return "用户" + suffix;
    }
}
