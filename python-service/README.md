# Python service

The part of Bolo English that is written in Python. Each feature is a package of its own in this folder; today
there is one, `pronunciation`. A new feature goes in a new package next to it (`pyproject.toml` and the
`Dockerfile` pick it up without a change) and adds its routes to the application in `pronunciation/main.py`.

## pronunciation

Scores how a learner said a word or a sentence, sound by sound. The Java backend sends it a recording and the text
the learner meant to say; it answers with a score out of 100 for the whole, for every word and for every sound, and
names the sound it heard where the expected one went wrong ("th" said as "t").

It is a separate Python service because the work is done by a speech model, and the tools for that are in Python.
Learners never call it: only the backend does, with a shared secret.

## How it scores

1. **Text to sounds.** espeak-ng writes the sounds a clear speaker makes for the text ("think" → `θ ɪ ŋ k`).
2. **Recording to sounds.** A wav2vec2 phoneme model (`facebook/wav2vec2-lv-60-espeak-cv-ft`, run with ONNX
   Runtime on the CPU) gives, for every 20 ms of the recording, how likely each sound is.
3. **Alignment.** Each expected sound is placed where it most likely is in the recording.
4. **Score.** Around that place, the model's confidence in the expected sound is compared with its confidence in
   the sound it heard most clearly. Equal is 100; a hundred times weaker is 0. A consonant passes at 60, a vowel
   at 40.
5. **Accent is not a mistake.** A rolled or dropped "r", a retroflex "t" or "d", and vowels that differ between
   Indian, British and American English count as the expected sound (`pronunciation/domain/phones.py`). The
   confusions a learner should hear about (th/t, v/w, s/sh, z/j, f/p) do not.

The pass marks and the accent list are first values, checked only against a synthetic voice. Tune them on real
learner recordings before trusting the scores: `PRONUNCIATION_OK_CONSONANT`, `PRONUNCIATION_OK_VOWEL` and
`phones.py`.

## Layout

| Path | What it holds |
|---|---|
| `pronunciation/domain/` | The scoring logic, with no dependency on a framework or a model: alignment, scoring, accent rules, and the two ports (`Phonemizer`, `AcousticModel`). A port checks the contract of whatever implements it. |
| `pronunciation/infra/` | What implements the ports: espeak-ng, the ONNX model, the model download, WAV decoding. |
| `pronunciation/api/` | The HTTP endpoints and their JSON. |
| `pronunciation/config.py`, `bootstrap.py`, `main.py` | Settings from the environment, wiring, the application. |
| `tests/` | Unit tests on fakes, the ports' contract tests, and an end-to-end test on the real model. |

## API

`POST /v1/assessments` — multipart form, header `X-Api-Key: <secret>`.

| Field | |
|---|---|
| `file` | The recording: 16-bit PCM WAV, up to 20 seconds. The app sends 16 kHz mono; other rates are resampled. |
| `text` | What the learner meant to say, up to 300 characters. |

```json
{
  "text": "think",
  "score": 58,
  "words": [
    { "word": "think", "score": 58, "ok": false, "phones": [
      { "expected": "θ", "heard": "t", "score": 0, "ok": false, "start": 0.12, "end": 0.14 },
      { "expected": "ɪ", "heard": "ɪ", "score": 47, "ok": true, "start": 0.28, "end": 0.30 }
    ] }
  ]
}
```

`heard` is the expected sound when it was said well, another sound when it was replaced, and `null` when nothing
was heard there. Errors come back as `{"error": {"status", "message"}}`: 401 (wrong secret), 413, 422 (the
recording or the text cannot be scored; the message is written for the learner), 503 (busy).

`GET /health` — `{"status": "ok"}` once the model is loaded. Needs no secret.

## Configuration

| Variable | Purpose | Default |
|---|---|---|
| `PRONUNCIATION_API_KEY` | The secret the backend sends. **Required**; the service does not start without it. | – |
| `PRONUNCIATION_ALLOW_ANONYMOUS` | `true` to run without a secret, on a developer machine only. | `false` |
| `PRONUNCIATION_MODEL_FILE` | Which model to load (see below). | `onnx/model.onnx` |
| `PRONUNCIATION_MODEL_DIR` | Where the model is kept. | `./model` |
| `PRONUNCIATION_THREADS` | CPU threads for the model. | `1` |
| `PRONUNCIATION_MAX_CONCURRENCY` | Recordings scored at once; the rest wait up to 20 s, then get 503. | `1` |
| `PRONUNCIATION_OK_CONSONANT`, `PRONUNCIATION_OK_VOWEL` | Pass marks. | `60`, `40` |
| `PRONUNCIATION_MAX_AUDIO_SECONDS`, `PRONUNCIATION_MAX_TEXT_CHARS` | Limits on one request. | `20`, `300` |
| `PORT` | Port to listen on (Docker image). | `10000` |

### Choosing the model

| `PRONUNCIATION_MODEL_FILE` | Download | Memory while scoring | Quality |
|---|---|---|---|
| `onnx/model.onnx` (default) | 1.2 GB | about 1.5 GB | Reliable on single words and on sentences. |
| `onnx/model_quantized.onnx` | 0.3 GB | about 0.6 GB | Fine on sentences; on a single short word it mishears often. |

Both took under a second for a 2-second recording and 5 to 6 s for a 15-second one on one laptop CPU core. Memory was
measured on Windows; expect similar on Linux. The Docker image holds one model, chosen when it is built:
`docker build --build-arg MODEL_FILE=onnx/model_quantized.onnx .`

## Run it locally

You need Python 3.11+ and espeak-ng (`apt install espeak-ng`, `brew install espeak-ng`, or the Windows installer
from the espeak-ng releases page; on Windows also point `PRONUNCIATION_ESPEAK_LIBRARY` at `libespeak-ng.dll`).

```bash
cd python-service
python -m venv .venv && . .venv/bin/activate        # Windows: .venv\Scripts\activate
pip install -e ".[dev]"
python -m pronunciation.download                     # once: fetches the model into ./model

PRONUNCIATION_API_KEY=dev-secret uvicorn pronunciation.main:app --factory --port 10000
```

Then start the backend with `PRONUNCIATION_URL=http://localhost:10000` and `PRONUNCIATION_API_KEY=dev-secret`.
The app shows the sound-by-sound check on "Say it" as soon as the backend has a `PRONUNCIATION_URL`.

Tests: `pytest` runs everything that needs no model. With the model downloaded,
`PRONUNCIATION_TEST_MODEL_DIR=./model pytest` also runs the end-to-end test. Lint: `ruff check . && ruff format --check .`

Or with Docker: `docker build -t pronunciation . && docker run -p 10000:10000 -e PRONUNCIATION_API_KEY=dev-secret pronunciation`

## Deploy on Render

`render.yaml` in this folder creates this one service, as a **private service**: it has no public address and is
reached only by other services of the same Render workspace and region.

1. Open `render.yaml` and set `region` to the region `boloenglish-api` runs in. It cannot be changed later.
2. In Render: **New → Blueprint**, pick the repository, and set **Blueprint Path** to
   `python-service/render.yaml`. The first build takes several minutes: it downloads the model into the image.
3. When it is live, open the service's **Environment** page and copy the generated `PRONUNCIATION_API_KEY`.
4. On `boloenglish-api`, add two environment variables and redeploy:
   - `PRONUNCIATION_URL` = `http://boloenglish-python:10000`
   - `PRONUNCIATION_API_KEY` = the value copied in step 3
5. Check: `GET https://<your api>/api/catalog` now contains `"features": {"pronunciation": true}`, and "Say it" in
   the app shows a score.

Cost and size: the blueprint asks for the 1 CPU / 2 GB plan (`1c-2g`), which the default model needs. A private
service has no free plan, and the 512 MB plan is too small for either model: the smaller one alone peaks near
0.6 GB. So on Render the smaller model saves nothing; it is there for hosts that offer about 1 GB.

The service keeps nothing: no recording and no text is stored or logged.
