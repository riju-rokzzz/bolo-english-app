"""Where the phoneme model's files come from: the Hugging Face hub, kept in a local folder after the first use."""

from dataclasses import dataclass
from pathlib import Path

from huggingface_hub import hf_hub_download

VOCAB_FILE = "vocab.json"


@dataclass(frozen=True)
class ModelFiles:
    model: Path
    vocab: Path


@dataclass(frozen=True)
class ModelSource:
    repo: str
    revision: str
    file: str
    directory: Path

    def fetch(self) -> ModelFiles:
        """The model's files on disk, downloaded when they are not there yet."""
        return ModelFiles(model=self._file(self.file), vocab=self._file(VOCAB_FILE))

    def _file(self, name: str) -> Path:
        local = self.directory / name
        if local.is_file():
            return local
        return Path(hf_hub_download(self.repo, name, revision=self.revision, local_dir=self.directory))
