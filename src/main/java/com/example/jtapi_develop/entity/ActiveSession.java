package com.example.jtapi_develop.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

@Entity
@Table(name = "active_sessions")
public class ActiveSession {

    @Id
    private String sessionId;
    private String userId;
    private String userRole;
    private String extension;  // 新增分機號碼欄位
    private LocalDateTime loginTime;
    private LocalDateTime lastHeartbeatTime;

    // Constructors, Getters and Setters
    public ActiveSession() {
    }

    public ActiveSession(String sessionId, String userId, String userRole, String extension, LocalDateTime loginTime, LocalDateTime lastHeartbeatTime) {
        this.sessionId = sessionId;
        this.userId = userId;
        this.userRole = userRole;
        this.extension = extension;
        this.loginTime = loginTime;
        this.lastHeartbeatTime = LocalDateTime.now();
    }

    public String getSessionId() {
        return sessionId;
    }

    public void setSessionId(String sessionId) {
        this.sessionId = sessionId;
    }

    public String getUserId() {
        return userId;
    }

    public void setUserId(String userId) {
        this.userId = userId;
    }

    public String getUserRole() {
        return userRole;
    }

    public void setUserRole(String userRole) {
        this.userRole = userRole;
    }

    public LocalDateTime getLoginTime() {
        return loginTime;
    }

    public void setLoginTime(LocalDateTime loginTime) {
        this.loginTime = loginTime;
    }

     public LocalDateTime getLastHeartbeatTime() {
        return lastHeartbeatTime;
    }

    public void setLastHeartbeatTime(LocalDateTime lastHeartbeatTime) {
        this.lastHeartbeatTime = lastHeartbeatTime;
    }

    public String getExtension() {
        return extension;
    }

    public void setExtension(String extension) {
        this.extension = extension;
    }
}