package com.boloenglish.tutor;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.Instant;

/** One practice conversation, exam or level check of a learner. */
@Entity
@Table(name = "practice_session", indexes = @Index(name = "ix_session_user", columnList = "userId, startedAt"))
public class PracticeSession {
    public static final String PRACTICE = "practice";
    public static final String PLACEMENT = "placement";
    public static final String ACTIVE = "ACTIVE";
    public static final String FINISHED = "FINISHED";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long userId;

    /** practice | placement */
    @Column(nullable = false, length = 20)
    private String kind;

    /** free | coach | exam | debate | gd | greet */
    @Column(nullable = false, length = 20)
    private String mode;

    @Column(nullable = false, length = 10)
    private String level;

    /**
     * a scenario key; an exam topic key in exam mode; a motion or topic id in a debate or group discussion; in a
     * greetings practice "mixed", "full", "office" or a situation id
     */
    @Column(nullable = false, length = 40)
    private String scenario;

    @Column(length = 80)
    private String topic;

    @Column(nullable = false, length = 40)
    private String tutorId;

    /** the feedback options the session was started with (strictness and the feedback toggles) */
    @Column(columnDefinition = "text")
    private String optionsJson;

    @Column(nullable = false, length = 20)
    private String status = ACTIVE;

    private int examPart;
    private int examTurn;
    private boolean examFinished;

    private int placementIndex;

    /** the graded answers of a level check so far */
    @Column(columnDefinition = "text")
    private String placementJson;

    /** the sentence the learner was last asked to repeat, compared with their next utterance */
    @Column(columnDefinition = "text")
    private String pendingDrill;

    /** delivery metrics of the learner's latest recording, quoted in the next tutor prompt */
    @Column(columnDefinition = "text")
    private String lastDeliveryJson;

    /** the end-of-session report, or the level check result */
    @Column(columnDefinition = "text")
    private String reportJson;

    @Column(nullable = false)
    private Instant startedAt = Instant.now();

    private Instant finishedAt;

    /** the state of a debate or group discussion (see RoomState); null in every other session */
    @Column(columnDefinition = "text")
    private String roomJson;

    /** how this session counted towards the next level (see LevelService); null until it is finished */
    @Column(columnDefinition = "text")
    private String levelJson;

    /** the scenes of a greetings practice and where it stands (see GreetRules); null in every other session */
    @Column(columnDefinition = "text")
    private String greetJson;

    public boolean isExam() { return "exam".equals(mode) && PRACTICE.equals(kind); }
    public boolean isPlacement() { return PLACEMENT.equals(kind); }
    public boolean isDebate() { return "debate".equals(mode) && PRACTICE.equals(kind); }
    public boolean isGd() { return "gd".equals(mode) && PRACTICE.equals(kind); }
    /** A debate or a group discussion: several voices, fixed structure, state in roomJson. */
    public boolean isRoom() { return isDebate() || isGd(); }
    /** Greetings practice: a run of short role-play scenes, state in greetJson. */
    public boolean isGreet() { return "greet".equals(mode) && PRACTICE.equals(kind); }
    /** Anything that is not a free-form chat: no drills, no adaptive steering, no changes mid-way. */
    public boolean isStructured() { return isExam() || isRoom() || isGreet(); }
    public boolean isActive() { return ACTIVE.equals(status); }

    public Long getId() { return id; }
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public String getKind() { return kind; }
    public void setKind(String kind) { this.kind = kind; }
    public String getMode() { return mode; }
    public void setMode(String mode) { this.mode = mode; }
    public String getLevel() { return level; }
    public void setLevel(String level) { this.level = level; }
    public String getScenario() { return scenario; }
    public void setScenario(String scenario) { this.scenario = scenario; }
    public String getTopic() { return topic; }
    public void setTopic(String topic) { this.topic = topic; }
    public String getTutorId() { return tutorId; }
    public void setTutorId(String tutorId) { this.tutorId = tutorId; }
    public String getOptionsJson() { return optionsJson; }
    public void setOptionsJson(String optionsJson) { this.optionsJson = optionsJson; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public int getExamPart() { return examPart; }
    public void setExamPart(int examPart) { this.examPart = examPart; }
    public int getExamTurn() { return examTurn; }
    public void setExamTurn(int examTurn) { this.examTurn = examTurn; }
    public boolean isExamFinished() { return examFinished; }
    public void setExamFinished(boolean examFinished) { this.examFinished = examFinished; }
    public int getPlacementIndex() { return placementIndex; }
    public void setPlacementIndex(int placementIndex) { this.placementIndex = placementIndex; }
    public String getPlacementJson() { return placementJson; }
    public void setPlacementJson(String placementJson) { this.placementJson = placementJson; }
    public String getPendingDrill() { return pendingDrill; }
    public void setPendingDrill(String pendingDrill) { this.pendingDrill = pendingDrill; }
    public String getLastDeliveryJson() { return lastDeliveryJson; }
    public void setLastDeliveryJson(String lastDeliveryJson) { this.lastDeliveryJson = lastDeliveryJson; }
    public String getReportJson() { return reportJson; }
    public void setReportJson(String reportJson) { this.reportJson = reportJson; }
    public Instant getStartedAt() { return startedAt; }
    public Instant getFinishedAt() { return finishedAt; }
    public void setFinishedAt(Instant finishedAt) { this.finishedAt = finishedAt; }
    public String getRoomJson() { return roomJson; }
    public void setRoomJson(String roomJson) { this.roomJson = roomJson; }
    public String getLevelJson() { return levelJson; }
    public void setLevelJson(String levelJson) { this.levelJson = levelJson; }
    public String getGreetJson() { return greetJson; }
    public void setGreetJson(String greetJson) { this.greetJson = greetJson; }
}
