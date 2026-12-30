"""The HTTP face of the service: one endpoint that scores a recording, one that says the service is up."""

import logging
import secrets
import threading

from fastapi import APIRouter, Depends, FastAPI, File, Form, Header, Request, UploadFile
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse

from pronunciation.api.schemas import AssessmentOut, Health
from pronunciation.config import Settings
from pronunciation.domain.assessor import PronunciationAssessor
from pronunciation.domain.errors import AlignmentError, InvalidAudio, PronunciationError, UnscorableText
from pronunciation.infra.audio import decode_wav

log = logging.getLogger(__name__)

#: how long a request waits for a free slot before it is told the service is busy
BUSY_AFTER_SECONDS = 20


class ApiError(Exception):
    def __init__(self, status: int, message: str):
        super().__init__(message)
        self.status = status
        self.message = message


def _error(status: int, message: str) -> JSONResponse:
    # the same shape the backend uses for its own errors
    return JSONResponse(status_code=status, content={"error": {"status": status, "message": message}})


def install_error_handlers(app: FastAPI) -> None:
    @app.exception_handler(ApiError)
    def api_error(_: Request, e: ApiError) -> JSONResponse:
        return _error(e.status, e.message)

    @app.exception_handler(RequestValidationError)
    def bad_request(_: Request, e: RequestValidationError) -> JSONResponse:
        return _error(422, "Send a WAV recording as 'file' and what was meant as 'text'.")

    @app.exception_handler(PronunciationError)
    def domain_error(_: Request, e: PronunciationError) -> JSONResponse:
        if isinstance(e, InvalidAudio | UnscorableText | AlignmentError):
            return _error(422, str(e))
        log.error("Scoring failed: %s", e)
        return _error(500, "The recording could not be scored.")


def build_router(settings: Settings) -> APIRouter:
    router = APIRouter()
    slots = threading.BoundedSemaphore(settings.max_concurrency)

    def authorised(x_api_key: str | None = Header(default=None)) -> None:
        if settings.api_key is None:
            return
        if x_api_key is None or not secrets.compare_digest(x_api_key.encode(), settings.api_key.encode()):
            raise ApiError(401, "Missing or wrong API key.")

    def current_assessor(request: Request) -> PronunciationAssessor:
        return request.app.state.assessor

    @router.get("/health")
    def health() -> Health:
        return Health(status="ok")

    # a plain function, not a coroutine: scoring is CPU work, so FastAPI runs it on a worker thread
    @router.post("/v1/assessments", dependencies=[Depends(authorised)])
    def assess(
        file: UploadFile = File(...),
        text: str = Form(...),
        assessor: PronunciationAssessor = Depends(current_assessor),
    ) -> AssessmentOut:
        wanted = " ".join(text.split())
        if not wanted or len(wanted) > settings.max_text_chars:
            raise ApiError(422, f"The text must be 1 to {settings.max_text_chars} characters long.")
        data = file.file.read(settings.max_upload_bytes + 1)
        if len(data) > settings.max_upload_bytes:
            raise ApiError(413, "That recording is too large.")
        samples = decode_wav(data, settings.max_audio_seconds)

        if not slots.acquire(timeout=BUSY_AFTER_SECONDS):
            raise ApiError(503, "The pronunciation service is busy. Try again in a moment.")
        try:
            return AssessmentOut.of(assessor.assess(samples, wanted))
        finally:
            slots.release()

    return router
