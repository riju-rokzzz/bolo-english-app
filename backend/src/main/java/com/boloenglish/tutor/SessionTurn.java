package com.boloenglish.tutor;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

/** The graded record of one learner turn: the grades, mistakes and delivery measurements behind the report. */
@Entity
@Table(name = "session_turn", indexes = @Index(name = "ix_turn_session", columnList = "sessionId, seq"))
public class SessionTurn {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long sessionId;

    private int seq;

    @Column(columnDefinition = "text", nullable = false)
    private String dataJson;

    protected SessionTurn() {}

    public SessionTurn(Long sessionId, int seq, String dataJson) {
        this.sessionId = sessionId;
        this.seq = seq;
        this.dataJson = dataJson;
    }

    public Long getId() { return id; }
    public Long getSessionId() { return sessionId; }
    public int getSeq() { return seq; }
    public String getDataJson() { return dataJson; }
}
