"""The application. Run it with `uvicorn pronunciation.main:app`."""

import logging
from collections.abc import AsyncIterator, Callable
from contextlib import asynccontextmanager

from fastapi import FastAPI

from pronunciation.api.routes import build_router, install_error_handlers
from pronunciation.config import Settings
from pronunciation.domain.assessor import PronunciationAssessor

log = logging.getLogger(__name__)


def create_app(
    settings: Settings | None = None,
    assessor_factory: Callable[[Settings], PronunciationAssessor] | None = None,
) -> FastAPI:
    """
    `assessor_factory` builds what scores the recordings; left out, it is the real model. The model is loaded
    before the first request is accepted, so the health check passes only once the service can score.
    """
    settings = settings or Settings.from_env()

    @asynccontextmanager
    async def lifespan(app: FastAPI) -> AsyncIterator[None]:
        if assessor_factory is None:
            # imported here so that tests with a fake assessor need neither the model nor espeak-ng
            from pronunciation.bootstrap import build_assessor as factory
        else:
            factory = assessor_factory
        app.state.assessor = factory(settings)
        if settings.api_key is None:
            log.warning("PRONUNCIATION_ALLOW_ANONYMOUS is on: anyone who can reach this service can use it.")
        yield

    app = FastAPI(title="Bolo English pronunciation service", lifespan=lifespan, docs_url=None, redoc_url=None)
    install_error_handlers(app)
    app.include_router(build_router(settings))
    return app


def app() -> FastAPI:
    """The factory uvicorn calls (`--factory`), so importing this module never needs the environment."""
    logging.basicConfig(level=logging.INFO)
    return create_app()
