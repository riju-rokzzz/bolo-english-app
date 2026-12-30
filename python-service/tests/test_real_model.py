"""
The real phoneme model and espeak-ng, end to end. Skipped unless PRONUNCIATION_TEST_MODEL_DIR points at a folder
holding the model (`python -m pronunciation.download` fills ./model). The recordings in tests/data are a synthetic
voice saying "think" and "tink".
"""

import os
from pathlib import Path

import pytest

from pronunciation.config import Settings
from pronunciation.infra.audio import decode_wav
from tests.test_ports_contract import check_acoustic_model_contract, check_phonemizer_contract

MODEL_DIR = os.environ.get("PRONUNCIATION_TEST_MODEL_DIR")
DATA = Path(__file__).parent / "data"

pytestmark = [pytest.mark.model, pytest.mark.skipif(not MODEL_DIR, reason="PRONUNCIATION_TEST_MODEL_DIR is not set")]


@pytest.fixture(scope="module")
def settings() -> Settings:
    return Settings.from_env(
        {**os.environ, "PRONUNCIATION_ALLOW_ANONYMOUS": "true", "PRONUNCIATION_MODEL_DIR": MODEL_DIR}
    )


@pytest.fixture(scope="module")
def assessor(settings: Settings):
    from pronunciation.bootstrap import build_assessor

    return build_assessor(settings)


def recording(name: str):
    return decode_wav((DATA / name).read_bytes(), max_seconds=20)


def test_the_real_implementations_keep_the_contracts(assessor):
    check_phonemizer_contract(assessor._phonemizer, "Dr. Smith has 25 well-known books.", words=6)
    check_acoustic_model_contract(assessor._model, recording("think.wav"))


def test_every_sound_espeak_writes_for_english_is_a_label_of_the_model(assessor):
    labels = set(assessor._model.labels)
    text = (
        "The quick brown fox jumps over the lazy dog while my usual pleasure is a thin measure of joy and church music"
    )
    unknown = {p for word in assessor._phonemizer.phonemize(text) for p in word.phones if p not in labels}
    assert unknown == set()


def test_a_word_said_well_passes_and_a_wrong_th_is_caught(assessor):
    good = assessor.assess(recording("think.wav"), "think")
    assert good.words[0].ok and good.score >= 85

    bad = assessor.assess(recording("tink.wav"), "think")
    th = bad.words[0].phones[0]
    assert (th.expected, th.heard, th.ok) == ("θ", "t", False)
    assert bad.score < good.score
