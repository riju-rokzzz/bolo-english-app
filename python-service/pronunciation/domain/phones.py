"""
What the service knows about sounds: which are vowels, and which other sounds count as saying a sound well.
Sounds are written as espeak-ng writes them for American English, the spelling the model was trained on.
"""

_VOWEL_START = frozenset("aeiouyæɑɒɐɔəɚɛɜɪʊʌᵻɨʉøœɯ")

#: Sounds that are a matter of accent, not a mistake: an Indian or a British way of saying the American sound
#: the dictionary gives. The confusions a learner should hear about (th/t, v/w, s/sh, z/j, f/p) are left out
#: on purpose.
ACCEPTED_VARIANTS: dict[str, frozenset[str]] = {
    # r: tapped or rolled, and dropped after a vowel
    "ɹ": frozenset({"r", "ɾ", "ɻ"}),
    "ɾ": frozenset({"t", "d", "ɹ", "r"}),
    "ɚ": frozenset({"ə", "ɜː", "ɜ", "ɐ"}),
    "ɜː": frozenset({"ɚ", "ɜ", "ə"}),
    "ɑːɹ": frozenset({"ɑː", "aː", "ɑ"}),
    "ɔːɹ": frozenset({"ɔː", "oː", "oːɹ", "ɔ"}),
    "oːɹ": frozenset({"ɔː", "oː", "ɔːɹ", "ɔ"}),
    "ɪɹ": frozenset({"iə", "ɪ", "iː"}),
    "ɛɹ": frozenset({"ɛː", "eː", "ɛ"}),
    "ʊɹ": frozenset({"ʊ", "uː", "oː"}),
    "aɪɚ": frozenset({"aɪ"}),
    # vowels that differ between accents, or that the dictionary and real speech rarely agree on
    "ɑː": frozenset({"ɔ", "ɑ", "aː", "a", "ɔː"}),
    "ɔː": frozenset({"ɔ", "oː", "ɑː"}),
    "ɔ": frozenset({"ɔː", "ɑː", "ɑ", "o"}),
    "oʊ": frozenset({"oː", "o"}),
    "eɪ": frozenset({"eː", "e"}),
    "æ": frozenset({"a"}),
    "ɛ": frozenset({"e"}),
    "ʊ": frozenset({"u", "ə"}),
    "uː": frozenset({"u", "ʉ"}),
    "iː": frozenset({"i"}),
    "i": frozenset({"iː", "ɪ"}),
    "ɪ": frozenset({"ᵻ", "i"}),
    # unstressed vowels
    "ə": frozenset({"ɐ", "ʌ", "ᵻ", "ɚ"}),
    "ɐ": frozenset({"ə", "ʌ", "a"}),
    "ʌ": frozenset({"ɐ", "ə"}),
    "ᵻ": frozenset({"ɪ", "ə", "i"}),
    "əl": frozenset({"l", "ə"}),
    # consonants made a little further back or forward in Indian English
    "t": frozenset({"ʈ", "th", "t̪"}),
    "d": frozenset({"ɖ", "d̪"}),
    "l": frozenset({"ɭ", "ɫ"}),
    "n": frozenset({"ɳ"}),
    "k": frozenset({"kh"}),
    "p": frozenset({"ph"}),
}


def is_vowel(phone: str) -> bool:
    return phone[:1] in _VOWEL_START


def accepted(phone: str) -> frozenset[str]:
    """The sounds that count as `phone`: itself and its accent variants."""
    return ACCEPTED_VARIANTS.get(phone, frozenset()) | {phone}
