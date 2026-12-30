# Bolo English

A spoken-English tutor. The learner talks, the tutor replies in voice, grades every turn (grammar, vocabulary,
coherence, pronunciation, fluency), remembers recurring weak points and steers the next question towards them.

| Folder | What it is |
|---|---|
| `backend/` | Java 21 + Spring Boot API. Owns accounts, sessions, the tutor's prompts and grading logic, the weak-point memory, and every call to an AI provider. |
| `web/` | React + TypeScript app (Vite). The same build is the website, the installable web app, and the Android / iOS apps (via Capacitor). |
| `python-service/` | The Python side. Today one package, `pronunciation`, that scores pronunciation sound by sound with a speech model. Optional: the backend calls it when `PRONUNCIATION_URL` is set. Its own `README.md` covers how it works, how to run it and how to deploy it. |
| `render.yaml` | Deployment blueprint for Render: database, API and web app. The Python service has its own, `python-service/render.yaml`. |

## How it works

- **Accounts.** Learners sign up with email and password. Sessions, reports, settings and weak points are saved to
  their account, so they follow the learner across devices.
- **Bring your own keys.** Each learner pastes their own Claude, Groq and/or OpenAI key in Settings. Keys are kept on
  the learner's device only. Every AI request carries them to the backend in a header; the backend passes them to the
  provider and never stores or logs them.
- **Providers.** Claude is called through the official Anthropic Java SDK; Groq and OpenAI through their HTTP APIs.
  Speech-to-text uses Groq Whisper (free) or OpenAI; the tutor's voice comes from Groq, OpenAI or the device.
- **On the device.** Recording, conversion to WAV and the delivery analysis (pace, pauses, pitch, loudness) run in
  the app, so they cost nothing.
- **Say it.** With an optional Sarvam AI key in Settings, the learner can say a looked-up word or its example
  sentence. Sarvam's Indian-English speech recognition writes down what it heard and the app compares that with the
  target, so the learner sees "understood" or which words were not heard. It checks whether the learner was
  understood; it does not score individual sounds.
- **Say it, sound by sound.** When the server runs the pronunciation service, "Say it" uses that instead and needs
  no key from the learner: the recording gets a score out of 100, each word is marked, and every sound that went
  wrong is named in plain letters with what it sounded like and a tip ("th (as in think)" sounded like "t"). A
  matter of accent, such as a rolled "r", is not counted as a mistake. The names and tips are in
  `pronunciation-sounds.json`.
- **Word lookup.** A card at the top of the side panel explains any word the learner types, or taps in a tutor
  message: how to say it (plain-letter respelling and IPA, playable at normal and slow speed), a meaning at their
  level, an example and a pronunciation tip, plus the word in the learner's own language (Bengali, Hindi and
  others) when they chose one in Settings. It uses the learner's own key and chat model. It is switched off
  during an exam and a level check, and stays on in a debate or group discussion.
- **Debate & Group Discussion.** Two modes with several AI voices, played by the tutors. In a debate the learner
  argues one side of a motion against an opponent in four speeches (opening, two rebuttals, closing). In a group
  discussion a moderator and three participants talk for ten minutes: the learner jumps in whenever they like,
  the discussion carries on if they stay silent, and it ends with their summary. Nothing is corrected during
  either; the report adds a verdict or a skills scorecard and the learner's share of the talk. Motions, topics and
  participant roles are in `catalog.json`.
- **Greetings.** A mode of short role-play scenes: greeting a teacher, welcoming a visitor at the office, replying
  to festival wishes, saying goodbye. A session is three scenes (five in the full practice), each a few lines
  long, and the tutor plays the other person. Every scene opens with a card (where, when, who, the tone to use,
  phrases to try) and closes with the line that would have fitted best. Each line is graded as usual, with
  manners judged as well (the right greeting for the time of day and the person). These sessions do not count
  towards the next level. The 26 situations are in `catalog.json` under `greet`; see `plan-feature-greetings.md`.
- **Level promotion.** The learner's level is saved with the account. Every finished session is measured against
  the thresholds in `catalog.json` → `promotion`; three strong sessions in a row at the current level move the
  learner up one level (at Advanced they are told to pick a Proficient track instead). The report shows the move,
  with a button to stay, or how far along the streak is and what held the session back. Each session keeps its
  assessment and every change of level is recorded with its reason in the `level_change` table.

## Run it locally

You need Java 21+, Maven and Node 20+.

```bash
# 1. backend, on http://localhost:8080 (uses a local file database under backend/data)
cd backend
mvn spring-boot:run

# 2. web app, on http://localhost:5173 (it forwards /api to the backend)
cd web
npm install
npm run dev
```

Open http://localhost:5173, create an account, paste a key in Settings (a free Groq key from console.groq.com is
enough with the "Groq – everything free" provider) and press **Start session**.

Tests: `cd backend && mvn test`. Production build of the web app: `cd web && npm run build`.

## Configuration

Backend environment variables:

| Variable | Purpose | Default |
|---|---|---|
| `APP_JWT_SECRET` | Secret that signs login tokens, 32+ characters. **Required in production.** | a development-only value |
| `APP_CORS_ORIGINS` | Comma-separated origins allowed to call the API. | localhost dev origins and the mobile shells |
| `APP_RATE_LIMIT_PER_MINUTE` | Requests per user per minute on sign-in and AI endpoints. | `40` |
| `APP_JWT_TTL_HOURS` | How long a login lasts. | `168` |
| `SPRING_PROFILES_ACTIVE=prod` | Switches to PostgreSQL, configured by `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USER`, `DB_PASSWORD`. | file database |
| `PRONUNCIATION_URL` | Where the pronunciation service listens, as a URL or `host:port`. Empty switches the sound-by-sound check off. | empty |
| `PRONUNCIATION_API_KEY` | The secret shared with the pronunciation service (the same variable is set there). | empty |
| `PORT` | Port to listen on. | `8080` |

Web build variable: `VITE_API_URL`, the backend's public URL (see `web/.env.example`). Leave it empty in development.

## Deploy (Render)

1. Push this repository to GitHub.
2. In Render: **New → Blueprint**, pick the repository. It reads `render.yaml` and creates `boloenglish-db`,
   `boloenglish-api` and `boloenglish-web`.
3. When asked for the two unset values:
   - `VITE_API_URL` (on `boloenglish-web`): the API's URL, for example `https://boloenglish-api.onrender.com`.
   - `APP_CORS_ORIGINS` (on `boloenglish-api`): the web app's URL plus the mobile shells, for example
     `https://boloenglish-web.onrender.com,capacitor://localhost,https://localhost`.
4. Redeploy `boloenglish-web` after setting `VITE_API_URL` (it is baked in at build time).
5. Optional: deploy the pronunciation service from its own blueprint and point the API at it. See
   `python-service/README.md`, "Deploy on Render". Leave `PRONUNCIATION_URL` and `PRONUNCIATION_API_KEY` empty
   to run without it.

The free plans are for trying it out: the API sleeps when idle and the free database expires after 30 days. Pick paid
plans in `render.yaml` before real learners use it. The backend is a plain Docker image (`backend/Dockerfile`), so it
runs the same way on Railway, Fly.io or any container host; the web app is static files and can go on Vercel or
Netlify instead.

## Mobile apps (Capacitor)

The apps load the built web app from the device and call the deployed backend, so build with the API URL set:

```bash
cd web
# PowerShell: $env:VITE_API_URL = "https://boloenglish-api.onrender.com"
VITE_API_URL=https://boloenglish-api.onrender.com npm run build
npx cap sync
```

- **Android** (project already in `web/android`): `npx cap open android`, then build and run from Android Studio.
  The microphone permission is declared in the manifest.
- **iOS** (needs a Mac with Xcode): `npm i -D @capacitor/ios` is already done; run `npx cap add ios`, add
  `NSMicrophoneUsageDescription` ("Bolo listens while you hold the talk button") to `ios/App/App/Info.plist`,
  then `npx cap open ios`.

`APP_CORS_ORIGINS` on the backend must include `https://localhost` (Android) and `capacitor://localhost` (iOS).

## API

All routes are under `/api`. Everything except `auth` and `catalog` needs `Authorization: Bearer <token>`.
AI routes read the learner's keys from `X-Claude-Key`, `X-Groq-Key` and `X-OpenAI-Key`. The "say it" check reads
the learner's Sarvam AI key from `X-Sarvam-Key`.

| Route | Purpose |
|---|---|
| `GET /catalog` | Levels, scenarios, topics, modes, tutors, model choices, and `features` (what this server can do, e.g. the pronunciation check). |
| `POST /auth/register`, `POST /auth/login` | Create an account / sign in; returns a token. |
| `GET /me`, `PUT /me/settings`, `DELETE /me/weak` | Profile and settings; forget weak points. |
| `POST /sessions` | Start a practice session, exam or level check; returns the tutor's opening line. |
| `POST /sessions/{id}/turn` | Send what the learner said plus the app's delivery measurements; returns reply and feedback. |
| `POST /sessions/{id}/steer` | Change level, topic, scenario or tutor mid-conversation. |
| `PUT /me/level` | Set the learner's level (the Level menu, an accepted level check, undoing a promotion). |
| `POST /sessions/{id}/finish` | End the session, write the report and check whether the learner moves up a level. |
| `GET /sessions`, `GET /sessions/{id}`, `DELETE /sessions/{id}` | History, one session, delete. |
| `POST /speech/transcribe` | WAV in, text out (plus the optional OpenAI pronunciation check). |
| `POST /speech/tts` | Text in, the tutor's voice out. |
| `POST /speech/check` | A recording and the word or sentence the learner meant to say in; what Sarvam AI heard and each word marked heard or not out. Needs a Sarvam key. |
| `POST /speech/pronunciation` | A recording and the word or sentence the learner meant to say in; a score, each word marked, and the sounds that went wrong with a tip out. Needs the pronunciation service; no learner key. |
| `POST /dictionary/lookup` | A word or short phrase in; how to say it, its meaning, an example and a pronunciation tip out. |

## Before real users

- The database schema is created by Hibernate (`ddl-auto: update`). Move to versioned migrations (Flyway) before the
  schema starts changing with live data.
- The rate limit is per server instance and held in memory; use a shared store if you run more than one instance.
- There is no password reset or email verification yet.
- Model names in `backend/src/main/resources/catalog.json` are the single place to update when providers rename or
  retire models.
