"""Everything that can be set from the environment, read once at start-up."""

import os
from collections.abc import Mapping
from dataclasses import dataclass
from pathlib import Path

from pronunciation.domain.scoring import ScoringRules
from pronunciation.infra.model_store import ModelSource


@dataclass(frozen=True)
class Settings:
    #: the shared secret the backend sends in X-Api-Key; None only when anonymous calls are allowed on purpose
    api_key: str | None
    model: ModelSource
    rules: ScoringRules
    espeak_voice: str
    espeak_library: str | None
    espeak_data: str | None
    threads: int
    #: recordings scored at the same time; each one holds a few hundred MB while it runs
    max_concurrency: int
    max_text_chars: int
    max_audio_seconds: float
    max_upload_bytes: int

    @staticmethod
    def from_env(env: Mapping[str, str] = os.environ) -> "Settings":
        api_key = env.get("PRONUNCIATION_API_KEY", "").strip() or None
        if api_key is None and env.get("PRONUNCIATION_ALLOW_ANONYMOUS", "").lower() != "true":
            raise RuntimeError(
                "Set PRONUNCIATION_API_KEY (the secret the backend sends), "
                "or PRONUNCIATION_ALLOW_ANONYMOUS=true on a developer machine."
            )
        defaults = ScoringRules()
        max_audio_seconds = float(env.get("PRONUNCIATION_MAX_AUDIO_SECONDS", "20"))
        return Settings(
            api_key=api_key,
            model=ModelSource(
                repo=env.get("PRONUNCIATION_MODEL_REPO", "onnx-community/wav2vec2-lv-60-espeak-cv-ft-ONNX"),
                revision=env.get("PRONUNCIATION_MODEL_REVISION", "c69750f5043e5e1f8a71ab95dd3b98338c280c92"),
                file=env.get("PRONUNCIATION_MODEL_FILE", "onnx/model.onnx"),
                directory=Path(env.get("PRONUNCIATION_MODEL_DIR", "./model")),
            ),
            rules=ScoringRules(
                ok_consonant=int(env.get("PRONUNCIATION_OK_CONSONANT", defaults.ok_consonant)),
                ok_vowel=int(env.get("PRONUNCIATION_OK_VOWEL", defaults.ok_vowel)),
            ),
            espeak_voice=env.get("PRONUNCIATION_ESPEAK_VOICE", "en-us"),
            espeak_library=env.get("PRONUNCIATION_ESPEAK_LIBRARY") or None,
            espeak_data=env.get("PRONUNCIATION_ESPEAK_DATA") or None,
            threads=int(env.get("PRONUNCIATION_THREADS", "1")),
            max_concurrency=int(env.get("PRONUNCIATION_MAX_CONCURRENCY", "1")),
            max_text_chars=int(env.get("PRONUNCIATION_MAX_TEXT_CHARS", "300")),
            max_audio_seconds=max_audio_seconds,
            # 16 kHz 16-bit mono, with room for a recording the app has not resampled
            max_upload_bytes=int(max_audio_seconds * 48_000 * 2 * 2) + 4096,
        )
