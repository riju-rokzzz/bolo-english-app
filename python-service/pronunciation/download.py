"""`python -m pronunciation.download`: fetches the model, so an image can be built with it inside."""

import os

from pronunciation.config import Settings

if __name__ == "__main__":
    # the secret is not needed to download, and is not known while an image is built
    files = Settings.from_env({**os.environ, "PRONUNCIATION_ALLOW_ANONYMOUS": "true"}).model.fetch()
    print(f"Model ready: {files.model} ({files.model.stat().st_size // 1_000_000} MB)")
