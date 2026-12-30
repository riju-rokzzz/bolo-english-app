"""
Text to sounds with espeak-ng, the tool that wrote the labels the phoneme model was trained on, so the sounds
expected here are spelled exactly as the model spells what it hears.
"""

import re
import threading

from phonemizer.backend import EspeakBackend
from phonemizer.backend.espeak.wrapper import EspeakWrapper
from phonemizer.separator import Separator

from pronunciation.domain.models import WordPhones
from pronunciation.domain.ports import Phonemizer

_WORD_BREAK = "|"
_SEPARATOR = Separator(phone=" ", word=f" {_WORD_BREAK} ", syllable="")
_EDGE_PUNCTUATION = re.compile(r"^[^\w]+|[^\w]+$")


class EspeakPhonemizer(Phonemizer):
    def __init__(self, voice: str = "en-us", library: str | None = None, data_path: str | None = None):
        # only needed where espeak-ng is not installed system-wide
        if library:
            EspeakWrapper.set_library(library)
        if data_path:
            EspeakWrapper.set_data_path(data_path)
        self._backend = EspeakBackend(
            voice, preserve_punctuation=False, with_stress=False, language_switch="remove-flags"
        )
        self._lock = threading.Lock()  # espeak-ng keeps global state

    def _phonemize(self, text: str) -> list[WordPhones]:
        words = [word for word in (_EDGE_PUNCTUATION.sub("", piece) for piece in text.split()) if word]
        if not words:
            return []
        # the sentence as a whole first, so "the" and "a" get the sound they have in running speech
        spoken = self._speak([" ".join(words)])[0]
        if len(spoken) != len(words):
            # a number or an abbreviation was read out as several words: say each word alone, its sounds kept together
            spoken = [[phone for part in parts for phone in part] for parts in self._speak(words)]
        return [WordPhones(word, tuple(phones)) for word, phones in zip(words, spoken, strict=True)]

    def _speak(self, texts: list[str]) -> list[list[list[str]]]:
        """For each text, the phones of each word espeak read out."""
        with self._lock:
            lines = self._backend.phonemize(texts, separator=_SEPARATOR, strip=True)
        return [[part.split() for part in line.split(_WORD_BREAK) if part.strip()] for line in lines]
