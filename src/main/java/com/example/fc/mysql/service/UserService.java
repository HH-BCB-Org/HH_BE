package com.example.fc.mysql.service;

import com.example.fc.mysql.dao.UserInfoDAO;
import com.example.fc.mysql.dao.UserSessionDAO;
import com.example.fc.mysql.model.UserInfo;
import com.example.fc.mysql.model.UserSession;
import java.sql.SQLException;
import java.util.Date;
import java.util.Optional;
import java.util.UUID;

public class UserService {

    private final UserInfoDAO userInfoDAO = new UserInfoDAO();
    private final UserSessionDAO userSessionDAO = new UserSessionDAO();

    // 用户登录/注册
    public UserSession loginOrRegister(UserInfo userInfo, String sessionKey) throws SQLException {
        // 1. 设置sessionKey
        userInfo.setSessionKey(sessionKey);

        // 2. 插入或更新用户信息
        userInfoDAO.upsert(userInfo);

        // 3. 更新最后登录时间
        userInfoDAO.updateLastLogin(userInfo.getOpenId());

        // 4. 使旧会话失效
        userSessionDAO.invalidateAllByOpenId(userInfo.getOpenId());

        // 5. 创建新会话
        UserSession session = new UserSession();
        session.setOpenId(userInfo.getOpenId());
        session.setSessionKey(sessionKey);
        session.setToken(generateToken());
        session.setExpiresAt(calculateExpiryDate());

        userSessionDAO.createSession(session);

        return session;
    }

    // 验证token
    public boolean validateToken(String token) throws SQLException {
        Optional<UserSession> sessionOpt = userSessionDAO.findValidByToken(token);
        if (sessionOpt.isPresent()) {
            UserSession session = sessionOpt.get();

            // 检查是否快过期，如果是则更新过期时间
            if (session.getRemainingSeconds() < 3600) { // 剩余时间小于1小时
                Date newExpiry = calculateExpiryDate();
                userSessionDAO.updateExpiry(token, newExpiry);
                session.setExpiresAt(newExpiry);
            }

            return true;
        }
        return false;
    }

    // 获取用户信息
    public Optional<UserInfo> getUserByToken(String token) throws SQLException {
        Optional<UserSession> sessionOpt = userSessionDAO.findValidByToken(token);
        if (sessionOpt.isPresent()) {
            UserSession session = sessionOpt.get();
            return userInfoDAO.findByOpenId(session.getOpenId());
        }
        return Optional.empty();
    }

    // 登出
    public boolean logout(String token) throws SQLException {
        return userSessionDAO.invalidateToken(token);
    }

    // 更新用户信息
    public boolean updateProfile(String token, UserInfo userInfo) throws SQLException {
        Optional<UserInfo> currentUserOpt = getUserByToken(token);
        if (currentUserOpt.isPresent()) {
            UserInfo currentUser = currentUserOpt.get();

            // 只能更新自己的信息
            if (!currentUser.getOpenId().equals(userInfo.getOpenId())) {
                return false;
            }

            return userInfoDAO.updateProfile(userInfo);
        }
        return false;
    }

    // 清理过期会话
    public int cleanupExpiredSessions() throws SQLException {
        return userSessionDAO.cleanupExpiredSessions();
    }

    // 生成随机token
    private String generateToken() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    // 计算过期时间（默认7天后）
    private Date calculateExpiryDate() {
        return new Date(System.currentTimeMillis() + 7 * 24 * 60 * 60 * 1000L);
    }

    // 计算过期时间（自定义天数）
    private Date calculateExpiryDate(int days) {
        return new Date(System.currentTimeMillis() + days * 24 * 60 * 60 * 1000L);
    }
}