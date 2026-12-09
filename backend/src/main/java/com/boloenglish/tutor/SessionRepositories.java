package com.boloenglish.tutor;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;

final class SessionRepositories {
    private SessionRepositories() {}
}

interface PracticeSessionRepository extends JpaRepository<PracticeSession, Long> {
    Optional<PracticeSession> findByIdAndUserId(Long id, Long userId);

    List<PracticeSession> findTop50ByUserIdOrderByStartedAtDesc(Long userId);

    /** The learner's latest finished sessions at one level since a moment, newest first: the promotion streak. */
    List<PracticeSession> findTop30ByUserIdAndKindAndStatusAndLevelAndFinishedAtAfterOrderByFinishedAtDesc(
            Long userId, String kind, String status, String level, Instant after);
}

interface LevelChangeRepository extends JpaRepository<LevelChange, Long> {
    Optional<LevelChange> findFirstByUserIdOrderByCreatedAtDescIdDesc(Long userId);

    List<LevelChange> findByUserIdOrderByCreatedAtAscIdAsc(Long userId);
}

interface SessionMessageRepository extends JpaRepository<SessionMessage, Long> {
    List<SessionMessage> findBySessionIdOrderBySeqAsc(Long sessionId);

    List<SessionMessage> findBySessionIdAndSeqIn(Long sessionId, Collection<Integer> seqs);

    int countBySessionId(Long sessionId);

    /** Drops lines of a beat that the learner never heard. */
    @Transactional
    void deleteBySessionIdAndSeqIn(Long sessionId, Collection<Integer> seqs);

    @Transactional
    void deleteBySessionId(Long sessionId);
}

interface SessionTurnRepository extends JpaRepository<SessionTurn, Long> {
    List<SessionTurn> findBySessionIdOrderBySeqAsc(Long sessionId);

    int countBySessionId(Long sessionId);

    @Transactional
    void deleteBySessionId(Long sessionId);
}
