package com.example.fc.mysql.dao;

import com.example.fc.mysql.DatabaseManager;
import com.example.fc.mysql.model.UserSession;
import java.sql.*;
import java.util.Date;
import java.util.Optional;

public class UserSessionDAO {

    // 创建新会话
    public Long createSession(UserSession session) throws SQLException {
        String sql = "INSERT INTO user_sessions (openid, session_key, token, expires_at) " +
                "VALUES (?, ?, ?, ?)";

        try (Connection conn = DatabaseManager.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {

            int index = 1;
            pstmt.setString(index++, session.getOpenId());
            pstmt.setString(index++, session.getSessionKey());
            pstmt.setString(index++, session.getToken());
            pstmt.setTimestamp(index++, new Timestamp(session.getExpiresAt().getTime()));

            pstmt.executeUpdate();

            try (ResultSet rs = pstmt.getGeneratedKeys()) {
                if (rs.next()) {
                    return rs.getLong(1);
                }
            }
        }
        return null;
    }

    // 根据token查找有效会话
    public Optional<UserSession> findValidByToken(String token) throws SQLException {
        String sql = "SELECT id, openid, session_key, token, created_at, expires_at, is_valid " +
                "FROM user_sessions WHERE token = ? AND is_valid = 1 AND expires_at > NOW()";

        try (Connection conn = DatabaseManager.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {

            pstmt.setString(1, token);

            try (ResultSet rs = pstmt.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapResultSetToUserSession(rs));
                }
            }
        }
        return Optional.empty();
    }

    // 根据openid查找最新有效会话
    public Optional<UserSession> findLatestValidByOpenId(String openId) throws SQLException {
        String sql = "SELECT id, openid, session_key, token, created_at, expires_at, is_valid " +
                "FROM user_sessions WHERE openid = ? AND is_valid = 1 AND expires_at > NOW() " +
                "ORDER BY created_at DESC LIMIT 1";

        try (Connection conn = DatabaseManager.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {

            pstmt.setString(1, openId);

            try (ResultSet rs = pstmt.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapResultSetToUserSession(rs));
                }
            }
        }
        return Optional.empty();
    }

    // 使会话失效
    public boolean invalidateToken(String token) throws SQLException {
        String sql = "UPDATE user_sessions SET is_valid = 0 WHERE token = ?";

        try (Connection conn = DatabaseManager.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {

            pstmt.setString(1, token);
            return pstmt.executeUpdate() > 0;
        }
    }

    // 使用户所有会话失效
    public boolean invalidateAllByOpenId(String openId) throws SQLException {
        String sql = "UPDATE user_sessions SET is_valid = 0 WHERE openid = ?";

        try (Connection conn = DatabaseManager.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {

            pstmt.setString(1, openId);
            return pstmt.executeUpdate() > 0;
        }
    }

    // 清理过期会话
    public int cleanupExpiredSessions() throws SQLException {
        String sql = "UPDATE user_sessions SET is_valid = 0 WHERE expires_at <= NOW() AND is_valid = 1";

        try (Connection conn = DatabaseManager.getConnection();
             Statement stmt = conn.createStatement()) {

            return stmt.executeUpdate(sql);
        }
    }

    // 删除过期会话（物理删除）
    public int deleteExpiredSessions() throws SQLException {
        String sql = "DELETE FROM user_sessions WHERE expires_at <= DATE_SUB(NOW(), INTERVAL 7 DAY)";

        try (Connection conn = DatabaseManager.getConnection();
             Statement stmt = conn.createStatement()) {

            return stmt.executeUpdate(sql);
        }
    }

    // 更新会话过期时间
    public boolean updateExpiry(String token, Date newExpiresAt) throws SQLException {
        String sql = "UPDATE user_sessions SET expires_at = ? WHERE token = ? AND is_valid = 1";

        try (Connection conn = DatabaseManager.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {

            pstmt.setTimestamp(1, new Timestamp(newExpiresAt.getTime()));
            pstmt.setString(2, token);
            return pstmt.executeUpdate() > 0;
        }
    }

    // 验证会话有效性
    public boolean isValidSession(String token, String openId) throws SQLException {
        String sql = "SELECT COUNT(*) as count FROM user_sessions " +
                "WHERE token = ? AND openid = ? AND is_valid = 1 AND expires_at > NOW()";

        try (Connection conn = DatabaseManager.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {

            pstmt.setString(1, token);
            pstmt.setString(2, openId);

            try (ResultSet rs = pstmt.executeQuery()) {
                if (rs.next()) {
                    return rs.getInt("count") > 0;
                }
            }
        }
        return false;
    }

    // ResultSet 到 UserSession 的映射
    private UserSession mapResultSetToUserSession(ResultSet rs) throws SQLException {
        UserSession session = new UserSession();

        session.setId(rs.getLong("id"));
        session.setOpenId(rs.getString("openid"));
        session.setSessionKey(rs.getString("session_key"));
        session.setToken(rs.getString("token"));
        session.setCreatedAt(rs.getTimestamp("created_at"));
        session.setExpiresAt(rs.getTimestamp("expires_at"));
        session.setIsValid(rs.getInt("is_valid"));

        return session;
    }
}