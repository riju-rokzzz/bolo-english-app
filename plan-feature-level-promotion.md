# Plan: Level promotion ("eligible for the next level")

After every finished practice session the server checks whether the learner is ready for the next level. When they are, it promotes them, shows it in the report, and stores the decision and its evidence in the database.

Today the level is only a dropdown in the browser: it is not saved, and nothing ever changes it except the learner (or the level check, when they accept its result).

---

## 0. Decisions

| Question | Decision |
|---|---|
| Who decides? | **The server, from the stored per-turn grades.** The model does not decide; it is told the decision and explains it in the report's `level_advice`, so the two can never disagree. |
| One good session, or several? | **Three strong sessions in a row** at the learner's current level. One session is too noisy to move someone up. |
| Automatic, or ask first? | **Automatic**, shown in the report with a **"Stay at <old level>"** button that undoes it. |
| Demotion? | **No.** The report text may still suggest an easier level; the learner changes it themselves. |
| Which sessions count? | Free, Coach, Exam, Debate and Group Discussion. Not the level check (it has its own result). |
| What is above Advanced? | Business, Academic and Orator are three parallel tracks, so the app cannot pick one. At Advanced the outcome is **"ready for a Proficient track"** and the learner chooses from the Level menu. On a Proficient track there is nothing above. |
| Where do the numbers live? | `catalog.json` → `promotion`, so they can be tuned without code changes. |

Ladder: `A1 → A2 → B1 → B2 → C1`, then a track of the learner's choice.

---

## 1. The rule

All thresholds come from `catalog.json`:

```json
"promotion": { "sessions": 3, "minTurns": 4, "minWords": 60, "core": 8, "floor": 7, "delivery": 6 }
```

### 1.1 Assessing one session

From the session's graded turns (`session_turn.dataJson`):

- `turns` = number of graded turns, `words` = words the learner said.
- Averages of `grammar`, `vocabulary`, `coherence`, and of `pronunciation` and `fluency` when they were measured.
- `core` = mean of the grammar, vocabulary and coherence averages.

A session is **counted** when `turns ≥ minTurns`, `words ≥ minWords` and all three core averages exist.
A counted session is **strong** when:

- `core ≥ 8`, and
- each of grammar, vocabulary, coherence `≥ 7`, and
- fluency `≥ 6` and pronunciation `≥ 6` (each only when measured).

Grades are already given "relative to what is expected at this level" (see `PromptBuilder.LEVEL_MATCHING`), so 8+ means the learner is outperforming the level.

Every failed condition produces a learner-facing reason, e.g. "Grammar averaged 6.4/10 – 7 or more is needed."

### 1.2 The streak

Streak = this session (if strong) plus the strong counted sessions directly before it, where "before it" means: the same learner, finished practice sessions **at the learner's current level**, finished **after the last level change**, newest first. Sessions that were not counted (too short) are skipped: they neither build nor break the streak. A counted session that was not strong ends it.

### 1.3 Outcome

| Outcome | When | Effect |
|---|---|---|
| `other_level` | the session's level is not the learner's current level | nothing |
| `top` | the learner is on a Proficient track | nothing |
| `not_counted` | too little speaking | nothing; streak untouched |
| `hold` | counted, not strong | streak back to 0 |
| `progress` | strong, streak below 3 | "2 of 3" shown |
| `promoted` | strong, streak reaches 3, level is A1–B2 | level moves up one step |
| `track_ready` | strong, streak reaches 3, level is C1 | learner is told to pick a track |

---

## 2. Database

`ddl-auto: update` creates all of this; every new column is nullable.

| Where | What | Purpose |
|---|---|---|
| `app_user.level` | varchar(10), null = `B1` | the learner's current level, now saved |
| `practice_session.level_json` | text | the level assessment of that session (§3.1): scores, counted, strong, streak, outcome, reasons |
| new table `level_change` | `id`, `user_id`, `from_level`, `to_level`, `reason` (`promotion` \| `placement` \| `manual`), `session_id` (nullable), `evidence_json`, `created_at` | the history of every level change and why it happened |

For a promotion, `evidence_json` is the session's assessment. The newest row's `created_at` is where the streak starts counting.

---

## 3. Backend

### 3.1 The assessment object (`progress`)

Stored in `level_json`, returned by finish and by session detail:

```json
{
  "level": "B1", "levelName": "Intermediate",
  "outcome": "promoted",
  "counted": true, "strong": true,
  "turns": 8, "words": 240,
  "scores": { "grammar": 8.2, "vocabulary": 8.4, "coherence": 8.5, "pronunciation": null, "fluency": 7.1, "core": 8.4 },
  "streak": 3, "needed": 3,
  "next": "B2", "nextName": "Upper-Intermediate",
  "reasons": ["Grammar, vocabulary and coherence averaged 8.4/10 at this level."]
}
```

The learner's standing (`level` in `/api/me`, and after any change):

```json
{ "level": "B1", "levelName": "Intermediate", "next": "B2", "nextName": "Upper-Intermediate", "streak": 2, "needed": 3 }
```

### 3.2 Files

| File | Change |
|---|---|
| `catalog.json` | add `promotion` |
| `Catalog.java` | `promotion()` |
| `auth/User.java` | `level` column |
| `tutor/PracticeSession.java` | `levelJson` column |
| `tutor/LevelChange.java` (new) | the entity of §2 |
| `tutor/SessionRepositories.java` | `LevelChangeRepository`; a finder for the streak on `PracticeSessionRepository` |
| `tutor/LevelRules.java` (new) | pure rules: `next`, `assess`, `outcome`. No Spring, no database. |
| `tutor/LevelService.java` (new) | `status(user)`, `set(user, body)`, `evaluate(user, session, turns)`, `promptNote(progress)`, `apply(user, session, progress)` |
| `tutor/TutorService.java`, `tutor/RoomService.java` | in `finish`: evaluate → tell the model the decision → save `levelJson` → apply; add `progress` and `level` to the answer. `detail` adds `progress`. |
| `tutor/PromptBuilder.java` | `level_advice` in both report prompts now explains the LEVEL DECISION it is given |
| `auth/AuthController.java` | `level` in `/api/me` and in the sign-in answer; new `PUT /api/me/level` |

### 3.3 Order inside `finish`

1. `evaluate` – read-only; builds the assessment and the outcome.
2. Model call for the report, with `LEVEL DECISION (made by the system …): <one sentence>` appended to the data.
3. Save the session with its report and `levelJson`.
4. `apply` – on `promoted`: set `app_user.level`, insert a `level_change` row. Nothing is written when the model call fails, so a failed report never promotes anyone.

A session that is finished a second time keeps the assessment it got the first time and changes no level.

### 3.4 `PUT /api/me/level`

Body `{ "level": "B2", "source": "manual" | "placement", "sessionId": 12 }` (`source` and `sessionId` optional). Validates the level, saves it, inserts a `level_change` row (`sessionId` is kept only when it is a session of this learner), returns the standing. Used by the Level dropdown, by "Set level to …" after a level check, and by the undo button.

---

## 4. Web

| File | Change |
|---|---|
| `types.ts` | `LevelStatus`, `LevelProgress`; `Me.level`; `FinishResponse.progress/level`; `SessionDetail.progress` |
| `api.ts` | `setLevel(level, source?, sessionId?)` |
| `Tutor.tsx` | level starts from `me.level`; the dropdown and the level-check result save it; after finish a promotion switches the dropdown and writes a chat line; the hint line shows "⭐ 2/3 strong sessions towards Upper-Intermediate" |
| `Dialogs.tsx` | `LevelBlock` in the report: a banner at the top for a promotion (with the "Stay at …" button) or track readiness; otherwise the streak and the reasons under **Level**. Past sessions in History show the same block without the button. |
| `styles.css` | banner style |

---

## 5. Tests

- `LevelRulesTest` (pure): too short is not counted; strong and weak sessions with the right reasons; unmeasured delivery does not block; ladder ends; outcomes for each row of §1.3.
- `LevelFlowTest` (API, scripted model): three strong sessions promote B1 → B2, write a `level_change` row and are told to the model; a weak session resets the streak; a session at another level does not count; `PUT /api/me/level` saves and is returned by `/api/me`; undo restarts the streak.

---

## 6. Not in this plan

- Demotion, and promotion based on anything other than session grades (e.g. exam bands).
- A screen listing the level history (the data is stored; no UI yet).
- Android rebuild (`npx cap sync`) – same web code, not rebuilt here.
