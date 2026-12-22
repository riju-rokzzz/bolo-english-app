# Plan: word lookup (dictionary and pronunciation) in the side panel

## Goal

During a conversation the learner can look up any word and see how to say it and what it means, without leaving
the session.

## What the learner sees

A "Look up a word" card at the top of the right-hand panel, above "Working on".

- **Two ways to look up**
  - type a word or short phrase and press Enter;
  - tap any word in a tutor message (the sentence it came from is sent along, so the meaning fits that sentence).
- **The result**
  - the word and its part of speech;
  - how to say it in plain letters with the stressed syllable in capitals, plus the phonetic (IPA) spelling;
  - "hear it" and "slowly" buttons, in the tutor's current voice;
  - a short meaning in words suited to the learner's level;
  - the word in the learner's own language (Bengali, Hindi and others), when they chose one in Settings;
  - one example sentence, which can also be played;
  - a pronunciation tip when the word has a trap (silent letter, stress, a commonly mispronounced sound).
- **Not a word:** a short note and, when the model can guess it, a "Did you mean …?" link.

## Where it is on and off

| Situation | Lookup |
|---|---|
| No session, Free chat, Coach | on |
| Debate, Group discussion | on (the rest of the panel stays dimmed) |
| Exam, Level check | off, with a note: both promise no help during the test |

## How it is built

### Backend

1. `PromptBuilder.dictionary(level)`: the brief for one dictionary entry, returned as JSON.
2. New `dictionary/DictionaryController` with `POST /api/dictionary/lookup`.
   - Input: `word` (1-60 characters, up to 5 words), `level`, optional `context` sentence.
   - Uses the learner's own key and chosen chat model, like every other AI call.
   - Returns only the known fields, each cut to a sensible length.
3. `RateLimitFilter`: count `/api/dictionary/` calls, as for the other AI routes.
4. `TutorService.provider` / `model`: made public so the new controller picks the model the same way.
5. Test `DictionaryFlowTest`: a lookup with a scripted model, a rejected input, and a call without a login.

### Web app

1. `types.ts`: `WordEntry`. `api.ts`: `api.lookup`.
2. New `Lookup.tsx`: the card (input, loading, result, error). Results are remembered for the session, so a
   repeated lookup costs nothing.
3. `SidePanel.tsx`: the card goes first. The dimming moves from the whole panel to the feedback sections only, so
   the lookup stays usable in a debate or group discussion.
4. `Tutor.tsx`: words in tutor messages become tappable (not during an exam or level check) and send the word and
   its sentence to the card.
5. `styles.css`: the card and the tappable words.

### The word in the learner's own language (added after the first version)

The learner picks a language under Settings → "Your language"; the default is "English only". A looked-up word
then also shows the closest word or short phrase in that language, in its own script, for the sense the word has
in the sentence it was tapped in.

1. `catalog.json`: a `languages` list (English only, Bengali, Hindi, Marathi, Tamil, Telugu, Gujarati, Kannada,
   Malayalam, Punjabi, Odia, Urdu) and a `myLang` setting, `none` by default. Adding a language is one line here.
2. `Catalog.language(id)`: the language's English name, or nothing for `none` or an unknown id.
3. `PromptBuilder.dictionary(level, language)`: asks for a `translation` field only when a language is chosen.
4. `DictionaryController`: reads `myLang` from the learner's settings and returns `translation` and
   `translationLanguage`; neither is sent when no language is chosen.
5. `Dialogs.tsx`: the "Your language" choice in Settings. `Lookup.tsx`: the translation line under the meaning.
   `types.ts`, `SidePanel.tsx`, `Tutor.tsx`, `styles.css`: the setting passed through and styled.
6. `DictionaryFlowTest`: a translation comes back only after the learner chose a language.

### "Say it": checking the word with Sarvam AI (added later)

The learner can say the looked-up word, or its example sentence, and see whether it was understood.

- Sarvam AI has no pronunciation scoring, so the check uses its speech recognition (`saaras:v4`, Indian English,
  verbatim mode): Sarvam writes down what it heard and the app compares that with the target, word by word.
- The result is "understood", or what was heard with the words that were not heard marked. It does not say which
  sound was wrong, and a recogniser can still accept a slightly wrong pronunciation.
- Backend: `SarvamClient` (speech to text), `SpokenCheck` (the comparison: case and punctuation ignored, order
  counts, extra words ignored) and `POST /api/speech/check` (recording + target in; `heard`, `match` and the marked
  words out).
- The Sarvam key follows the same rule as the other keys: saved only on the learner's device (a new field in
  Settings), sent in `X-Sarvam-Key` with the check request only, never stored or logged by the server.
- Web: a `SayCheck` button under the word and after the example in the lookup card. Without a Sarvam key the card
  shows a hint instead. Off during an exam and a level check, with the rest of the lookup.
- Tests: `SpokenCheckTest` (the comparison) and `SpokenCheckFlowTest` (the route with a scripted Sarvam answer,
  the missing key, the login, and the CORS header).

### Docs

`README.md`: one line under "How it works" and the new route in the API table.

## Not in this version

- Saving looked-up words to a vocabulary list.
- The full meaning, example and tip explained in the learner's own language (only the word itself is translated).

## Checks before it is done

- `mvn test` in `backend/` passes, including the new test.
- `npm run build` and `npm run lint` in `web/` pass.
- A real lookup against the running app, if a provider key is available on this machine; otherwise said so.
