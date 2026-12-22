# Plan: Greetings & Welcome

A new practice mode, placed after **Group discussion** in the mode bar:

- **👋 Greetings.** Short role-play scenes in which the learner greets, welcomes, replies to a greeting, introduces people and says goodbye, each in the right tone for who they are talking to, where they are and what time it is.

It is aimed at two groups:

- **School and college students**, with the situations they meet every day: a teacher in the corridor, a new classmate, a guest at a school function, a friend's parents, a festival.
- **Working learners**, with office situations: welcoming a visitor or client, opening a meeting, greeting a new colleague, starting a video call with an overseas team, seeing a guest off.

In both, the feedback is about being **polite and natural**, not only grammatical.

Status: milestones 1 to 3 are built and tested on a developer machine (backend tests, web build, a browser check
with scripted server answers). Not tried with a real model or a real microphone yet. Not committed, not deployed.
Milestone 4 (polish) is not built.

Where the build differs from the plan below:

- **Levels and tracks (§2, §3.1).** A situation is offered to ladder learners from its lowest level, whatever
  tracks it names. `tracks` only narrows it on the Proficient tracks. So "B2+, BUS track" means: from
  Upper-Intermediate on the ladder, and on the Business track, but not on Academic or Orator.
- **Office practice below Elementary.** No office situation starts at Beginner, so a Beginner who picks Office
  practice gets the Elementary ones.
- **Catalog fields.** Each situation also has `who` (what the learner sees: "Your class teacher") beside `role`
  (what the tutor is told), and `festival_wishes` has `variants` (the festival is drawn at random). The clock
  times per setting, and the labels of the options, settings and tones, are in the `greet` block too.
- **State.** Each scene in `greetJson` also keeps `from`, the message count when it began. The tutor only hears
  the current scene's lines, and the report's transcript is marked scene by scene.
- **Tone problems** are reported in the etiquette note, the "Say it better" line and the scene's wrap-up, not as
  entries in Mistakes, so they stay out of the weak-point memory as §0 decided.
- **Report table.** Scene, what you said, a better line; the verdict is a pill under the scene's name.
- **Open questions (§8).** Not acted on: scenes may repeat from one session to the next; both "ma'am / sir" and
  the teacher's name are accepted; the welcome speech is a scene.

---

## 0. Decisions already made

| Question | Decision |
|---|---|
| Mode id and label | `greet`, **👋 Greetings**. Added to `catalog.json` `modes` after `gd`, so the mode bar shows it last. |
| One long chat or short scenes? | **Short scenes.** A session is 3 scenes (5 for "Full practice"), each 2–4 exchanges. Greetings are short; a long chat would turn into free chat. |
| Live feedback? | **Yes, gentle** (unlike Exam, Debate and GD). This is a learning mode: the learner should see the better phrase straight after saying it. |
| Who plays the other person? | The selected tutor, in a role (teacher, classmate, guest, parent). No new art. |
| Does it count towards the next level? | **No.** Turns are too short to judge level fairly. The report says so, using the existing `not_counted` outcome. |
| Do mistakes feed the weak-point memory? | **Yes**, language errors only, exactly as in Free chat. Register mistakes (too casual, wrong time of day) are kept in the report, not in `WeakTracker`. |
| Typed-in custom situations? | **No** in this plan. Curated situations only. |

---

## 1. How it works for the learner

### 1.1 Setup

Mode **👋 Greetings**, then:

| Field | Values |
|---|---|
| Tutor | The person you will talk to (same tutor picker as today). |
| Level | Same level dropdown. It changes the phrases offered and how much small talk follows the greeting. |
| Situation | **Mixed practice (3 scenes)** (default), **Full practice (5 scenes)**, **Office practice (3 scenes)**, or one situation from §2. |

The hint line under the setup reads: *"Short role-plays: greet, welcome, reply and say goodbye in the right tone. Feedback after every line."*

### 1.2 A scene

1. **Scene card** appears in the chat (new chat item, see §5.3):
   - Where and when: *"School corridor · 8:40 am"*
   - Who: *"Your class teacher, Mrs Meera Rao"* with the tutor's avatar
   - Tone pill: **Formal**, **Polite**, or **Friendly**
   - Your goal: *"Greet her and tell her you have finished the project."*
   - **Phrases you can use:** 3–4 model phrases for this level, each with 🔊 hear it (and 🎤 Say it when a Sarvam key is saved).
2. **Who speaks first** depends on the scene. In "you see your teacher", the learner must open; the tutor waits. In "a guest arrives at the gate", the guest says hello first and the learner must welcome them.
3. **2–4 exchanges.** The tutor stays in role and answers naturally ("Good morning! Oh, already? Well done."), then gives the learner a reason to reply once more (a question, a thank-you, a goodbye).
4. **Scene closes** with a one-line wrap-up card: ✓ what was good, and one **Better way** line with 🔊.
5. The next scene card appears. After the last scene the app offers **Finish & report**.

### 1.3 Feedback on each line

The usual side panel stays live, with one addition: an **Etiquette** row (the existing `etiquette` field) that checks:

| Check | Example of what is flagged |
|---|---|
| Tone fits the person | "Hey, what's up?" to the principal |
| Time of day | "Good night" as a hello at 8 pm; "Good noon" |
| Reply to "How are you?" | No reply, or no question back |
| Name and title | "Hello sir, how are you sir?" (repeated *sir*); "Myself Riju" |
| Opening and closing | Ending a conversation without a goodbye; "Bye" to a guest without thanking them |
| Festival and occasion wishes | "Happy Diwali to you also" → "Happy Diwali to you too!" / "Same to you!" |
| Hosting a visitor (office) | Not offering a seat or a drink; not saying who they will meet or how long they will wait |
| Office phrasing | "Myself Riju from HR" → "I'm Riju, from HR."; "Please do the needful"; "Kindly revert" said aloud; "Hi all" to open a meeting with senior clients |
| Names in business | First name with a senior client before they offer it; no name at all when welcoming an expected visitor |

Grade chips on the learner's bubble get one more chip: **E** (etiquette), coloured like the others.

---

## 2. The situations

Kept in `catalog.json` under a new `greet.situations` list. Each one has the fields in §3.1, including a `setting`: `school`, `family` or `office`.

### 2.1 School and family (16)

| id | Situation | Tone | Who opens | Levels |
|---|---|---|---|---|
| `teacher_morning` | Greeting your teacher in the corridor before class | Formal | Learner | A1+ |
| `principal_office` | Entering the principal's office | Formal | Learner | A2+ |
| `new_classmate` | Meeting a new classmate on the first day | Friendly | Learner | A1+ |
| `welcome_new_student` | Welcoming a new student who has joined your class | Friendly | Tutor | A2+ |
| `friends_parents` | Arriving at a friend's home; their parent opens the door | Polite | Tutor | A1+ |
| `elders_relatives` | Greeting grandparents or elder relatives at a family function | Polite | Learner | A1+ |
| `old_friend` | Bumping into a friend you have not seen for a year | Friendly | Tutor | A2+ |
| `festival_wishes` | Wishing a neighbour or teacher on a festival (Diwali, Eid, Christmas, Pongal, Onam, Guru Nanak Jayanti, New Year) | Polite | Either | A1+ |
| `birthday_wishes` | Wishing a classmate happy birthday and replying to thanks | Friendly | Learner | A1+ |
| `phone_call` | Calling a classmate's home and asking to speak to them | Polite | Learner | A2+ |
| `online_class` | Joining a video class late and greeting the teacher | Formal | Learner | A2+ |
| `introduce_others` | Introducing your friend to your parent | Polite | Learner | B1+ |
| `chief_guest` | Welcoming the chief guest at the school gate on Annual Day | Formal | Tutor | B1+ |
| `welcome_speech` | Giving a 30-second welcome address to start a school function | Formal | Learner | B2+, ORA track |
| `interview_greeting` | Walking into a college admission interview | Formal | Learner | B1+, BUS/ACA |
| `leave_taking` | Ending a visit politely and saying goodbye | Polite | Learner | A1+ |

### 2.2 Office and professional (10)

| id | Situation | Tone | Who opens | Levels |
|---|---|---|---|---|
| `office_reception` | A visitor arrives at your office reception for a meeting; you welcome them, offer a seat and a drink, and say who will meet them | Formal | Tutor | A2+ |
| `client_meeting_open` | Opening a meeting with a visiting client: welcome, thanks for coming, introductions, the agenda in one line | Formal | Learner | B1+ |
| `new_colleague` | Welcoming a new colleague on their first day and offering to show them around | Friendly | Learner | A2+ |
| `manager_morning` | Greeting your manager in the morning and giving a one-line update | Polite | Learner | A2+ |
| `client_phone` | Answering the office phone when a client calls and putting them through | Formal | Tutor | A2+ |
| `video_call_open` | Starting a video call with an overseas team: greeting across time zones, checking everyone can hear | Polite | Learner | B1+ |
| `networking_event` | Introducing yourself to someone at a conference or networking event, and exchanging what you do | Polite | Either | B1+ |
| `foreign_delegation` | Welcoming a visiting delegation of senior managers from abroad in the conference room | Formal | Learner | B2+, BUS track |
| `event_welcome` | Opening remarks welcoming everyone to a company event or town hall (30–45 seconds) | Formal | Learner | B2+, BUS/ORA tracks |
| `seeing_guest_off` | Walking a visitor out after the meeting: thanking them, next steps, a safe-journey goodbye | Polite | Learner | A2+ |

Office scenes use office times of day ("10:30 am", "4:15 pm") and office places (reception, conference room, your desk, a video call).

### 2.3 How scenes are picked

- **Mixed practice** picks 3 situations at the learner's level from **school and family**, always one **Formal**, one **Polite or Friendly**, and one where the **tutor opens** (so the learner practises replying).
- **Full practice** picks 5 by the same rule and always ends with `leave_taking`.
- **Office practice** picks 3 from **office**, by the same tone and who-opens rule, and always ends with `seeing_guest_off`.
- On the **Business (BUS)** track, Mixed practice uses office situations as well, so a working learner gets a blend.

Each scene is given a **time of day** at start (morning, afternoon, evening), drawn from the situation's allowed times, so the learner has to choose the right greeting.

---

## 3. Catalog

### 3.1 New `greet` block

```json
"greet": {
  "sceneCount": { "mixed": 3, "full": 5, "office": 3 },
  "maxExchanges": 4,
  "situations": [
    {
      "id": "teacher_morning",
      "label": "Greeting your teacher before class",
      "setting": "school",
      "tone": "formal",
      "opens": "learner",
      "minLevel": "A1",
      "tracks": [],
      "times": ["morning"],
      "place": "School corridor",
      "role": "the learner's class teacher",
      "goal": "Greet the teacher and tell them you have finished the project.",
      "phrases": {
        "basic": ["Good morning, ma'am.", "Good morning, sir. How are you?"],
        "more": ["Good morning, ma'am. I've finished the project you gave us.", "Good morning, sir. Do you have a minute?"]
      }
    }
  ]
}
```

- `setting`: `school`, `family` or `office`; decides which practice option can pick the situation and how the picker groups it.
- `tone`: `formal`, `polite` or `friendly`.
- `opens`: `learner`, `tutor` or `either` (the server picks).
- `phrases.basic` is shown at A1–A2, `phrases.more` from B1 up; both from C1.
- `tracks`: when not empty, the situation appears only on those Proficient tracks (`BUS`, `ACA`, `ORA`), as `scenarioTracks` does today.

### 3.2 New mode entry

```json
"greet": {
  "label": "👋 Greetings",
  "hint": "Short role-plays: greet, welcome, reply and say goodbye in the right tone. Feedback after every line.",
  "preset": {
    "strict": "lenient",
    "allErrors": false,
    "better": true,
    "wordChoice": true,
    "construction": false,
    "pronFix": true,
    "newWords": false,
    "coachCard": false
  }
}
```

---

## 4. Server

### 4.1 Session state

- `PracticeSession`: new `isGreet()` (`"greet".equals(mode) && PRACTICE.equals(kind)`), included in `isStructured()`.
- New nullable text column `greetJson` on the session (stored the same way as `placementJson`), holding:

```json
{ "scenes": [{ "id": "teacher_morning", "time": "morning", "opens": "learner" }],
  "index": 0, "exchange": 0, "finished": false,
  "results": [{ "id": "teacher_morning", "tone_ok": true, "note": "...", "better": "..." }] }
```

- The session's `scenario` field holds the chosen option: `mixed`, `full`, `office` or a situation id.

### 4.2 New `tutor/GreetRules.java` (pure logic, no network)

- `pick(option, level, track, random)` → the scene list, following the rules in §2.
- `next(state, modelSaysSceneDone)` → advance `exchange`; move to the next scene when the model marks the scene done or `exchange` reaches `maxExchanges`; set `finished` after the last scene.

### 4.3 `TutorService`

- `start`: for `greet`, validate the option (`mixed`, `full`, `office`, or a known situation id at this level, else `mixed`), build the state, save, and return the first **scene card** plus, when the tutor opens, the tutor's first line.
- `turn`: as for free chat, plus: pass the current scene to the prompt, read `scene_done` and the scene result from the model's JSON, call `GreetRules.next`, and when a scene ends return the wrap-up and the next scene card.
- `steer`: changing tutor or level mid-session is refused for `greet`, like Exam ("Finish this practice first.").

### 4.4 `PromptBuilder`

New section in the system prompt when the mode is `greet`:

- The tutor plays `role` at `place`, at the given time of day, in the given tone. Stay in role; never teach inside the reply.
- If `opens` is `tutor`, the first reply is the role's own greeting (e.g. the chief guest: "Good morning! Thank you for receiving me.").
- Replies are 1–2 short sentences, and each one gives the learner a natural reason to answer once more, until the scene has had its exchanges.
- Indian school and family context is normal: *ma'am / sir*, *aunty / uncle* for a friend's parents, festival wishes. Model the natural form, not over-formal letter English ("Respected sir" belongs to a written speech, not a corridor).
- In office scenes, model international business English that still sounds natural in an Indian office: "Welcome to [company]. Please have a seat. Can I get you some tea, coffee or water?", "Thank you for coming all this way.", "I'm Riju, from HR." Visitors and clients are addressed as Mr / Ms + surname until they offer their first name. Overseas callers may be in another time zone ("Good morning from Bengaluru, and good evening to the London team").
- The JSON reply gains:
  - `scene_done` (boolean): the learner has completed the goal and the exchange has come to a natural end.
  - `scene_result`: `{ "tone_ok": bool, "time_ok": bool, "note": "<one line of what was good or off>", "better": "<the best thing to have said, at this level>" }`, only when `scene_done` is true.
  - `etiquette` (existing field): score and note for this line, checked against §1.3.

### 4.5 Report

`REPORT_TITLES.greet = "Greetings practice report"`. The report prompt gets a `greet` block:

```json
"greet": {
  "scenes": [{ "title": "...", "tone": "formal", "verdict": "good | almost | redo", "said": "<the learner's key line>", "better": "<a better line>" }],
  "phrases_mastered": ["..."],
  "phrases_to_practise": ["..."]
}
```

plus the usual `aspects`, `patterns`, `phrases` and `next_focus`. Level outcome is always `not_counted`, with the sentence "Greetings practice does not count towards your level."

### 4.6 Rate limits and keys

No change: the same session routes, the same provider keys, the same rate limit. No new endpoint.

---

## 5. Web app

### 5.1 Types and catalog

- `types.ts`: `ModeId` gains `'greet'`; `Catalog.greet` with the §3.1 shape; `SessionView.greet?: { index: number; total: number; scene: GreetScene; finished: boolean }`; `Report.greet?`.
- The mode button appears by itself, because the bar is drawn from `catalog.modes` in order.

### 5.2 Setup bar (`Tutor.tsx`)

- For `greet`, the scenario field is labelled **Situation**, with *Mixed practice (3 scenes)*, *Full practice (5 scenes)* and *Office practice (3 scenes)* first, then the situations available at the chosen level, grouped under **School**, **Home & family** and **Office** (`<optgroup>`), with the tone after each name ("Welcoming a visitor at reception · Formal").
- The Topic field is hidden in this mode.

### 5.3 Scene strip and scene card

- **Scene strip** above the chat (new `GreetStrip` in `Room.tsx`, styled like the debate strip): *Scene 2 of 3 · School corridor · 8:40 am*, the tone pill, and the tutor's avatar with their role ("Class teacher").
- **Scene card**: new `ChatItem` kind `scene`, drawn as a card with the place and time, the role, the goal, and the phrase list with 🔊 hear it and 🎤 Say it (the existing `SayCheck`, when a Sarvam key is saved).
- **Wrap-up card**: new kind `sceneDone`: ✓ or ↻, the one-line note, and the **Better way** line with 🔊.
- Tone pill colours: Formal indigo, Polite peacock blue, Friendly saffron. These are not grade colours, so they do not use green, amber or red.

### 5.4 Welcome card

For `greet`, the three steps read **Read the scene**, **Say hello your way**, **See the better way**.

### 5.5 Report dialog (`Dialogs.tsx`)

A **Scenes** table (scene, tone, verdict pill, what you said, a better line with 🔊), then **Phrases you used well** and **Phrases to practise** with 🔊 and Say it.

### 5.6 Styles

`.scene-card`, `.scene-done`, `.tone-pill` (`.formal`, `.polite`, `.friendly`) and the strip, using the existing tokens in both themes.

---

## 6. Tests

- `GreetRulesTest`: Mixed gives 3 school or family scenes with one formal, one tutor-opens; Full gives 5 and ends with `leave_taking`; Office gives 3 office scenes and ends with `seeing_guest_off`; Mixed on the BUS track can include office scenes; track-only situations appear only on their track; a scene closes at `maxExchanges` even without `scene_done`; the session finishes after the last scene.
- `GreetFlowTest` (scripted model, like `SpokenCheckFlowTest`): start returns a scene card; a tutor-opens scene starts with the tutor's line; `scene_done` moves to the next scene; finish returns a report with `greet.scenes` and the `not_counted` outcome.
- `npm run build` and `npm run lint` in `web/`.
- In a browser: one Mixed session in light and dark themes, on desktop and phone widths.

---

## 7. Milestones

1. **Catalog and server.** The `greet` block with all 26 situations (16 school and family, 10 office), the mode entry, `GreetRules`, the state column, the prompt section, `scene_done` handling. Tests from §6.
2. **Web app.** Mode, situation picker, scene strip, scene and wrap-up cards, etiquette chip.
3. **Report and history.** Report block and dialog section; past sessions show the scenes.
4. **Polish (optional).** Festival scenes follow the calendar (Diwali in October/November, Eid by date, and so on); Say it on every phrase in the report; a "Practise this scene again" button on the wrap-up card.

---

## 8. Open questions

- Should Mixed practice avoid repeating a situation the learner did in the last session? (Proposed: yes, using the last finished `greet` session's scene ids.)
- Should *ma'am / sir* be offered as the default for teachers, or the teacher's name ("Good morning, Mrs Rao")? (Proposed: both in the phrase list; neither is marked wrong.)
- Is a 30-second welcome speech (`welcome_speech`) a scene, or a separate short mode later? (Proposed: keep it as a scene, only on the Orator track and from B2.)
