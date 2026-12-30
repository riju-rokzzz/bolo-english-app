"""The wav2vec2 phoneme recogniser, run with ONNX Runtime on the CPU."""

import json

import numpy as np
import onnxruntime as ort

from pronunciation.domain.models import Emissions
from pronunciation.domain.ports import SAMPLE_RATE, AcousticModel
from pronunciation.infra.model_store import ModelFiles

BLANK_LABEL = "<pad>"
#: wav2vec2 turns every 320 samples into one frame
FRAME_SECONDS = 320 / SAMPLE_RATE


class OnnxWav2Vec2(AcousticModel):
    def __init__(self, files: ModelFiles, threads: int):
        vocab: dict[str, int] = json.loads(files.vocab.read_text(encoding="utf-8"))
        labels = [""] * len(vocab)
        for label, index in vocab.items():
            labels[index] = label
        self._labels = tuple(labels)
        self._blank = vocab[BLANK_LABEL]

        options = ort.SessionOptions()
        options.intra_op_num_threads = threads
        options.inter_op_num_threads = 1
        # without the arena the memory a long recording needs is given back afterwards, and not kept and grown:
        # measured with the full model, a steady 1.5 GB at most instead of 1.9 GB and rising, at the same speed
        options.enable_cpu_mem_arena = False
        options.enable_mem_pattern = False
        self._session = ort.InferenceSession(str(files.model), options, providers=["CPUExecutionProvider"])
        self._inputs = [node.name for node in self._session.get_inputs()]

    @property
    def labels(self) -> tuple[str, ...]:
        return self._labels

    def _emissions(self, samples: np.ndarray) -> Emissions:
        # the model was trained on recordings scaled to zero mean and unit variance
        values = samples.astype(np.float32)
        values = (values - values.mean()) / np.sqrt(values.var() + 1e-7)
        feeds = {"input_values": values[np.newaxis, :]}
        if "attention_mask" in self._inputs:
            feeds["attention_mask"] = np.ones((1, values.size), dtype=np.int64)
        logits = self._session.run(None, feeds)[0][0].astype(np.float64)
        logits -= logits.max(axis=1, keepdims=True)
        log_probs = logits - np.log(np.exp(logits).sum(axis=1, keepdims=True))
        return Emissions(log_probs=log_probs, labels=self._labels, blank=self._blank, frame_seconds=FRAME_SECONDS)
