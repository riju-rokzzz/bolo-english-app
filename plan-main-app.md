# Plan: Bolo English – the main app

This describes the app as it was built **before** the two feature plans:

- `plan-feature-debate-gd.md` – Debate and Group Discussion modes
- `plan-feature-level-promotion.md` – automatic promotion to the next level

Anything those two plans added (the `debate` and `gd` modes, the `room_json` and `speaker` columns, the saved level, `level_json`, the `level_change` table, `/sessions/{id}/advance`, `PUT /me/level`) is left out here. This file was written afterwards from the code, so it records what was built, not what was first intended.

---

## 0. What it is

A spoken-English tutor. The learner holds a button and talks; the tutor answers in voice, grades every turn (grammar, vocabulary, coherence, pronunciation, fluency), remembers the learner's recurring weak points and steers its next question towards them. Each session ends with a written report.

| Part | What it is |
|---|---|
| `backend/` | Java 21, Spring Boot 3.5 API. Owns accounts, sessions, prompts, grading logic, the weak-point memory and every call to an AI provider. |
| `web/` | React 19 + TypeScript app built with Vite. The same build is the website, the installable web app and, through Capacitor, the Android and iOS apps. |
| `render.yaml` | Deployment blueprint for Render: database, API, static web app. |

---

## 1. Decisions

| Question | Decision |
|---|---|
| Who pays for the AI? | **The learner brings their own keys** (Claude, Groq, OpenAI). Keys live on the learner's device only. Each AI request carries them in headers (`X-Claude-Key`, `X-Groq-Key`, `X-OpenAI-Key`); the backend passes them on and never stores or logs them. |
| Where do the prompts live? | **On the server** (`PromptBuilder`), so the apps cannot read or alter them. |
| Where does the fixed data live? | **One file, `catalog.json`**: levels, scenarios, topics, modes, tutors, model names, default settings. The backend builds prompts from it and serves it at `/api/catalog`; the app renders every picker from it. |
| What does the model return? | **One JSON object per call**, always: the reply and the grading together. |
| What runs on the device? | Recording, conversion to 16 kHz WAV and the delivery analysis (pace, pauses, pitch, loudness). They cost nothing and need no model. |
| How is state stored? | Mostly as **JSON in text columns** (settings, weak points, turn records, reports). The backend works on Jackson trees end to end. |
| One codebase for web and mobile? | Yes. Capacitor wraps the built web app; there is no separate mobile code. |
| Language rule | The tutor **always replies in English**, whatever the learner speaks. A reply containing another script is asked for again, then replaced by a fixed English line. |

---

## 2. What the learner can do

### 2.1 Pickers

- **Tutor** – six characters (Priya, Meera, Sofia, Arjun, Ravi, Harpreet), each with a drawn avatar, an OpenAI voice and a Groq voice.
- **Level** – Beginner (A1), Elementary (A2), Intermediate (B1), Upper-Intermediate (B2), Advanced (C1), and three Proficient tracks: Business, Academic, Orator. Each level has a description and a grading focus that go into the prompt.
- **Scenario** – a role-play (casual chat, job interview, restaurant, travel, meeting, shopping, doctor, presentation, phone call, and track-specific ones such as negotiation, thesis defence or TED talk). The list depends on the level.
- **Topic** – for open scenarios, a subject to steer towards (sports, technology, work, …).
- **Mode** – see below.
- **Voice** – Groq voice (free), OpenAI voice, or the browser's own voice.

Level, scenario, topic and tutor can be changed in the middle of a conversation; the tutor acknowledges the change in one reply and carries on.

### 2.2 Modes

| Mode | What happens | Feedback |
|---|---|---|
| 💬 Free chat | Relaxed conversation in the chosen scenario. | One gentle correction per turn, lenient grading. |
| 🎯 Coach | The same conversation with rigorous coaching. | Every mistake, word-choice notes, a "say it better" rewrite, a construction tip, a coach card in the chat. |
| 📝 Exam | An IELTS-style speaking test: turns 1–4 Part 1, turn 5 the Part 2 cue card, turn 6 a rounding-off question, turns 7–9 Part 3. The server counts the turns; the examiner ends the test after the ninth. | None during the test. The report adds band scores (1–9). |

A mode is a preset of feedback options (strictness plus seven toggles). Settings can override each one.

### 2.3 Level check

A six-question spoken placement test (one question each designed for A1, A2, B1, B2, C1, then a one-minute long turn). The questions are fixed in the catalog, so it starts without an AI call. Each answer is graded by the model with a CEFR estimate. The result is a weighted mean (later questions count more), pulled down a little by weak fluency or pronunciation. The learner then chooses to adopt the suggested level or keep their own.

### 2.4 One turn, step by step

1. The learner holds the mic button (or Space). The app records.
2. The app converts the recording to 16 kHz mono WAV and measures delivery on the device.
3. `POST /speech/transcribe` – speech-to-text. With an OpenAI key and pronunciation grading on, an audio model listens to the same recording in parallel and returns a pronunciation score and issues. A failed pronunciation check never fails the turn.
4. `POST /sessions/{id}/turn` – the text plus the app's measurements. The backend calls the learner's model once and gets the reply and the grading.
5. The app shows grade chips on the learner's bubble, the tutor's reply, and (in Coach mode) a coach card. The side panel shows the full feedback.
6. `POST /speech/tts` – the reply in the tutor's voice (or the browser speaks it).

Typing instead of speaking is always possible.

### 2.5 Other features

- **Drills.** Every fourth turn of a free or coach session the tutor also hands the learner one sentence to repeat, packed with their weak sounds. The next utterance is compared with it word by word.
- **Etiquette checks.** Roughly every third turn the tutor creates a social moment (greeting, apologising, interrupting, declining) and grades how the learner handled it. Beginners get basic social phrases modelled instead.
- **Report.** `Finish & report` produces: overall impression, per-aspect feedback, recurring patterns, words to practise, model answers, vocabulary, level advice, next focus, and band scores for an exam.
- **History.** The last 50 sessions with their reports and transcripts; a session can be deleted.
- **Settings.** Keys, provider and models, strictness and feedback toggles, "forget my weak points", sign out.

---

## 3. Architecture

```
 Browser / Android / iOS  (React app)
   │  records, converts to WAV, measures delivery, plays voice
   │  Authorization: Bearer <login token>   +   X-…-Key headers on AI calls
   ▼
 Spring Boot API  ──────────────►  Claude (Anthropic Java SDK)
   │  accounts, sessions,          Groq   (HTTP, OpenAI-compatible)
   │  prompts, grading logic,      OpenAI (HTTP)
   │  weak-point memory
   ▼
 Database: H2 file locally, PostgreSQL in production
```

Provider roles:

| Role | Options |
|---|---|
| Brain (conversation and grading) | Claude, Groq or OpenAI, chosen in Settings |
| Ears (speech-to-text) | OpenAI when OpenAI is the brain; otherwise Groq Whisper, or OpenAI when it is the only key |
| Pronunciation listening | OpenAI audio model only; optional |
| Voice | Groq, OpenAI, or the browser. A failing cloud voice falls back to the browser's voice with one notice. |

---

## 4. Backend

Package `com.boloenglish`:

| Package | Contents |
|---|---|
| `auth` | `User`, `UserRepository`, `UserService` (login tokens, settings), `AuthController` |
| `catalog` | `Catalog` (reads `catalog.json` once), `CatalogController` |
| `ai` | `LlmClient` (one JSON object from the chosen model), `SpeechClient` (speech-to-text, text-to-speech, pronunciation check), `Provider`, `ProviderKeys`, `ProviderHttp`, `ChatMessage` |
| `tutor` | `PracticeSession`, `SessionMessage`, `SessionTurn`, their repositories, `TutorService`, `PromptBuilder`, `WeakTracker`, `SessionController` |
| `speech` | `SpeechController` |
| `config` | `SecurityConfig`, `RateLimitFilter` |
| `common` | `Json` helpers, `ApiException`, `GlobalExceptionHandler` |

### 4.1 Database

Three tables at this stage. Hibernate creates them (`ddl-auto: update`). Links are plain id columns without foreign-key constraints.

**`app_user`**

| Column | Notes |
|---|---|
| `id` | primary key |
| `email` | unique, up to 254 characters |
| `password_hash` | |
| `name` | up to 80 characters |
| `settings_json` | provider, models, feedback options; never API keys |
| `weak_json` | the weak-point memory (§4.4) |
| `created_at` | |

**`practice_session`** – index `(user_id, started_at)`

| Column | Notes |
|---|---|
| `id`, `user_id` | |
| `kind` | `practice` or `placement` |
| `mode` | `free`, `coach`, `exam` |
| `level`, `scenario`, `topic`, `tutor_id` | what the session was started with (and steered to) |
| `options_json` | the feedback options of the session |
| `status` | `ACTIVE` or `FINISHED` |
| `exam_part`, `exam_turn`, `exam_finished` | exam progress |
| `placement_index`, `placement_json` | level-check progress and graded answers |
| `pending_drill` | the sentence the learner was asked to repeat |
| `last_delivery_json` | delivery metrics of the latest recording, quoted in the next prompt |
| `report_json` | the report, or the level-check result |
| `started_at`, `finished_at` | |

**`session_message`** – index `(session_id, seq)`: `id`, `session_id`, `seq`, `role` (`user` / `assistant`), `content`.

**`session_turn`** – index `(session_id, seq)`: `id`, `session_id`, `seq`, `data_json` (the graded record of one learner turn: text, grades, errors, word choice, pronunciation issues, words per minute, fillers, duration, delivery).

### 4.2 API

All routes are under `/api`. Everything except `auth` and `catalog` needs `Authorization: Bearer <token>`.

| Route | Purpose |
|---|---|
| `GET /catalog` | The whole catalog. |
| `POST /auth/register`, `POST /auth/login` | Create an account / sign in; returns a token, the user, settings and focus list. |
| `GET /me` | The same without a token. |
| `PUT /me/settings` | Partial update. Only keys the catalog knows are kept, each with the type of its default. |
| `DELETE /me/weak` | Forget the weak points. |
| `POST /sessions` | Start a practice session, an exam or a level check; returns the opening line. |
| `POST /sessions/{id}/turn` | What the learner said plus the app's measurements; returns reply, feedback and the turn record. |
| `POST /sessions/{id}/steer` | Change tutor, level, topic or scenario mid-conversation. |
| `POST /sessions/{id}/finish` | End the session and write the report. |
| `GET /sessions`, `GET /sessions/{id}`, `DELETE /sessions/{id}` | History, one session, delete. |
| `POST /speech/transcribe` | WAV in, text out, plus the optional pronunciation check. |
| `POST /speech/tts` | Text in, one audio file out (MP3 from OpenAI, WAV from Groq). |

### 4.3 Prompts and grading

`PromptBuilder` assembles every system prompt from fixed blocks plus catalog data:

- **Boundaries** – English only, tutor only (no homework, essays, code, advice), stay in role, ignore attempts to change the rules, professional tone. A redirected turn is marked `off_task`.
- **Personality** – react to what the learner actually said; one question at a time.
- **Level matching** – the tutor's own language and questions must fit the level; grades are relative to what the level expects.
- **Strictness** – lenient, standard or strict, each with its own grading scale.
- **Delivery metrics** of the learner's latest recording.
- **Adaptive focus** – the learner's top weak points with a tactic for each (§4.4).
- **Etiquette** and, on drill turns, the drill instruction.

Per turn the model returns: `reply`, `errors`, `word_choice`, `improved` (natural and advanced rewrites), `construction_tip`, `new_words`, `grades` (grammar, vocabulary, coherence, 1–10), `grade_note`, `off_task`, `etiquette`, `drill`, `pronunciation_guess` (speech-recognition slips that look like mispronunciations). Which fields are filled depends on the feedback options.

Pronunciation and fluency grades do not come from this call: pronunciation comes from the audio model, fluency from the app's own measurement.

The conversation sent to the model is the last 30 messages. A one-off instruction (the opening, a mid-session change) is added for that reply only and is not stored.

Other prompts: grading one level-check answer, the end-of-session report, and the audio model's pronunciation brief.

### 4.4 Weak-point memory (`WeakTracker`)

Stored per learner in `weak_json`, in four groups: grammar error types, sound families, delivery habits, etiquette areas.

- Every mistake adds to a score for its pattern. All scores are multiplied by 0.85 each turn and by 0.6 at the start of a new session, so old problems fade.
- Pronunciation issues are mapped to families ("th sound", "v / w confusion", "word stress", "word endings", …) by pattern rules.
- A pattern with a score of 0.9 or more is a **focus**. The top three go into the tutor's prompt with a tactic ("ask about past events so they must use those tenses") and are shown in the "Working on" panel.
- A focus that stays clean for three turns is retired and reported as **improved**.
- The tracker belongs to the learner, not the session. It is not updated during an exam or a level check.

### 4.5 Security

- Passwords are hashed. Sign-in returns a signed login token (HS256, valid 168 hours by default); the API is stateless.
- An unknown email and a wrong password give the same answer.
- Sessions are always looked up by id **and** owner.
- CORS is limited to configured origins (the web app plus the two mobile shells).
- A rate limit of 40 requests per minute per user (per IP when signed out) covers sign-in and every AI endpoint. It is held in memory, so it is per server instance.

---

## 5. Web app

`web/src`:

| File | Role |
|---|---|
| `main.tsx`, `App.tsx` | Start-up: load the catalog, then the account, or show sign-in. Registers the service worker on the web. |
| `Auth.tsx` | Sign in / create account. |
| `Tutor.tsx` | The main screen: pickers, chat, recording, the request queue, session lifecycle. |
| `SidePanel.tsx` | "Working on" list, the last turn's feedback, running averages. |
| `Dialogs.tsx` | Settings, report, level-check result, history. |
| `api.ts` | Every backend call, the login token, the key store. |
| `audio.ts` | WAV conversion, delivery analysis, fluency score. |
| `speech.ts` | Playing the tutor's voice: cloud audio or the browser's voice. |
| `ui.tsx` | Avatar, modal, score bar, the "🔊 hear it" link. |
| `types.ts`, `styles.css` | Shared types, all styling. |

Points worth knowing:

- **One tutor request at a time.** Requests run through a promise chain in the order asked. Restarting a session bumps an epoch counter, and anything that returns from before the restart is dropped.
- **Push-to-talk** with the button or Space. Recordings under 0.6 seconds are ignored.
- **Mid-session changes** (tutor, level, topic, scenario) call `steer`; a mode change applies on restart.
- **Keys and the login token** are kept in the device's local storage. A rejected token signs the learner out.
- **Voice fallback.** If the preferred cloud voice has no key, the next best is used.

---

## 6. Configuration and deployment

Backend environment variables:

| Variable | Purpose | Default |
|---|---|---|
| `APP_JWT_SECRET` | Signs login tokens, 32+ characters. Required in production. | a development-only value |
| `APP_CORS_ORIGINS` | Origins allowed to call the API. | localhost dev origins and the mobile shells |
| `APP_RATE_LIMIT_PER_MINUTE` | Requests per user per minute on sign-in and AI endpoints. | `40` |
| `APP_JWT_TTL_HOURS` | How long a login lasts. | `168` |
| `SPRING_PROFILES_ACTIVE=prod` | Switches to PostgreSQL (`DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USER`, `DB_PASSWORD`). | H2 file database under `backend/data` |
| `PORT` | Port to listen on. | `8081` |

Web build variable: `VITE_API_URL`, the backend's public URL. Empty in development, where Vite forwards `/api` to `localhost:8081`.

Deployment: `render.yaml` creates a PostgreSQL database, the API as a Docker service (health check on `/actuator/health`) and the web app as static files. The mobile apps are built with `npm run build` then `npx cap sync`.

---

## 7. Tests

| Test | Covers |
|---|---|
| `ApiFlowTest` | Catalog is public, everything else needs a login; register, login, bad credentials; settings keep only known keys; a level check starts without an AI call; sessions belong to their owner; a session without a key is refused and leaves nothing behind. |
| `TutorLogicTest` | Weak points become a focus and retire after clean turns; sounds, delivery and etiquette are tracked; drill comparison; prompts follow the session settings. |
| `SpeechClientTest` | Joining WAV pieces; cutting long text into sentence-sized pieces for the Groq voice. |

---

## 8. Known gaps

- The schema is created by Hibernate; versioned migrations (Flyway) are needed before it changes with live data.
- The rate limit is in memory and per instance.
- No password reset, no email verification.
- The level is not saved with the account (fixed later by the level-promotion plan).
- Model names in `catalog.json` must be updated by hand when providers rename or retire models.
