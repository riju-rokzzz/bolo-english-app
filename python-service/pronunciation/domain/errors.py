"""What can go wrong while scoring a recording, in terms the caller can act on."""


class PronunciationError(Exception):
    """Base of every error this service raises on purpose."""


class InvalidAudio(PronunciationError):
    """The recording cannot be read, or is too short or too long to score."""


class UnscorableText(PronunciationError):
    """The text has no sounds to score (empty, or only punctuation)."""


class AlignmentError(PronunciationError):
    """The recording is too short to contain every sound of the text."""


class ContractViolation(PronunciationError):
    """A phonemizer or an acoustic model broke the contract of its port. A bug, not a caller's mistake."""
