package com.example.fc.mysql.model;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.Date;

@JsonInclude(JsonInclude.Include.NON_NULL)
public class UserSession {

    // 主键
    private Long id;

    // 用户关联
    private String openId;

    // 会话信息
    @JsonIgnore
    private String sessionKey;
    private String token;

    // 时间字段
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date createdAt;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date expiresAt;

    // 状态
    private Integer isValid;  // 1:有效 0:无效

    // 构造函数
    public UserSession() {
        this.isValid = 1;
    }

    public UserSession(String openId, String sessionKey, String token, Date expiresAt) {
        this.openId = openId;
        this.sessionKey = sessionKey;
        this.token = token;
        this.expiresAt = expiresAt;
        this.isValid = 1;
    }

    // Getter 和 Setter
    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getOpenId() {
        return openId;
    }

    public void setOpenId(String openId) {
        this.openId = openId;
    }

    public String getSessionKey() {
        return sessionKey;
    }

    public void setSessionKey(String sessionKey) {
        this.sessionKey = sessionKey;
    }

    public String getToken() {
        return token;
    }

    public void setToken(String token) {
        this.token = token;
    }

    public Date getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Date createdAt) {
        this.createdAt = createdAt;
    }

    public Date getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(Date expiresAt) {
        this.expiresAt = expiresAt;
    }

    public Integer getIsValid() {
        return isValid;
    }

    public void setIsValid(Integer isValid) {
        this.isValid = isValid;
    }

    // 业务方法
    public boolean isValid() {
        if (isValid == null || isValid != 1) {
            return false;
        }
        Date now = new Date();
        return expiresAt != null && expiresAt.after(now);
    }

    public boolean isExpired() {
        if (expiresAt == null) {
            return true;
        }
        Date now = new Date();
        return expiresAt.before(now);
    }

    public void invalidate() {
        this.isValid = 0;
    }

    public int getRemainingSeconds() {
        if (expiresAt == null) {
            return 0;
        }
        Date now = new Date();
        long diff = expiresAt.getTime() - now.getTime();
        return (int) (diff / 1000);
    }

    @Override
    public String toString() {
        return "UserSession{" +
                "id=" + id +
                ", openId='" + (openId != null ? openId.substring(0, Math.min(openId.length(), 4)) + "..." : "null") + '\'' +
                ", token='" + (token != null ? token.substring(0, Math.min(token.length(), 8)) + "..." : "null") + '\'' +
                ", isValid=" + isValid +
                ", expiresAt=" + expiresAt +
                '}';
    }
}