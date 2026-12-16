"""Exceptions for the Honda K-Line stack.

SPDX-License-Identifier: GPL-3.0-or-later
"""


class KLineError(Exception):
    """Base class for K-Line communication errors."""


class KLineTimeout(KLineError):
    """No (or partial) response within the allowed time."""


class ChecksumError(KLineError):
    """Response frame failed checksum validation."""


class ProtocolError(KLineError):
    """Unexpected frame content (wrong type, length, sequence)."""


class MaxRetriesError(KLineError):
    """Request exhausted all retry attempts without a valid response."""


class NotInitializedError(KLineError):
    """ECU session requested before a successful wake/init."""
