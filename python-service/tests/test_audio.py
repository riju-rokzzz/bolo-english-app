import pytest

from pronunciation.domain.errors import InvalidAudio
from pronunciation.infra.audio import decode_wav
from tests.fakes import wav_bytes


def test_a_16_khz_mono_recording_is_read_as_it_is():
    samples = decode_wav(wav_bytes(seconds=1.0), max_seconds=20)
    assert samples.dtype.name == "float32" and samples.shape == (16000,)
    assert 0.2 < abs(samples).max() < 0.3


def test_stereo_and_other_rates_become_16_khz_mono():
    assert decode_wav(wav_bytes(seconds=1.0, rate=48000, channels=2), max_seconds=20).shape == (16000,)
    assert decode_wav(wav_bytes(seconds=0.5, rate=8000), max_seconds=20).shape == (8000,)


@pytest.mark.parametrize(
    "data, reason",
    [
        (b"not a wav file at all", "not a WAV"),
        (wav_bytes(seconds=0.05), "too short"),
        (wav_bytes(seconds=3.0), "too long"),
    ],
)
def test_what_cannot_be_scored_is_refused_with_the_reason(data: bytes, reason: str):
    with pytest.raises(InvalidAudio, match=reason):
        decode_wav(data, max_seconds=2)
