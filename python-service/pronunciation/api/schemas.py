"""The JSON this service answers with. The backend's PronunciationClient reads exactly these fields."""

from pydantic import BaseModel

from pronunciation.domain.models import Assessment


class PhoneOut(BaseModel):
    expected: str
    heard: str | None
    score: int
    ok: bool
    start: float
    end: float


class WordOut(BaseModel):
    word: str
    score: int
    ok: bool
    phones: list[PhoneOut]


class AssessmentOut(BaseModel):
    text: str
    score: int
    words: list[WordOut]

    @staticmethod
    def of(assessment: Assessment) -> "AssessmentOut":
        return AssessmentOut(
            text=assessment.text,
            score=assessment.score,
            words=[
                WordOut(word=w.word, score=w.score, ok=w.ok, phones=[PhoneOut(**vars(p)) for p in w.phones])
                for w in assessment.words
            ],
        )


class Health(BaseModel):
    status: str
