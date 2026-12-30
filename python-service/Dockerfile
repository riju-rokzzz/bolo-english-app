FROM python:3.12-slim

# espeak-ng turns the text into the sounds that are expected
RUN apt-get update \
    && apt-get install -y --no-install-recommends espeak-ng \
    && rm -rf /var/lib/apt/lists/*

WORKDIR /app
ENV PYTHONUNBUFFERED=1 \
    PYTHONDONTWRITEBYTECODE=1 \
    PIP_NO_CACHE_DIR=1 \
    HF_HUB_DISABLE_TELEMETRY=1 \
    PRONUNCIATION_MODEL_DIR=/app/model

# the packages of the service; .dockerignore keeps the tests, the docs and a local model out
COPY . .
RUN pip install .

# The model goes into the image, so a start or a restart never waits for a 1.2 GB download.
# To build with the smaller model: --build-arg MODEL_FILE=onnx/model_quantized.onnx (see README.md).
ARG MODEL_FILE=onnx/model.onnx
ENV PRONUNCIATION_MODEL_FILE=${MODEL_FILE}
RUN python -m pronunciation.download

RUN useradd --system --no-create-home app
USER app

# the platform sets PORT; 10000 is Render's default
EXPOSE 10000
CMD ["sh", "-c", "exec uvicorn pronunciation.main:app --factory --host 0.0.0.0 --port ${PORT:-10000}"]
