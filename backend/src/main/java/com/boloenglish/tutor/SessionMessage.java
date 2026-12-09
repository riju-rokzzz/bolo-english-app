package com.boloenglish.tutor;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

/** One line of the conversation as the model sees it: what the learner said, or what the tutor replied. */
@Entity
@Table(name = "session_message", indexes = @Index(name = "ix_message_session", columnList = "sessionId, seq"))
public class SessionMessage {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long sessionId;

    private int seq;

    /** user | assistant */
    @Column(nullable = false, length = 12)
    private String role;

    @Column(columnDefinition = "text", nullable = false)
    private String content;

    /** who said an AI line in a debate or group discussion (a tutor id); null for the learner and everywhere else */
    @Column(length = 40)
    private String speaker;

    protected SessionMessage() {}

    public SessionMessage(Long sessionId, int seq, String role, String content) {
        this.sessionId = sessionId;
        this.seq = seq;
        this.role = role;
        this.content = content;
    }

    public SessionMessage(Long sessionId, int seq, String role, String content, String speaker) {
        this(sessionId, seq, role, content);
        this.speaker = speaker;
    }

    public Long getId() { return id; }
    public Long getSessionId() { return sessionId; }
    public int getSeq() { return seq; }
    public String getRole() { return role; }
    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }
    public String getSpeaker() { return speaker; }
}
