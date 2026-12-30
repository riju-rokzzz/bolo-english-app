"""Builds the real assessor from the settings: the one place that knows which implementations are used."""

from pronunciation.config import Settings
from pronunciation.domain.assessor import PronunciationAssessor
from pronunciation.domain.scoring import PhoneScorer
from pronunciation.infra.espeak_phonemizer import EspeakPhonemizer
from pronunciation.infra.onnx_model import OnnxWav2Vec2


def build_assessor(settings: Settings) -> PronunciationAssessor:
    return PronunciationAssessor(
        phonemizer=EspeakPhonemizer(settings.espeak_voice, settings.espeak_library, settings.espeak_data),
        model=OnnxWav2Vec2(settings.model.fetch(), settings.threads),
        scorer=PhoneScorer(settings.rules),
    )
