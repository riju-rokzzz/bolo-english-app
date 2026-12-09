# Plan: Debate & Group Discussion

Two new practice modes for Bolo English:

- **Debate.** The learner argues one side of a motion against one AI opponent, in fixed rounds.
- **Group Discussion (GD).** A placement-style GD. The learner joins three AI participants and an AI moderator, has to find their own way into the conversation, and summarises at the end.

This plan is written to be implemented as-is. Every file, field, endpoint and prompt rule below is a decision, not a suggestion. If something in the code contradicts the plan, follow the code's existing conventions and note the deviation in the commit message.

---

## 0. Decisions already made

| Question | Decision |
|---|---|
| Real learners or AI participants? | **AI only.** No real-time rooms, no matchmaking, no shared keys. Multi-user is a separate project. |
| Feedback during the session? | **None shown live** (like Exam). Every turn is still graded and stored; everything appears in the report. |
| Order | **Debate first** (milestone 1), then GD (milestones 2–3), then polish (milestone 4). |
| Who are the AI people? | The existing six tutors in `catalog.json` (name, avatar, voice). No new art. |
| Can motions be typed in by the learner? | **No** in this plan. Curated motions only (guardrails, see §4.4). Custom motions are milestone 4, optional. |
| Do debate/GD mistakes feed the weak-point memory? | **Yes.** Language errors update `WeakTracker` exactly as in free/coach mode. Drill turns and the ADAPTIVE FOCUS prompt block are **off** in these modes. |

---

## 1. How it works for the learner

### 1.1 Debate

Setup: mode **⚔️ Debate**, level, motion (or "Surprise me"), side (**For / Against / Random**), opponent (the selected tutor).

The learner always makes four speeches: opening, rebuttal 1, rebuttal 2, closing. The learner always has the last word.

| Step | Learner is FOR (speaks first) | Learner is AGAINST |
|---|---|---|
| Start | Opponent states the motion, says it argues against, invites the learner to open. 1–2 sentences, no argument. | Opponent states the motion and gives its **opening** (3–5 sentences), then hands over. |
| After learner round 0 (opening) | Opponent's opening, which also rebuts the learner's points | Opponent's rebuttal |
| After round 1 (rebuttal 1) | Opponent's rebuttal | Opponent's rebuttal |
| After round 2 (rebuttal 2) | Opponent's **closing** (2–3 sentences) | Opponent's closing |
| After round 3 (closing) | Opponent's one-sentence sign-off (no new argument, no verdict). Debate finished. | Same |

Soft speaking timers, shown as a countdown while the learner records: opening 90 s, rebuttal 60 s, closing 45 s, from catalog `debate.timeLimits`. At limit + 15 s the recording stops by itself. Typing is still allowed.

If the model flags a learner turn `off_task: true` (a question to the opponent, a refusal, another language), **the round does not advance**.

### 1.2 Group Discussion

Setup: mode **👥 Group discussion**, level, GD topic (or "Surprise me"). The selected tutor is the **moderator**. The three participants are the next three tutors in catalog order after the moderator, wrapping around. Their roles, in order:

| Role | Behaviour |
|---|---|
| `dominator` | Talks often and long, sometimes cuts in, confident. The learner has to get past them. |
| `quiet` | Short, thoughtful points; rarely starts. Building on what they say is a good move for the learner. |
| `contrarian` | Disagrees with whoever spoke last, including the learner. Tests rebuttal. |

The flow:

1. **Start.** The moderator gives the topic and the time ("You have 10 minutes. Whoever is ready may begin."). Nobody else speaks yet; this gives the learner a chance to open the discussion, which counts for initiative.
2. **Discussion.** After every learner turn, and whenever the learner stays silent, the server returns a **beat**: 1–3 short utterances from participants. The app plays them one after another in each speaker's voice.
   - The learner can **jump in at any time** by pressing the mic. Playback stops, and the app reports how much of the beat was heard.
   - If the learner stays silent for 6 s after a beat ends, or presses **Pass**, the app asks for the next beat.
   - After **two silent beats in a row**, a participant must end the next beat by inviting the learner by name with an easy, open question.
3. **Summary.** When 10 minutes have passed on the server clock (`gd.minutes`), or after 20 beats, the next beat is the moderator alone: "Time's up. ⟨Name⟩, could you summarise the discussion for us?"
4. **Close.** After the learner's summary, or a Pass, the moderator closes in one utterance. The GD is finished.

### 1.3 After both

The learner presses **Finish & report**, as today. The report has:

- the usual language sections;
- a debate or GD section;
- talk statistics **computed by the server, never by the model**.

---

## 2. Data model (backend)

`spring.jpa.hibernate.ddl-auto: update` adds nullable columns by itself, so no migration scripts are needed. Every new column **must be nullable** so old rows keep loading.

### 2.1 `PracticeSession` ([PracticeSession.java](backend/src/main/java/com/boloenglish/tutor/PracticeSession.java))

- `mode` gains the values `debate` and `gd`. Update the Javadoc comment on the field.
- New column `roomJson` (`text`, nullable). It holds all debate/GD state; schemas in §2.3.
- New helpers:
  - `isDebate()`: `"debate".equals(mode) && PRACTICE.equals(kind)`
  - `isGd()`: the same pattern for `"gd"`
  - `isRoom()`: `isDebate() || isGd()`
  - `isStructured()`: `isExam() || isRoom()`. Use it wherever the code currently means "not a free-form chat".
- `scenario` stores the **motion id** (debate) or the **GD topic id** (gd). It is 40 characters, so keep ids short.

### 2.2 `SessionMessage` ([SessionMessage.java](backend/src/main/java/com/boloenglish/tutor/SessionMessage.java))

- New nullable column `speaker` (`length = 40`): a tutor id for AI lines in debate/GD, `null` everywhere else (learner lines and all old rows).
- Add a second constructor `(sessionId, seq, role, content, speaker)`. Keep the old one.
- Add `TutorService.addMessage(s, role, content, speaker)` and make the existing overload delegate to it.
- Add `SessionMessageRepository.deleteBySessionIdAndSeqIn(Long, Collection<Integer>)`, marked `@Transactional`. The "heard" trimming in §3.4 uses it.

### 2.3 `roomJson` schemas

Debate:
```json
{
  "type": "debate",
  "motion": "wfh_better",
  "side": "for",
  "opponent": "arjun",
  "round": 0,
  "finished": false,
  "lastBeat": [7]
}
```
- `side` is the **learner's** side, resolved server-side when `Random` was picked.
- `round` is the index of the learner's **next** speech (0–3). It becomes 4 when the learner's closing is accepted, together with `finished: true`.
- `lastBeat` holds the message `seq`s of the AI lines in the most recent beat, for the heard trimming in §3.4.

GD:
```json
{
  "type": "gd",
  "topic": "ai_jobs",
  "moderator": "priya",
  "participants": [
    { "id": "meera", "role": "dominator" },
    { "id": "sofia", "role": "quiet" },
    { "id": "arjun", "role": "contrarian" }
  ],
  "phase": "discussion",
  "endsAt": "2026-12-08T10:10:00Z",
  "beats": 0,
  "silentBeats": 0,
  "invited": false,
  "entries": { "self": 0, "invited": 0 },
  "summaryGiven": false,
  "lastBeat": [3, 4]
}
```
- `phase` is `discussion`, then `summary`, then `done`. `done` means finished.
- `invited` is true when the most recent beat ended with an invitation to the learner, so the next learner turn counts as an invited entry.

Read and write this state through a small class `RoomState` in a new file `backend/src/main/java/com/boloenglish/tutor/RoomState.java`. It wraps an `ObjectNode` with typed getters and setters, so `TutorService` never touches raw JSON paths.

---

## 3. Backend logic

To keep `TutorService` (already about 510 lines) readable, put the new logic in a new `@Service` named **`RoomService`** (`backend/src/main/java/com/boloenglish/tutor/RoomService.java`).

- `TutorService.start`, `turn` and `finish` check `s.isRoom()` at the top and delegate to `RoomService`.
- Move the shared helpers that `RoomService` needs (`addMessage`, `view`, the `provider`/`model` lookups, the non-Latin retry in `chat`) to package-private visibility or a small shared class; do **not** duplicate them.

Pure logic goes in a separate class **`RoomRules`**, static methods with no Spring, so it can be unit-tested:

| Method | Purpose |
|---|---|
| `pickParticipants(catalog tutors, moderatorId)` | Returns the 3 participant ids and their roles, per §1.2. |
| `nextDebateStep(side, round)` | Returns `OPENING_AND_REBUT`, `REBUTTAL`, `CLOSING` or `SIGN_OFF`, per the table in §1.1. |
| `sanitizeBeat(JsonNode utterances, Set<String> allowedSpeakers, int max)` | Applies the beat rules in §3.3. |
| `gdShouldSummarise(state, now)` | True when `now >= endsAt` or `beats >= 20`. |
| `talkStats(messages, state)` | Computes the statistics in §6.3. |

### 3.1 Start (`POST /api/sessions`, unchanged route)

New optional request fields: `side` (`for` / `against` / `random`; debate only). `scenario` carries the motion or topic id; `surprise` picks a random one server-side.

- **Validation.** Unknown motion or topic → random valid one. For A1/A2, only motions and topics with `"basic": true` are allowed.
- **Debate.** Set up the state. One model call produces the opening line or opening speech (§1.1). Store it as an assistant message with `speaker = opponent`.
- **GD.** Set up the state and pick the participants. `endsAt` = now + `gd.minutes`. The moderator's opening line is produced by **one model call** using the GD prompt in "moderator open" form; its only output is the moderator's utterance. Store it with `speaker = moderator`.
- **Failure.** If the start fails, delete the session, as `start` does today.
- **Response.** As today, plus `utterances: [{ speaker, text }]`. Keep `reply` set to the text of the first utterance, for compatibility.

### 3.2 Learner turn (`POST /api/sessions/{id}/turn`)

New optional request fields `heard` (int) and `cut` (bool); see §3.4. Apply the heard trimming first.

**Debate:**
1. If `finished`, return 400 "The debate is over. Press Finish & report."
2. Store the learner message. Call the model with the debate prompt (§4.2).
3. If `off_task` is true, do not advance `round`. Otherwise `round++`, and if `round == 4` set `finished`.
4. Store the opponent's reply with `speaker = opponent`, and set `lastBeat` to its seq.

**GD:**
1. If phase is `done`, return 400.
2. Store the learner message. Count the entry: `invited ? entries.invited++ : entries.self++`, then set `invited = false` and `silentBeats = 0`.
3. If phase is `summary`: set `summaryGiven = true`, generate the moderator's close, set phase `done`.
4. Otherwise generate a beat (§4.3). Then, if `gdShouldSummarise`, **replace** the beat with the moderator's summary request and set phase `summary`. Make sure a learner turn still gets graded in that case: ask the model for the grading and the summary request in one call, using the prompt's "summary request" variant.

**Both:**
- Turn data is stored in `session_turn` exactly as today (grades, errors, pronunciation, fluency, delivery), plus:
  - debate: `debate_round`, `skills`, `argument` (from the model, §4.2);
  - GD: `room_move`, `invited_entry` (bool), `skills`.
- Run the `WeakTracker` update as in the non-exam branch today. **No drill**: never set `pendingDrill` in these modes.
- Run the non-Latin check on every utterance's text (§3.3).
- Response: as today, plus `utterances`. `reply` is set to the joined texts. `feedback` is still returned for history and reports, but the app must not display it live.

### 3.3 Beat rules (`RoomRules.sanitizeBeat`)

1. Keep only utterances whose `speaker` is allowed. Allowed means the participants; the moderator only in the moderator forms of the prompt. Text must be non-empty after trimming.
2. Cut each text at 400 characters, on a sentence boundary when possible.
3. Merge two consecutive utterances by the same speaker into one.
4. Keep at most 3 utterances.
5. If nothing is left, use one fallback line from the participant with the fewest words so far: `"What do you think, <learner first name>?"`, and set `invites_learner = true`.
6. Non-Latin text: retry the call once with the existing CRITICAL instruction. If it still fails, drop the offending utterances, then apply rule 5.

### 3.4 Jump-in trimming ("heard")

The app sends `heard` = how many utterances of the previous beat started playing, and `cut` = whether the last of those was stopped part-way.

- Delete the beat's messages from index `heard` on (`lastBeat[heard..]`). The learner never heard them, so they must not stay in the model's history or the transcript.
- If `cut`, append `" —"` to the content of message `lastBeat[heard-1]`. `SessionMessage` has no setter today: add `setContent`.
- Ignore missing or invalid values (treat as everything heard). Then clear `lastBeat`.

### 3.5 Silent beat: `POST /api/sessions/{id}/advance` (new)

Body `{ heard, cut }`. GD only: any other session returns 400 "Only a group discussion can move on without you." Apply the heard trimming. Then, by phase:

- **`discussion`:** `silentBeats++`. Generate a beat with no learner input. If `silentBeats >= 2`, the prompt **requires** an invitation (§4.3); set `invited = true` when the model returns `invites_learner: true`, or when the server forced the instruction. If `gdShouldSummarise`, switch to the moderator's summary request instead.
- **`summary`** (the learner passed on summarising): the moderator closes, phase `done`, `summaryGiven = false`.
- **`done`:** 400.

No `session_turn` row is written: nothing was graded. Response: `{ session, utterances }`.

Add the endpoint to [SessionController.java](backend/src/main/java/com/boloenglish/tutor/SessionController.java). It sits under `/api/sessions`, so [RateLimitFilter.java](backend/src/main/java/com/boloenglish/config/RateLimitFilter.java) already covers it.

**Request budget.** A GD beat uses about 1 model call, 3 voice requests and 1 transcription. At about 4 beats a minute that is about 20 requests a minute, inside the default 40. Do not raise the limit.

### 3.6 Steering and other existing paths

- **`steer`:** replace `requireNotExam` with a check that refuses **any** change, tutor included, when `s.isRoom()` ("That cannot be changed during a debate or discussion."). Keep exam behaviour as it is.
- **`chat()`:** the drill-turn condition and the focus prompt use `!s.isStructured()` instead of `!s.isExam()`.
- **`view()`:** add the `room` object (§5.1).
- **`detail()`:** add `speaker` to each message.

### 3.7 History sent to the model

In debate/GD, every stored message is sent with a speaker prefix, so the model knows who said what:

- AI lines: `"<Name> (<role>): <text>"`. In a debate, the role is `opponent`.
- Learner lines: `"<learner first name> (learner): <text>"`.

The roles (`assistant` / `user`) stay as they are. `LlmClient.claude()` already merges consecutive same-role messages, so a 3-utterance beat becomes one assistant turn, which is fine. Use `HISTORY_FOR_MODEL = 30` messages as today.

The learner's first name comes from `User.getName()`, falling back to `"there"` when it is blank. Sanitise it: letters, spaces and `.'-` only, 30 characters at most. It goes into prompts.

---

## 4. Prompts ([PromptBuilder.java](backend/src/main/java/com/boloenglish/tutor/PromptBuilder.java))

Add three methods: `debate(...)`, `gd(...)` and `roomSummary(...)`.

**Reuse:**
- `LEVEL_MATCHING`, the level `desc`/`focus`, `catalog.strict(...)` and `delivery(...)`;
- `feedbackShape(options)`, which gives the same `errors` / `word_choice` / `grades` / … fields so `WeakTracker` keeps working.

**Do not include:** `PERSONALITY` (it is written for a one-to-one chat), the ADAPTIVE FOCUS block, the drill block, the scenario role-play line.

### 4.1 Guardrails in room modes

Keep `GUARDRAILS` and add this block right after it in both prompts:

> DEBATE/DISCUSSION EXCEPTION: in this exercise you argue an ASSIGNED position (or play an assigned character) as a speaking exercise. It is not your personal view, and arguing it is allowed. The motions and topics are pre-approved; never steer them towards party politics, religion, caste or any individual politician, and never attack the learner personally. All other boundaries above still apply.

### 4.2 Debate prompt: `debate(s, state, opponentName, learnerName, options, lastDelivery, step)`

Content:
- the motion text; which side the opponent argues; the learner's side; the learner's name; the level;
- the current step (`OPEN_INVITE` / `OPENING_SPEECH` / `OPENING_AND_REBUT` / `REBUTTAL` / `CLOSING` / `SIGN_OFF`), with what that step must contain.

Opponent behaviour:
- Rebut the learner's **specific** latest points, quoting their words. Add at most one new point per speech.
- Speech length: opening/rebuttal 3–5 sentences, closing 2–3, sign-off 1. Language pitched at the level (`LEVEL_MATCHING`): a B1 opponent uses simple, clear arguments; C1 and above use nuance, concession and rebuttal ("Granted…, but…").
- Firm but respectful. Never concede the whole motion. No verdict, no feedback, no corrections in `reply`.

Output JSON:
```json
{
  "reply": "<the opponent's speech>",
  "skills": { "argument": 1-10, "rebuttal": 1-10, "structure": 1-10, "persuasion": 1-10 },
  "argument": {
    "claims": ["<the learner's main points this speech, max 3, 10 words each>"],
    "answered": ["<opponent points the learner responded to>"],
    "dropped": ["<opponent points from earlier the learner ignored>"]
  },
  ...feedbackShape (errors, word_choice, improved, construction_tip, new_words, grades, grade_note, off_task, etiquette, drill, pronunciation_guess)
}
```
- For `OPEN_INVITE` and `OPENING_SPEECH` (no learner speech yet), say in the prompt that `skills`, `argument` and the feedback fields must be `null` / `[]`.
- `etiquette` is always `null` in a debate. `drill` is always `null`.
- `skills.rebuttal` is `null` for the learner's opening when they were FOR (there was nothing to rebut).

### 4.3 GD prompt: `gd(s, state, cast, learnerName, options, lastDelivery, form)`

`form` is one of:

| Form | What the call produces |
|---|---|
| `MODERATOR_OPEN` | The moderator's opening line only |
| `BEAT_AFTER_LEARNER` | A participant beat, plus grading of the learner's turn |
| `BEAT_SILENT` | A participant beat, no grading |
| `BEAT_INVITE` | A silent beat that must end with an invitation to the learner |
| `SUMMARY_REQUEST` | The moderator asks the learner to summarise; graded if it follows a learner turn |
| `MODERATOR_CLOSE` | The moderator closes the discussion |

Content:
- the topic; the cast (each participant's name, id and role description from catalog `gd.roles`); the moderator; the learner's name and level;
- the time left; the beat number; `silentBeats`.

Beat behaviour:
- 1–3 utterances. Each utterance is 1–3 spoken sentences (30–60 words at B2; shorter at lower levels).
- Participants **react to each other and to the learner by name** ("I disagree with Sofia…", "Building on what Riya said…"). They stay in character by role. They never all agree.
- They model good GD phrases on purpose, so the learner hears them: "If I may add…", "To build on that…", "I see it differently…", "Let's not forget…".
- After a learner turn, at least one participant responds to the learner's point directly. The contrarian challenges it about half the time.
- In `BEAT_INVITE`, the last utterance must address the learner by name with an easy, open question.
- The moderator never speaks in a beat.

Output JSON:
```json
{
  "utterances": [{ "speaker": "<participant id>", "text": "<spoken words>" }],
  "invites_learner": true | false,
  "room_move": null | { "type": "new_point|builds_on|counters|summarises|agrees_only|off_topic", "built_on": "<speaker id or null>" },
  "skills": null | { "relevance": 1-10, "building": 1-10, "assertiveness": 1-10 },
  ...feedbackShape  // only in BEAT_AFTER_LEARNER / SUMMARY_REQUEST-after-learner; otherwise errors [] and grades null
}
```
- `etiquette`: grade it in GD **whenever the learner entered mid-beat (`cut` was true)** or interrupted. Use area `interrupting` or `turn-taking`. The server tells the prompt whether `cut` was true.
- `drill` is always `null`.

### 4.4 Content safety for motions and topics

All motions and topics live in `catalog.json` and are reviewed there. The server **never** puts learner-supplied text into the motion or topic slot. The learner's speech only goes into the conversation, where `GUARDRAILS` already applies.

### 4.5 Report prompt: `roomSummary(s, options, state)`

Same inputs as `summary()` (transcript with speaker names, per-turn data, weak-point counts), plus the server-computed talk statistics (§6.3) **as read-only facts** ("Use these numbers; do not recompute them").

Output: everything `summary()` returns (with `bands: null`), plus:

**Debate:**
```json
"debate": {
  "result": "learner|opponent|close",
  "verdict": "<2-3 sentences, as an adjudicator: who won the clash of arguments and why>",
  "clashes": [{ "issue": "...", "learner": "<their best line on it>", "opponent": "...", "edge": "learner|opponent|even" }],
  "best_moment": "<quote + why it worked>",
  "missed": ["<an opponent point left unanswered, and what the learner could have said>"]
},
"phrases": ["<up to 8 debate phrases to learn, each with when to use it>"]
```
`model_answers`: the learner's **weakest speech** rewritten as a strong one at their level.

**GD:**
```json
"gd": {
  "skills": { "initiative": 1-10, "building": 1-10, "listening": 1-10, "assertiveness": 1-10, "summary": 1-10 | null },
  "notes": "<3 sentences: how the learner came across in the group>",
  "missed": ["<a moment to enter: '<who> said <what>' → what the learner could have said>"]
},
"phrases": ["<up to 8 GD phrases: entering, building, disagreeing politely, summarising>"]
```
`skills.summary` is `null` when `summaryGiven` is false.

The server then **adds** `talk` (§6.3) to the saved report object. The model never writes `talk`.

---

## 5. API contract changes

### 5.1 Session view (`SessionView` in [types.ts](web/src/types.ts))

```ts
room?: {
  type: 'debate' | 'gd'
  title: string                 // motion text or GD topic text
  side?: 'for' | 'against'      // debate: the learner's side
  round?: number                // debate: 0..4
  phase: 'opening' | 'rebuttal' | 'closing' | 'discussion' | 'summary' | 'done'
  timeLimit?: number            // debate: seconds for the learner's next speech
  endsAt?: string               // gd: ISO time
  moderator?: string            // gd: tutor id
  participants: { id: string; role: 'opponent' | 'dominator' | 'quiet' | 'contrarian' }[]
  finished: boolean
}
```

### 5.2 Requests and responses

- **`StartRequest`:** add `side?: 'for' | 'against' | 'random'`.
- **`StartResponse`, `TurnResponse`:** add `utterances?: Utterance[]`, where `Utterance = { speaker: string; text: string }`.
- **`api.turn(id, text, extra, heard?: { heard: number; cut: boolean })`:** sends `heard` and `cut` in the body.
- **New `api.advance(id, heard)`:** `POST /api/sessions/{id}/advance`, `withKeys: true`, returns `{ session, utterances }`.
- **`SessionDetail.messages[]`:** add `speaker?: string`.
- **`Report`:** add `debate?`, `gd?`, `phrases?`, `talk?` (§4.5, §6.3).
- **`ModeId`:** `'free' | 'coach' | 'exam' | 'debate' | 'gd'`.

---

## 6. Catalog ([catalog.json](backend/src/main/resources/catalog.json))

### 6.1 Modes

```json
"debate": { "label": "⚔️ Debate", "hint": "Argue one side of a motion against an AI opponent: opening, two rebuttals, closing. Feedback and a verdict at the end.",
  "preset": { "strict": "standard", "allErrors": true, "better": true, "wordChoice": true, "construction": true, "pronFix": true, "newWords": false, "coachCard": false } },
"gd": { "label": "👥 Group discussion", "hint": "A 10-minute group discussion with three AI participants. Jump in, build on others, and summarise at the end. Scorecard at the end.",
  "preset": { ...same as debate } }
```

The mode picker in [Tutor.tsx](web/src/Tutor.tsx) iterates `catalog.modes`, so both modes appear there by themselves.

### 6.2 New sections

```json
"debate": {
  "timeLimits": { "opening": 90, "rebuttal": 60, "closing": 45 },
  "motions": [
    { "id": "wfh_better", "text": "Working from home is better than working in an office", "basic": true },
    { "id": "homework_ban", "text": "Homework should be banned in primary schools", "basic": true },
    { "id": "social_harm", "text": "Social media does more harm than good", "basic": true },
    { "id": "code_for_all", "text": "Every student should learn to code", "basic": true },
    { "id": "cricket_focus", "text": "Cricket gets too much attention compared with other sports", "basic": true },
    { "id": "online_friends", "text": "Online friends are as real as offline friends", "basic": true },
    { "id": "car_free", "text": "City centres should ban private cars", "basic": false },
    { "id": "exams_unfair", "text": "Exams are not a fair measure of ability", "basic": false },
    { "id": "ai_jobs", "text": "Artificial intelligence will create more jobs than it destroys", "basic": false },
    { "id": "four_day_week", "text": "A four-day work week should be the standard", "basic": false },
    { "id": "tourism_harm", "text": "Mass tourism does more harm than good to famous places", "basic": false },
    { "id": "celebrity_ads", "text": "Celebrities should not advertise unhealthy food", "basic": false }
  ]
},
"gd": {
  "minutes": 10,
  "maxBeats": 20,
  "silenceSeconds": 6,
  "roles": {
    "dominator": "confident and talkative; makes strong claims, sometimes cuts in, tends to repeat their main point",
    "quiet": "thoughtful and brief; makes careful, original points but rarely starts; appreciates being built on",
    "contrarian": "plays devil's advocate; disagrees with whoever spoke last, including the learner, with reasons"
  },
  "topics": [
    { "id": "ai_jobs", "text": "Is AI a threat to jobs in India?", "basic": false },
    { "id": "wfh", "text": "Work from home or work from office?", "basic": true },
    { "id": "attendance", "text": "Should college attendance be compulsory?", "basic": true },
    { "id": "startup_mnc", "text": "Startup or MNC: the better first job for a fresher?", "basic": false },
    { "id": "social_lonely", "text": "Is social media making us lonely?", "basic": true },
    { "id": "cashless", "text": "Cashless payments: boon or bane?", "basic": false },
    { "id": "ev_cities", "text": "Are electric vehicles the answer for Indian cities?", "basic": false },
    { "id": "sports_school", "text": "Should sports be compulsory in schools?", "basic": true }
  ]
}
```

Also:
- **Remove `"debate"` from every `scenarioTracks` list.** The new mode replaces it.
- **Keep the `scenarios.debate` key**, so old sessions still show a label in History.
- Add matching typed accessors to [Catalog.java](backend/src/main/java/com/boloenglish/catalog/Catalog.java): `motion(id)`, `motions(basicOnly)`, `gdTopic(id)`, `gdTopics(basicOnly)`, `gdRole(role)`, `debateTimeLimit(phase)`, `gdMinutes()`, `gdMaxBeats()`.
- Add the new sections to the `Catalog` type in [types.ts](web/src/types.ts).

### 6.3 Talk statistics (server-computed, `RoomRules.talkStats`)

```json
"talk": {
  "learnerWords": 412,
  "share": 0.27,
  "entries": { "self": 4, "invited": 2 },
  "speakers": [{ "id": "meera", "words": 520 }, { "id": "sofia", "words": 190 }, { "id": "arjun", "words": 400 }],
  "summaryGiven": true
}
```
- **Words:** whitespace-split tokens of stored messages. The moderator is excluded from the share. `share` = learner words / (learner + participant words).
- **Debate:** only `learnerWords` and `share` (against the opponent). `entries` is omitted.

---

## 7. Web app

### 7.1 Audio: a beat queue in [speech.ts](web/src/speech.ts)

Add:
```ts
export async function playBeat(
  utterances: Utterance[],
  ctxFor: (speakerId: string) => SpeakContext,
  onIndex: (i: number) => void,
): Promise<void>
export function beatProgress(): { heard: number; cut: boolean }
```

- **Prefetch.** Start fetching **all** cloud audio blobs at once (`Promise` per utterance) before playing the first, so there are no gaps between speakers.
- **Playback.** Play them in order and call `onIndex(i)` as each starts. This needs a small refactor: split `speak()` into "get audio" + "play", reusing its existing fallback to the browser voice, autoplay notice and gender-matched voice choice per speaker.
- **Stopping.** `stopSpeaking()` must stop the queue too. Reuse the `speakId` mechanism.
- **Progress.** Module-level `heard` / `cut` counters. `heard` = index of the utterance playing + 1. `cut` = true when stopped before that utterance ended. The counters reset when a new beat starts.

### 7.2 Setup panel ([Tutor.tsx](web/src/Tutor.tsx))

**When `mode === 'debate'`:**
- the scenario `<select>` lists motions, filtered to `basic` for A1/A2, plus a first option "🎲 Surprise me";
- a new **Side** select appears: For / Against / Random;
- the topic select is hidden.

**When `mode === 'gd'`:** the scenario select lists GD topics, plus "Surprise me", and the topic select is hidden.

**Both:**
- `scenarioLabel` and `levelName` handle these modes.
- The begin message (`sys(...)`) explains the format in one line, like the exam's.
- Send `side` in `startSession`.
- Update the history label in [Dialogs.tsx:357](web/src/Dialogs.tsx#L357) to show `⚔️ Debate · <motion>` / `👥 GD · <topic>`.

### 7.3 During the session

Put new UI in a new file **`web/src/Room.tsx`**, to keep `Tutor.tsx` from growing further.

- **`<RoomStrip>`** (shown above the chat when `session.room` exists):
  - avatars of the opponent or the moderator + participants, with role labels;
  - the speaking avatar highlighted (driven by `onIndex`);
  - debate: "Round 2 of 4 · Rebuttal · You argue FOR"; GD: the time left from `endsAt`.
- **`<SpeakTimer>`**: the debate countdown while recording. It turns amber in the last 10 s and auto-stops the recorder at limit + 15 s.
- **Chat bubbles:** AI utterances are pushed as `{ kind: 'tutor', text, tutorId: speaker }`. `ChatBubble` already renders the right avatar from `tutorId`. Add the speaker's **name** above the text when the session is a room.
- **No live feedback:** in room sessions, skip the grade chips, coach card and drill. Treat rooms like `isExam` in `sendUser`. The side panel's "last turn" view is held back too, as `SidePanel` already does for exams (see its comment at line 24): extend that flag to rooms.

### 7.4 Turn flow in `Tutor.tsx`

- **`tutorSays` for rooms:** push one bubble per utterance, then `playBeat(...)` if `autoSpeak`. Without autoSpeak, all bubbles appear at once with `heard = utterances.length`.
- **`startRec`:** before `stopSpeaking()`, capture `beatProgress()` into a ref (`pendingHeard`). `sendUser` passes it to `api.turn` and then clears it.
- **GD auto-advance:**
  - After a beat finishes playing, and the session is an active, unfinished GD, start a `silenceSeconds` countdown shown as "Jump in, or the discussion continues in 5…".
  - When it ends, call `advance` through `withLock`.
  - **Cancel** the countdown when the learner starts recording, types in the input, presses Finish, or the session changes (epoch).
- **Pass button:** visible in GD only. It calls `advance` right away, with `beatProgress()` if a beat is still playing.
- **`busy` while advancing:** `startRec` returns early when busy, so the learner cannot jump in during the 1–3 s model call. Show the status "Others are speaking…". This is acceptable for v1.
- **Finished:** when `room.finished` turns true, show `sys('✅ Debate over. Press Finish & report for the verdict.')`, or the GD equivalent. Hide Pass, stop auto-advance.
- **`steer`:** do nothing when `session.room` exists. Disable the level/topic/scenario/tutor controls during a room session, as for the exam.

### 7.5 Report ([Dialogs.tsx](web/src/Dialogs.tsx) `ReportBody`)

Add sections, rendered only when their fields exist:

- **Debate:** a result banner (🏆 You won / Opponent edged it / Too close to call), the verdict, a clash table (issue · you · opponent · edge), the best moment, missed rebuttals.
- **GD:** a skill bars row (initiative, building, listening, assertiveness, summary), notes, missed entries.
- **Talk:** your share of talk as a horizontal bar with each speaker's segment in their avatar colour (`tutor.bg`); entries "4 by yourself · 2 when invited"; "Summary: given / skipped".
- **Phrases:** a list with a 🔊 speak button each (reuse `Say`).

Existing sections (overall, aspects, patterns, model answers, vocabulary, next focus) stay as they are.

---

## 8. Tests

### 8.1 Backend unit tests (new `RoomRulesTest.java`, plus additions to [TutorLogicTest.java](backend/src/test/java/com/boloenglish/TutorLogicTest.java))

- `pickParticipants`: 3 distinct ids, none is the moderator, wraps around the end of the list, fixed role order.
- `nextDebateStep`: the full table in §1.1 for both sides.
- `sanitizeBeat`:
  - drops unknown speakers and empty text;
  - merges repeated same-speaker lines;
  - caps at 3;
  - cuts at 400 characters;
  - gives the fallback with `invites_learner` when empty.
- `gdShouldSummarise` on both the time and the beat limit.
- `talkStats`: share excludes the moderator; entries are counted.
- Prompts (in the style of the existing `promptsFollowTheSessionSettings`):
  - the debate prompt contains the motion, both sides and the current step;
  - the GD prompt lists every participant and role;
  - `BEAT_INVITE` contains the learner's name and the invitation rule;
  - neither prompt contains the ADAPTIVE FOCUS or DRILL TURN text;
  - both contain the guardrail exception.

### 8.2 Backend flow tests (new `RoomFlowTest.java`)

Use `@MockitoBean LlmClient` (Spring Boot 3.5) to script model replies, in the same setup style as [ApiFlowTest.java](backend/src/test/java/com/boloenglish/ApiFlowTest.java).

- **Debate, learner FOR.** Start, then 4 turns: `round` goes 0→4 and `finished` is true. A 5th turn → 400. `finish` returns a report with `talk`.
- **Off-task turn.** An `off_task: true` reply does not advance the round.
- **GD.** Start (moderator line only). Two `advance` calls → the second forced prompt is `BEAT_INVITE`; verify with `ArgumentCaptor` on the system message. The next turn counts as an invited entry.
- **Heard trimming.** A turn with `heard: 1, cut: true` after a 3-utterance beat leaves exactly 1 AI message from that beat, ending in `" —"`.
- **Time limit.** Set `endsAt` in the past through the repository; the next beat is `SUMMARY_REQUEST` and the phase becomes `summary`. A summary turn → `done`.
- **Guards.**
  - `advance` on a debate or a free session → 400;
  - `advance` on another user's session → 404;
  - `steer` on a room → 400;
  - starting a debate without a key → refused, and no session left behind (mirrors `aPracticeSessionWithoutAKeyIsRefusedAndLeavesNothingBehind`).
- **Regression.** Free/coach/exam/placement tests still pass unchanged.

### 8.3 Web

The project has no test runner. Do not add one in this feature. `npm run build` (`tsc -b && vite build`) must pass with no type errors, and `oxlint` must be clean (`.oxlintrc.json`).

### 8.4 Manual checklist (run the app with the `run` skill, using a Groq key)

- [ ] Debate FOR and AGAINST, at B1 and C1: opponent speech lengths and level feel right; the timer auto-stops; the report shows a verdict and clashes.
- [ ] GD: stay silent → participants continue, then invite me by name by the 2nd silent beat.
- [ ] GD: jump in during the 2nd utterance → playback stops; History → open the session → the 3rd utterance is not in the transcript, and the 2nd ends with "—".
- [ ] GD: wait out 10 minutes (temporarily set `gd.minutes` to 1) → summary request → summary turn → moderator closes → report shows a summary score.
- [ ] Browser voice (no cloud TTS): each speaker gets a different, gender-matched voice.
- [ ] Mobile layout (narrow screen): the room strip wraps, and the timer and Pass button stay visible.
- [ ] Old sessions in History (free, exam, placement) still open and render.

---

## 9. Milestones

Each milestone is one commit (or a small series). Each must leave `mvn test` and `npm run build` green.

### M1: Debate, end to end

Scope: §2 (all of it), §3.1–3.2 and §3.4 for debate, §3.6, §3.7, §4.1, §4.2, §4.4, the debate half of §4.5, §5, the catalog `debate` section and modes, the debate parts of §7 (single-utterance `playBeat`, `RoomStrip`, `SpeakTimer`, report sections), and the debate tests.

Done when: a learner can run a full 4-round debate on both sides and get a report with a verdict, clashes, phrases and talk share; the free, coach, exam and placement modes behave exactly as before.

### M2: GD backend

Scope: §3.1–3.5 for GD, §4.3, the GD half of §4.5, §6.2 `gd`, `RoomRules`, `RoomFlowTest`.

Done when: all of §8.1–8.2 passes. The web app can show `gd` in the mode list behind a "coming soon" disabled option until M3.

### M3: GD web

Scope: §7.1 multi-utterance queue with prefetch, §7.3–7.5 for GD (auto-advance, Pass, jump-in, talk bar).

Done when: the §8.4 GD items pass on desktop Chrome and on an Android build (`npx cap run android`).

### M4: Polish (optional, separate approval)

- Custom motions typed by the learner. They must first pass a cheap model check ("Is this a neutral, non-partisan, non-religious debating motion? yes/no + cleaned text").
- A "debate prep" 60-second timer before the opening, with a notes box.
- A speculative prefetch of the next GD beat while the current one plays (discarded if the learner speaks).
- Debate/GD skill trends on the side panel across sessions.

---

## 10. Risks and how the plan handles them

| Risk | Mitigation |
|---|---|
| The model breaks the JSON shape or invents speakers | `sanitizeBeat` + fallback line; the existing `json.parseModelObject` tolerance |
| Small Groq models lose track of 4 characters | Speaker-prefixed history (§3.7); role descriptions repeated in every prompt; max 3 utterances per beat |
| The opponent argues a sensitive position | Curated motions only; the guardrail exception keeps all other boundaries |
| Latency between speakers | One model call per beat; parallel audio prefetch |
| The learner cannot interrupt during a model call | Accepted for v1; status text explains it; speculative prefetch in M4 |
| Voice cost per beat (up to 3 TTS calls) | Within the current rate limit; the learner's own keys pay, as everywhere else in the app |
| `Tutor.tsx` / `TutorService` growing too large | New `RoomService`, `RoomRules`, `RoomState`, `Room.tsx`; existing classes only delegate |
| Old sessions break | All new columns nullable; the `scenarios.debate` key kept; `speaker` null for old messages |

---

## 11. Files touched (summary)

**Backend, new:** `tutor/RoomService.java`, `tutor/RoomRules.java`, `tutor/RoomState.java`, `test/.../RoomRulesTest.java`, `test/.../RoomFlowTest.java`

**Backend, changed:** `tutor/PracticeSession.java`, `tutor/SessionMessage.java`, `tutor/SessionRepositories.java`, `tutor/TutorService.java`, `tutor/SessionController.java`, `tutor/PromptBuilder.java`, `catalog/Catalog.java`, `resources/catalog.json`, `test/.../TutorLogicTest.java`

**Web, new:** `src/Room.tsx`

**Web, changed:** `src/types.ts`, `src/api.ts`, `src/speech.ts`, `src/Tutor.tsx`, `src/Dialogs.tsx`, `src/SidePanel.tsx`, `src/styles.css`

**Docs:** add a short "Debate & Group Discussion" paragraph to `README.md` under "How it works".
