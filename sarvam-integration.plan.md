# Sarvam AI integration: the "Say it" pronunciation check

Status: built and tested on a developer machine. Not committed, not deployed.

## Goal

Let a learner say a word or a sentence out loud and find out whether it was understood, using Sarvam AI's
Indian-English speech recognition.

## What Sarvam can and cannot do

- Sarvam AI offers speech to text, text to speech, translation and chat models.
- It has **no pronunciation scoring**. Nothing in its API says which sound was wrong or gives a score.
- So the check is built on speech to text: Sarvam writes down what it heard and the app compares that with what
  the learner meant to say.

This means the check answers "was I understood?", not "which sound did I get wrong?". A recogniser can also accept
a slightly wrong pronunciation, because it guesses the most likely word.

## What the learner sees

The check lives in the "Look up a word" card (see `dictionary-lookup.plan.md`).

1. The learner looks up a word. Under the "hear it" buttons there is a **🎤 Say it** button, and after the example
   sentence a **🎤 Say the sentence** button.
2. They press it, speak, and press **⏹ Stop**. Recording also stops by itself after 15 seconds.
3. The card shows one of:
   - **✓ Understood: "routine"**
   - **Heard "rotten".** For a sentence, the words that were not heard are listed in red.
   - **Didn't catch that.** when nothing was recognised.
4. **🎤 Try again** repeats the check.

Without a Sarvam key the card shows a hint: "Add a Sarvam AI key in ⚙ Settings to say the word and have it
checked."

## Where it is on and off

| Situation | Say it |
| --- | --- |
| Free chat, coach, debate, group discussion, with a Sarvam key | On |
| No Sarvam key saved | Hint only |
| Exam or level check | Off, with the rest of the word lookup |

## The key

The Sarvam key follows the same rule as the Claude, Groq and OpenAI keys.

- The learner pastes it in ⚙ Settings, in the new **Sarvam AI key** field. It is optional.
- It is saved only in the browser's local storage on the learner's device.
- It travels in the `X-Sarvam-Key` header, and only with the check request. Other requests do not carry it, so an
  older deployed backend that does not know the header is not affected.
- The server never stores or logs it.
- It is never written into a file in this repository.

## How it is built

### Sarvam API used

| | |
| --- | --- |
| Route | `POST https://api.sarvam.ai/speech-to-text` (multipart) |
| Auth header | `api-subscription-key` |
| Fields | `file` (16 kHz WAV), `model=saaras:v4`, `language_code=en-IN`, `mode=verbatim` |
| Answer | `{ request_id, transcript, language_code }` |
| Bad key | 403 `invalid_api_key_error` |

### Backend

- `ai/ProviderKeys`: a fourth key, `sarvam`, read from `X-Sarvam-Key`. Sarvam is not added to the `Provider` enum,
  because it is not a tutor model.
- `config/SecurityConfig`: `X-Sarvam-Key` added to the headers a browser may send (CORS).
- `ai/SarvamClient`: `transcribe(key, wav)` posts the recording to Sarvam and returns the transcript. 15 s to
  connect, 60 s to read. Errors become clear messages: key not accepted (401/403), credit used up (402), rate or
  credit limit (429), Sarvam unreachable (502).
- `speech/SpokenCheck`: `compare(target, heard)`, pure logic with no network.
  - Case and punctuation are ignored ("Routine." matches "routine", "dont" matches "Don't").
  - Words are lined up in order (longest common subsequence), so swapped words do not match.
  - Extra words the learner said ("um", "hot") are ignored.
  - `match` is true when every word of the target was heard in order.
- `speech/SpeechController`: `POST /api/speech/check`.
  - In: multipart `file` (WAV) and `target` (the word or sentence, at most 300 characters).
  - Out: `{ target, heard, match, words: [{ word, ok }] }`.
  - Refused before Sarvam is called: no login (401), no Sarvam key (400), empty or too long target (400), a
    recording under 1,000 bytes (400).
  - Covered by the existing rate limit on `/api/speech/`.

### Web app

- `types.ts`: `Keys.sarvam` and the `SpokenCheck` result type.
- `api.ts`: the key store keeps `sarvam`; `api.checkSpoken(wav, target)` sends the recording with `X-Sarvam-Key`.
- `Dialogs.tsx`: the **Sarvam AI key** field in Settings.
- `SayCheck.tsx` (new): the button and its result. It opens the microphone itself, stops the tutor's voice first so
  it is not recorded, converts the recording to 16 kHz WAV with the existing `toWav16k`, and releases the
  microphone when the recording stops or the card goes away.
- `Lookup.tsx`: shows `SayCheck` under the word and after the example, or the hint when there is no key.
- `Tutor.tsx` → `SidePanel.tsx` → `Lookup.tsx`: pass down whether a Sarvam key is saved.
- `styles.css`: `.saycheck` styles.

### Tests

- `SpokenCheckTest` (5 tests): case and punctuation, nothing heard, a sentence marked word by word, extra words and
  word order, repeated words.
- `SpokenCheckFlowTest` (3 tests): the route with a scripted Sarvam answer; no key and no login send nothing to
  Sarvam; the browser is allowed to send `X-Sarvam-Key`.

### Docs

- `README.md`: a "Say it" bullet under How it works, the `X-Sarvam-Key` header and the `POST /speech/check` row.
- `dictionary-lookup.plan.md`: a short section pointing at this check.

## Cost

- Sarvam gives ₹100 of free credit at sign-up, then charges as you go.
- Speech to text costs about ₹0.49 per minute of audio. A single word is a second or two, so one check costs a
  small fraction of a paisa to a few paise.
- The cost falls on the learner's own Sarvam account, like the other keys.

## Known limits

- It does not point at a wrong sound or give a pronunciation score.
- The recogniser may "correct" a slightly wrong pronunciation and report it as understood.
- Spelling variants (colour / color) and numbers written as digits ("2" for "two") can show as not heard.
- A very short word said alone is harder to recognise than a word in a sentence.

## Not in this version

- Sarvam as a tutor voice (its text to speech has Indian-English voices).
- Sarvam as the speech recogniser for the main conversation, in place of Groq or OpenAI.
- Say it on the corrections in the feedback panel, or on any tutor sentence in the chat.
- Keeping a history of checked words.

## Checks

| Check | Result |
| --- | --- |
| `mvn test` in `backend/` | Passes: 46 tests, 8 of them new |
| `npm run build` in `web/` | Passes |
| `npm run lint` in `web/` | Only warnings of kinds that were already there |
| `SarvamClient` against the real Sarvam service | Five test recordings transcribed correctly; a bad key is refused with a clear message |
| The button in a real browser, with a real microphone | **Not done yet** |

## Still to do

1. Restart the backend, paste the Sarvam key in ⚙ Settings, and try Say it in the browser and on a phone.
2. Commit and push, so Render deploys the new route. Deploy the backend before or together with the web app.
3. Regenerate the Sarvam key that was shared in chat while building this, and use the new one.
