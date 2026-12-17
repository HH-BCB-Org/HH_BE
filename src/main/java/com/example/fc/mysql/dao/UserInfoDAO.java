package com.example.fc.mysql.dao;

import com.example.fc.mysql.DatabaseManager;
import com.example.fc.mysql.model.UserInfo;
import java.sql.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public class UserInfoDAO {

    // 插入或更新用户信息（微信用户通常需要此操作）
    public Long upsert(UserInfo user) throws SQLException {
        // 先检查是否存在
        String selectSql = "SELECT id FROM user_info WHERE openid = ?";
        String updateSql = "UPDATE user_info SET " +
                "unionid = ?, nick_name = ?, avatar_url = ?, gender = ?, " +
                "country = ?, province = ?, city = ?, updated_at = CURRENT_TIMESTAMP, " +
                "last_login = CURRENT_TIMESTAMP, session_key = ? WHERE openid = ?";
        String insertSql = "INSERT INTO user_info (openid, unionid, nick_name, avatar_url, " +
                "gender, country, province, city, session_key) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)";

        try (Connection conn = DatabaseManager.getConnection()) {
            // 检查是否存在
            Long existingId = null;
            try (PreparedStatement pstmt = conn.prepareStatement(selectSql)) {
                pstmt.setString(1, user.getOpenId());
                try (ResultSet rs = pstmt.executeQuery()) {
                    if (rs.next()) {
                        existingId = rs.getLong("id");
                    }
                }
            }

            if (existingId != null) {
                // 更新
                try (PreparedStatement pstmt = conn.prepareStatement(updateSql)) {
                    int index = 1;
                    pstmt.setString(index++, user.getUnionId());
                    pstmt.setString(index++, user.getNickName());
                    pstmt.setString(index++, user.getAvatarUrl());
                    pstmt.setInt(index++, user.getGender());
                    pstmt.setString(index++, user.getCountry());
                    pstmt.setString(index++, user.getProvince());
                    pstmt.setString(index++, user.getCity());
                    pstmt.setString(index++, user.getSessionKey());
                    pstmt.setString(index++, user.getOpenId());

                    pstmt.executeUpdate();
                    return existingId;
                }
            } else {
                // 插入
                try (PreparedStatement pstmt = conn.prepareStatement(insertSql, Statement.RETURN_GENERATED_KEYS)) {
                    int index = 1;
                    pstmt.setString(index++, user.getOpenId());
                    pstmt.setString(index++, user.getUnionId());
                    pstmt.setString(index++, user.getNickName());
                    pstmt.setString(index++, user.getAvatarUrl());
                    pstmt.setInt(index++, user.getGender());
                    pstmt.setString(index++, user.getCountry());
                    pstmt.setString(index++, user.getProvince());
                    pstmt.setString(index++, user.getCity());
                    pstmt.setString(index++, user.getSessionKey());

                    pstmt.executeUpdate();

                    try (ResultSet rs = pstmt.getGeneratedKeys()) {
                        if (rs.next()) {
                            return rs.getLong(1);
                        }
                    }
                }
            }
        }
        return null;
    }

    // 根据openid查询用户
    public Optional<UserInfo> findByOpenId(String openId) throws SQLException {
        String sql = "SELECT id, openid, unionid, nick_name, avatar_url, gender, " +
                "country, province, city, created_at, updated_at, last_login, " +
                "session_key, status FROM user_info WHERE openid = ? AND status = 1";

        try (Connection conn = DatabaseManager.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {

            pstmt.setString(1, openId);

            try (ResultSet rs = pstmt.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapResultSetToUserInfo(rs));
                }
            }
        }
        return Optional.empty();
    }

    // 根据用户ID查询
    public Optional<UserInfo> findById(Long id) throws SQLException {
        String sql = "SELECT id, openid, unionid, nick_name, avatar_url, gender, " +
                "country, province, city, created_at, updated_at, last_login, " +
                "session_key, status FROM user_info WHERE id = ? AND status = 1";

        try (Connection conn = DatabaseManager.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {

            pstmt.setLong(1, id);

            try (ResultSet rs = pstmt.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapResultSetToUserInfo(rs));
                }
            }
        }
        return Optional.empty();
    }

    // 更新最后登录时间
    public boolean updateLastLogin(String openId) throws SQLException {
        String sql = "UPDATE user_info SET last_login = CURRENT_TIMESTAMP WHERE openid = ?";

        try (Connection conn = DatabaseManager.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {

            pstmt.setString(1, openId);
            return pstmt.executeUpdate() > 0;
        }
    }

    // 更新用户基本信息
    public boolean updateProfile(UserInfo user) throws SQLException {
        String sql = "UPDATE user_info SET nick_name = ?, avatar_url = ?, gender = ?, " +
                "country = ?, province = ?, city = ?, updated_at = CURRENT_TIMESTAMP " +
                "WHERE openid = ?";

        try (Connection conn = DatabaseManager.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {

            int index = 1;
            pstmt.setString(index++, user.getNickName());
            pstmt.setString(index++, user.getAvatarUrl());
            pstmt.setInt(index++, user.getGender());
            pstmt.setString(index++, user.getCountry());
            pstmt.setString(index++, user.getProvince());
            pstmt.setString(index++, user.getCity());
            pstmt.setString(index++, user.getOpenId());

            return pstmt.executeUpdate() > 0;
        }
    }

    // 更新session_key
    public boolean updateSessionKey(String openId, String sessionKey) throws SQLException {
        String sql = "UPDATE user_info SET session_key = ? WHERE openid = ?";

        try (Connection conn = DatabaseManager.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {

            pstmt.setString(1, sessionKey);
            pstmt.setString(2, openId);
            return pstmt.executeUpdate() > 0;
        }
    }

    // 分页查询用户列表
    public List<UserInfo> findAll(int page, int size) throws SQLException {
        List<UserInfo> users = new ArrayList<>();
        String sql = "SELECT id, openid, unionid, nick_name, avatar_url, gender, " +
                "country, province, city, created_at, updated_at, last_login, " +
                "session_key, status FROM user_info WHERE status = 1 " +
                "ORDER BY id DESC LIMIT ? OFFSET ?";

        int offset = (page - 1) * size;

        try (Connection conn = DatabaseManager.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {

            pstmt.setInt(1, size);
            pstmt.setInt(2, offset);

            try (ResultSet rs = pstmt.executeQuery()) {
                while (rs.next()) {
                    users.add(mapResultSetToUserInfo(rs));
                }
            }
        }
        return users;
    }

    // 统计用户总数
    public int countAll() throws SQLException {
        String sql = "SELECT COUNT(*) as total FROM user_info WHERE status = 1";

        try (Connection conn = DatabaseManager.getConnection();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {

            if (rs.next()) {
                return rs.getInt("total");
            }
        }
        return 0;
    }

    // 根据状态查询用户
    public List<UserInfo> findByStatus(Integer status) throws SQLException {
        List<UserInfo> users = new ArrayList<>();
        String sql = "SELECT id, openid, unionid, nick_name, avatar_url, gender, " +
                "country, province, city, created_at, updated_at, last_login, " +
                "session_key, status FROM user_info WHERE status = ? ORDER BY id DESC";

        try (Connection conn = DatabaseManager.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {

            pstmt.setInt(1, status);

            try (ResultSet rs = pstmt.executeQuery()) {
                while (rs.next()) {
                    users.add(mapResultSetToUserInfo(rs));
                }
            }
        }
        return users;
    }

    // 更新用户状态
    public boolean updateStatus(String openId, Integer status) throws SQLException {
        String sql = "UPDATE user_info SET status = ?, updated_at = CURRENT_TIMESTAMP WHERE openid = ?";

        try (Connection conn = DatabaseManager.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {

            pstmt.setInt(1, status);
            pstmt.setString(2, openId);
            return pstmt.executeUpdate() > 0;
        }
    }

    // 删除用户（逻辑删除）
    public boolean deleteByOpenId(String openId) throws SQLException {
        return updateStatus(openId, 0);
    }

    // ResultSet 到 UserInfo 的映射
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
        user.setCreatedAt(rs.getTimestamp("created_at"));
        user.setUpdatedAt(rs.getTimestamp("updated_at"));
        user.setLastLogin(rs.getTimestamp("last_login"));
        user.setSessionKey(rs.getString("session_key"));
        user.setStatus(rs.getInt("status"));

        return user;
    }

    // 在 UserInfoDAO 类中添加以下方法
    public boolean updatePhoneNumber(String openId, String phoneNumber, String countryCode) throws SQLException {
        String sql = "UPDATE user_info SET phone_number = ?, country_code = ?, updated_at = NOW() WHERE openid = ?";

        try (Connection conn = DatabaseManager.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {

            pstmt.setString(1, phoneNumber);
            pstmt.setString(2, countryCode);
            pstmt.setString(3, openId);

            return pstmt.executeUpdate() > 0;
        }
    }
}