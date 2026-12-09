package com.boloenglish.auth;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "app_user")
public class User {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 254)
    private String email;

    @Column(nullable = false, length = 100)
    private String passwordHash;

    @Column(nullable = false, length = 80)
    private String name;

    /** The learner's preferences (provider, models, feedback options). API keys are never stored. */
    @Column(columnDefinition = "text")
    private String settingsJson;

    /** The adaptive weak-point tracker, see {@code WeakTracker}. */
    @Column(columnDefinition = "text")
    private String weakJson;

    /** The learner's current level code; null until it is first set (then Intermediate applies). */
    @Column(length = 10)
    private String level;

    @Column(nullable = false)
    private Instant createdAt = Instant.now();

    public Long getId() { return id; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getPasswordHash() { return passwordHash; }
    public void setPasswordHash(String passwordHash) { this.passwordHash = passwordHash; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getSettingsJson() { return settingsJson; }
    public void setSettingsJson(String settingsJson) { this.settingsJson = settingsJson; }
    public String getWeakJson() { return weakJson; }
    public void setWeakJson(String weakJson) { this.weakJson = weakJson; }
    public String getLevel() { return level; }
    public void setLevel(String level) { this.level = level; }
    public Instant getCreatedAt() { return createdAt; }
}
