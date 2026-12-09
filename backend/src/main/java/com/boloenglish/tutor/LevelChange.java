package com.boloenglish.tutor;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.Instant;

/** One change of a learner's level and why it happened. The newest row is where the promotion streak starts. */
@Entity
@Table(name = "level_change", indexes = @Index(name = "ix_level_change_user", columnList = "userId, createdAt"))
public class LevelChange {
    public static final String PROMOTION = "promotion";
    public static final String PLACEMENT = "placement";
    public static final String MANUAL = "manual";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long userId;

    @Column(nullable = false, length = 10)
    private String fromLevel;

    @Column(nullable = false, length = 10)
    private String toLevel;

    /** promotion | placement | manual */
    @Column(nullable = false, length = 20)
    private String reason;

    /** the session that caused a promotion, or the level check whose result was accepted */
    private Long sessionId;

    /** for a promotion: the assessment of the session that completed the streak */
    @Column(columnDefinition = "text")
    private String evidenceJson;

    @Column(nullable = false)
    private Instant createdAt = Instant.now();

    protected LevelChange() {}

    public LevelChange(Long userId, String fromLevel, String toLevel, String reason, Long sessionId, String evidenceJson) {
        this.userId = userId;
        this.fromLevel = fromLevel;
        this.toLevel = toLevel;
        this.reason = reason;
        this.sessionId = sessionId;
        this.evidenceJson = evidenceJson;
    }

    public Long getId() { return id; }
    public Long getUserId() { return userId; }
    public String getFromLevel() { return fromLevel; }
    public String getToLevel() { return toLevel; }
    public String getReason() { return reason; }
    public Long getSessionId() { return sessionId; }
    public String getEvidenceJson() { return evidenceJson; }
    public Instant getCreatedAt() { return createdAt; }
}
