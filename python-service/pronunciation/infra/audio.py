"""Reads an uploaded WAV file into the samples the acoustic model takes: 16 kHz, mono, float."""

import io
import wave

import numpy as np

from pronunciation.domain.errors import InvalidAudio
from pronunciation.domain.ports import SAMPLE_RATE

MIN_SECONDS = 0.2


def decode_wav(data: bytes, max_seconds: float) -> np.ndarray:
    """16-bit PCM WAV in; samples in -1..1 out. Stereo is mixed down and other sample rates are resampled."""
    try:
        with wave.open(io.BytesIO(data), "rb") as wav:
            channels = wav.getnchannels()
            rate = wav.getframerate()
            width = wav.getsampwidth()
            raw = wav.readframes(wav.getnframes())
    except (wave.Error, EOFError) as e:
        raise InvalidAudio("The recording is not a WAV file.") from e
    if width != 2 or channels < 1 or rate <= 0:
        raise InvalidAudio("The recording must be 16-bit PCM WAV.")

    samples = np.frombuffer(raw[: len(raw) - len(raw) % (2 * channels)], dtype="<i2").astype(np.float32) / 32768.0
    if channels > 1:
        samples = samples.reshape(-1, channels).mean(axis=1)
    seconds = samples.size / rate
    if seconds < MIN_SECONDS:
        raise InvalidAudio("That recording was too short.")
    if seconds > max_seconds:
        raise InvalidAudio(f"That recording was too long. Keep it under {max_seconds:g} seconds.")
    if rate != SAMPLE_RATE:
        samples = _resample(samples, rate)
    return np.ascontiguousarray(samples, dtype=np.float32)


def _resample(samples: np.ndarray, rate: int) -> np.ndarray:
    """Linear interpolation: enough for speech that the app normally sends at 16 kHz already."""
    length = max(1, round(samples.size * SAMPLE_RATE / rate))
    positions = np.linspace(0, samples.size - 1, length)
    return np.interp(positions, np.arange(samples.size), samples).astype(np.float32)
