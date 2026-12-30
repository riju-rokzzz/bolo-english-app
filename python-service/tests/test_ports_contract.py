"""
The contracts of the two ports. `check_*` are the contract itself: every implementation must pass them, the
fakes here and the real ones in test_real_model.py. The rest proves that the ports refuse an implementation
that breaks its contract.
"""

import numpy as np
import pytest

from pronunciation.domain.errors import ContractViolation
from pronunciation.domain.models import Emissions, WordPhones
from pronunciation.domain.ports import SAMPLE_RATE, AcousticModel, Phonemizer
from tests.fakes import LABELS, SILENCE, FakeModel, FakePhonemizer


def check_phonemizer_contract(phonemizer: Phonemizer, text: str, words: int) -> None:
    result = phonemizer.phonemize(text)
    assert len(result) == words
    assert all(word.word and all(phone.strip() == phone and phone for phone in word.phones) for word in result)
    assert phonemizer.phonemize(text) == result  # the same text always gives the same sounds
    assert phonemizer.phonemize("") == []


def check_acoustic_model_contract(model: AcousticModel, samples: np.ndarray) -> None:
    emissions = model.emissions(samples)
    frames, labels = emissions.log_probs.shape
    assert labels == len(emissions.labels) and 0 <= emissions.blank < labels
    assert frames == pytest.approx(samples.size / SAMPLE_RATE / emissions.frame_seconds, abs=2)
    assert np.allclose(np.exp(emissions.log_probs).sum(axis=1), 1.0, atol=1e-3)
    assert len(set(emissions.labels)) == labels  # every label names one sound


def test_the_fakes_keep_the_contracts():
    check_phonemizer_contract(FakePhonemizer({"think": ("θ", "ɪ", "ŋ", "k")}), "think it", words=2)
    # 1 s of audio at 20 ms a frame is 50 frames: script as many sounds as fill them
    check_acoustic_model_contract(FakeModel(["t"] * 12), SILENCE)


class _Model(AcousticModel):
    def __init__(self, emissions: Emissions):
        self._out = emissions

    def _emissions(self, samples: np.ndarray) -> Emissions:
        return self._out


def _emissions(**changes) -> Emissions:
    values = {
        "log_probs": np.log(np.full((4, len(LABELS)), 1 / len(LABELS))),
        "labels": LABELS,
        "blank": 0,
        "frame_seconds": 0.02,
    }
    return Emissions(**{**values, **changes})


@pytest.mark.parametrize(
    "broken",
    [
        _emissions(log_probs=np.zeros((4, len(LABELS)))),  # probabilities that do not add up to 1
        _emissions(log_probs=np.log(np.full((4, 3), 1 / 3))),  # fewer columns than labels
        _emissions(log_probs=np.zeros((0, len(LABELS)))),  # no frames
        _emissions(blank=len(LABELS)),
        _emissions(frame_seconds=0),
    ],
)
def test_a_model_that_breaks_its_contract_is_refused(broken: Emissions):
    with pytest.raises(ContractViolation):
        _Model(broken).emissions(SILENCE)


@pytest.mark.parametrize(
    "samples", [np.zeros((2, 100), dtype=np.float32), np.zeros(0, dtype=np.float32), np.zeros(100, dtype=np.int16)]
)
def test_a_model_is_not_asked_to_listen_to_something_that_is_not_a_recording(samples: np.ndarray):
    with pytest.raises(ContractViolation):
        _Model(_emissions()).emissions(samples)


@pytest.mark.parametrize("word", [WordPhones("", ("t",)), WordPhones("it", ("ɪ", "")), WordPhones("it", (" t",))])
def test_a_phonemizer_that_breaks_its_contract_is_refused(word: WordPhones):
    class Broken(Phonemizer):
        def _phonemize(self, text: str) -> list[WordPhones]:
            return [word]

    with pytest.raises(ContractViolation):
        Broken().phonemize("it")
