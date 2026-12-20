package com.campusx.user;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * JPA entity for the users table. Entities stay inside the service layer; controllers only see
 * record DTOs such as UserResponse. JPA needs a no-arg constructor, hence the protected one.
 */
@Entity
@Table(name = "users")
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private String email;

    @Column(name = "password_hash", nullable = false)
    private String passwordHash;

    @Column(nullable = false)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Role role;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "email_verified", nullable = false)
    private boolean emailVerified;

    @Column(nullable = false)
    private boolean banned;

    /** Opt-out for match emails (95%+ matches and the user's own reminder timers). */
    @Column(name = "email_alerts", nullable = false)
    private boolean emailAlerts = true;

    /** Running totals of the stars this user received (V8); average = sum / count. */
    @Column(name = "rating_sum", nullable = false)
    private int ratingSum;

    @Column(name = "rating_count", nullable = false)
    private int ratingCount;

    protected User() {
    }

    public User(String email, String passwordHash, String name, Role role) {
        this.email = email;
        this.passwordHash = passwordHash;
        this.name = name;
        this.role = role;
        this.createdAt = Instant.now();
    }

    public void markEmailVerified() {
        this.emailVerified = true;
    }

    public void changePassword(String newHash) {
        this.passwordHash = newHash;
    }

    public void ban() {
        this.banned = true;
    }

    public void unban() {
        this.banned = false;
    }

    public void promoteToAdmin() {
        this.role = Role.ADMIN;
    }

    public void setEmailAlerts(boolean emailAlerts) {
        this.emailAlerts = emailAlerts;
    }

    public boolean isEmailVerified() {
        return emailVerified;
    }

    public boolean isBanned() {
        return banned;
    }

    public boolean isEmailAlerts() {
        return emailAlerts;
    }

    public Long getId() {
        return id;
    }

    public String getEmail() {
        return email;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public String getName() {
        return name;
    }

    public Role getRole() {
        return role;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public int getRatingCount() {
        return ratingCount;
    }

    /** Average stars rounded to one decimal, or null before the first rating. */
    public Double getRatingAverage() {
        return ratingCount == 0 ? null : Math.round(10.0 * ratingSum / ratingCount) / 10.0;
    }
}
