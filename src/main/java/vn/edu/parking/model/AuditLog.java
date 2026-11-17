package vn.edu.parking.model;

import java.time.LocalDateTime;

/**
 * Nhật ký thao tác quan trọng trong hệ thống.
 */
public class AuditLog {
    private long id;
    private String username;
    private String action;
    private String details;
    private LocalDateTime createdAt;

    public AuditLog() {
    }

    public AuditLog(long id, String username, String action, String details, LocalDateTime createdAt) {
        this.id = id;
        this.username = username;
        this.action = action;
        this.details = details;
        this.createdAt = createdAt;
    }

    public long getId() {
        return id;
    }

    public void setId(long id) {
        this.id = id;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getAction() {
        return action;
    }

    public void setAction(String action) {
        this.action = action;
    }

    public String getDetails() {
        return details;
    }

    public void setDetails(String details) {
        this.details = details;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }
}
