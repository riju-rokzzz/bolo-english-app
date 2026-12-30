"""Stand-ins for espeak-ng and the phoneme model, so the logic is tested without either."""

import io
import wave

import numpy as np

from pronunciation.domain.models import Emissions, WordPhones
from pronunciation.domain.ports import SAMPLE_RATE, AcousticModel, Phonemizer

LABELS = ("<pad>", "<unk>", "θ", "t", "ɪ", "ŋ", "k", "s", "ɹ", "r", "v", "w")
BLANK = 0
#: frames of silence before the first sound and between two sounds
GAP = 3


class FakePhonemizer(Phonemizer):
    """Knows the words it is given; every other word has no sounds."""

    def __init__(self, words: dict[str, tuple[str, ...]]):
        self._words = words

    def _phonemize(self, text: str) -> list[WordPhones]:
        return [WordPhones(word, self._words.get(word.lower(), ())) for word in text.split()]


class FakeModel(AcousticModel):
    """Hears the sounds it was scripted with, whatever the recording is."""

    def __init__(self, heard: list[str | None], confidence: float = 0.9):
        self._scripted = spoken(heard, confidence)

    def _emissions(self, samples: np.ndarray) -> Emissions:
        return self._scripted


def spoken(heard: list[str | None], confidence: float = 0.9) -> Emissions:
    """
    Emissions as a CTC model gives them: silence, with one sharp frame per sound. None is a sound that was
    left out: its frame stays silent.
    """
    frames = GAP + len(heard) * (GAP + 1)
    probs = np.full((frames, len(LABELS)), 1e-4)
    probs[:, BLANK] = 1.0
    for i, label in enumerate(heard):
        if label is not None:
            frame = GAP + i * (GAP + 1)
            probs[frame, BLANK] = 1 - confidence
            probs[frame, LABELS.index(label)] = confidence
    probs /= probs.sum(axis=1, keepdims=True)
    return Emissions(log_probs=np.log(probs), labels=LABELS, blank=BLANK, frame_seconds=0.02)


def wav_bytes(seconds: float = 1.0, rate: int = SAMPLE_RATE, channels: int = 1) -> bytes:
    """A WAV file holding a quiet tone."""
    tone = (np.sin(np.arange(int(seconds * rate)) * 0.05) * 8000).astype("<i2")
    out = io.BytesIO()
    with wave.open(out, "wb") as wav:
        wav.setnchannels(channels)
        wav.setsampwidth(2)
        wav.setframerate(rate)
        wav.writeframes(np.repeat(tone, channels).tobytes())
    return out.getvalue()


SILENCE = np.zeros(SAMPLE_RATE, dtype=np.float32)
