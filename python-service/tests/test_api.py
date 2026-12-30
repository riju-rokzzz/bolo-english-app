import pytest
from fastapi.testclient import TestClient

from pronunciation.config import Settings
from pronunciation.domain.assessor import PronunciationAssessor
from pronunciation.domain.scoring import PhoneScorer
from pronunciation.main import create_app
from tests.fakes import FakeModel, FakePhonemizer, wav_bytes

KEY = {"X-Api-Key": "secret"}


def client(env: dict[str, str] | None = None) -> TestClient:
    settings = Settings.from_env({"PRONUNCIATION_API_KEY": "secret", **(env or {})})

    def fake(settings: Settings) -> PronunciationAssessor:
        return PronunciationAssessor(
            FakePhonemizer({"think": ("θ", "ɪ", "ŋ", "k")}),
            FakeModel(["t", "ɪ", "ŋ", "k"]),
            PhoneScorer(settings.rules),
        )

    return TestClient(create_app(settings, fake))


def post(api: TestClient, text: str = "think", audio: bytes | None = None, headers: dict | None = KEY):
    return api.post(
        "/v1/assessments",
        data={"text": text},
        files={"file": ("speech.wav", audio or wav_bytes(), "audio/wav")},
        headers=headers,
    )


def test_a_recording_comes_back_scored_word_by_word_and_sound_by_sound():
    with client() as api:
        body = post(api, text="  think ").json()
    assert body["text"] == "think" and body["score"] == 75
    assert body["words"][0]["ok"] is False
    assert body["words"][0]["phones"][0] == {
        "expected": "θ",
        "heard": "t",
        "score": 0,
        "ok": False,
        "start": 0.06,
        "end": 0.08,
    }


def test_only_the_backend_may_call_it():
    with client() as api:
        assert post(api, headers=None).status_code == 401
        assert post(api, headers={"X-Api-Key": "wrong"}).json() == {
            "error": {"status": 401, "message": "Missing or wrong API key."}
        }
        assert api.get("/health").json() == {"status": "ok"}  # the platform's health check carries no key


def test_it_does_not_start_without_a_secret_unless_told_to():
    with pytest.raises(RuntimeError, match="PRONUNCIATION_API_KEY"):
        Settings.from_env({})
    assert Settings.from_env({"PRONUNCIATION_ALLOW_ANONYMOUS": "true"}).api_key is None


@pytest.mark.parametrize(
    "text, audio, status, message",
    [
        ("think", b"not audio", 422, "not a WAV"),
        ("think", wav_bytes(seconds=0.05), 422, "too short"),
        ("???", None, 422, "nothing to say"),
        ("   ", None, 422, "1 to 300 characters"),
        ("think " * 60, None, 422, "1 to 300 characters"),
        ("think", wav_bytes(seconds=25, rate=48000, channels=2), 413, "too large"),
    ],
)
def test_what_cannot_be_scored_is_refused_with_a_reason(text: str, audio: bytes | None, status: int, message: str):
    with client() as api:
        response = post(api, text=text, audio=audio)
    assert response.status_code == status
    assert message in response.json()["error"]["message"]


def test_a_request_without_the_recording_gets_the_same_error_shape():
    with client() as api:
        response = api.post("/v1/assessments", data={"text": "think"}, headers=KEY)
    assert response.status_code == 422 and response.json()["error"]["status"] == 422
