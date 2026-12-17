package com.example.fc.mysql.model;

import java.util.Date;

/**
 * 用户实体类，对应 users 表
 */
public class User {
    
    private Long userId;
    private String username;
    private String passwordHash;
    private String phone;
    private String nickname;
    private String avatar;
    private Integer gender;        // 0-未知，1-男，2-女
    private Integer points;        // 积分
    private Integer status;        // 0-正常，1-禁用
    
    // 微信关联字段
    private String wechatMiniOpenid;
    private String wechatMpOpenid;
    private String wechatUnionid;
    
    private Date createdAt;
    private Date updatedAt;
    private Date lastLogin;
    
    // 构造方法
    public User() {
    }
    
    public User(Long userId) {
        this.userId = userId;
    }
    
    // Getter 和 Setter 方法
    public Long getUserId() {
        return userId;
    }
    
    public void setUserId(Long userId) {
        this.userId = userId;
    }
    
    public String getUsername() {
        return username;
    }
    
    public void setUsername(String username) {
        this.username = username;
    }
    
    public String getPasswordHash() {
        return passwordHash;
    }
    
    public void setPasswordHash(String passwordHash) {
        this.passwordHash = passwordHash;
    }
    
    public String getPhone() {
        return phone;
    }
    
    public void setPhone(String phone) {
        this.phone = phone;
    }
    
    public String getNickname() {
        return nickname;
    }
    
    public void setNickname(String nickname) {
        this.nickname = nickname;
    }
    
    public String getAvatar() {
        return avatar;
    }
    
    public void setAvatar(String avatar) {
        this.avatar = avatar;
    }
    
    public Integer getGender() {
        return gender;
    }
    
    public void setGender(Integer gender) {
        this.gender = gender;
    }
    
    public Integer getPoints() {
        return points;
    }
    
    public void setPoints(Integer points) {
        this.points = points;
    }
    
    public Integer getStatus() {
        return status;
    }
    
    public void setStatus(Integer status) {
        this.status = status;
    }
    
    public String getWechatMiniOpenid() {
        return wechatMiniOpenid;
    }
    
    public void setWechatMiniOpenid(String wechatMiniOpenid) {
        this.wechatMiniOpenid = wechatMiniOpenid;
    }
    
    public String getWechatMpOpenid() {
        return wechatMpOpenid;
    }
    
    public void setWechatMpOpenid(String wechatMpOpenid) {
        this.wechatMpOpenid = wechatMpOpenid;
    }
    
    public String getWechatUnionid() {
        return wechatUnionid;
    }
    
    public void setWechatUnionid(String wechatUnionid) {
        this.wechatUnionid = wechatUnionid;
    }
    
    public Date getCreatedAt() {
        return createdAt;
    }
    
    public void setCreatedAt(Date createdAt) {
        this.createdAt = createdAt;
    }
    
    public Date getUpdatedAt() {
        return updatedAt;
    }
    
    public void setUpdatedAt(Date updatedAt) {
        this.updatedAt = updatedAt;
    }
    
    public Date getLastLogin() {
        return lastLogin;
    }
    
    public void setLastLogin(Date lastLogin) {
        this.lastLogin = lastLogin;
    }
    
    /**
     * 转换为轻量级 JSON（不含敏感字段）
     */
    public String toSecureJson() {
        StringBuilder sb = new StringBuilder();
        sb.append("{");
        sb.append("\"userId\":").append(userId).append(",");
        if (username != null) sb.append("\"username\":\"").append(escapeJson(username)).append("\",");
        if (phone != null) sb.append("\"phone\":\"").append(escapeJson(phone)).append("\",");
        if (nickname != null) sb.append("\"nickname\":\"").append(escapeJson(nickname)).append("\",");
        if (avatar != null) sb.append("\"avatar\":\"").append(escapeJson(avatar)).append("\",");
        if (gender != null) sb.append("\"gender\":").append(gender).append(",");
        if (points != null) sb.append("\"points\":").append(points);
        sb.append("}");
        return sb.toString();
    }
    
    /**
     * 完整 JSON（包含所有字段）
     */
    public String toFullJson() {
        StringBuilder sb = new StringBuilder();
        sb.append("{");
        sb.append("\"userId\":").append(userId).append(",");
        if (username != null) sb.append("\"username\":\"").append(escapeJson(username)).append("\",");
        if (passwordHash != null) sb.append("\"passwordHash\":\"").append(escapeJson(passwordHash)).append("\",");
        if (phone != null) sb.append("\"phone\":\"").append(escapeJson(phone)).append("\",");
        if (nickname != null) sb.append("\"nickname\":\"").append(escapeJson(nickname)).append("\",");
        if (avatar != null) sb.append("\"avatar\":\"").append(escapeJson(avatar)).append("\",");
        if (gender != null) sb.append("\"gender\":").append(gender).append(",");
        if (points != null) sb.append("\"points\":").append(points).append(",");
        if (status != null) sb.append("\"status\":").append(status).append(",");
        if (wechatMiniOpenid != null) sb.append("\"wechatMiniOpenid\":\"").append(escapeJson(wechatMiniOpenid)).append("\",");
        if (wechatMpOpenid != null) sb.append("\"wechatMpOpenid\":\"").append(escapeJson(wechatMpOpenid)).append("\",");
        if (wechatUnionid != null) sb.append("\"wechatUnionid\":\"").append(escapeJson(wechatUnionid)).append("\",");
        if (createdAt != null) sb.append("\"createdAt\":\"").append(createdAt.toString()).append("\",");
        if (updatedAt != null) sb.append("\"updatedAt\":\"").append(updatedAt.toString()).append("\",");
        if (lastLogin != null) sb.append("\"lastLogin\":\"").append(lastLogin.toString()).append("\"");
        sb.append("}");
        return sb.toString();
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
