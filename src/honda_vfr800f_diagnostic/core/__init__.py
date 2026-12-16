"""Core of Honda VFR800F RC79 Diagnostic Tool.

SPDX-License-Identifier: GPL-3.0-or-later
"""

from .exceptions import (
    ChecksumError,
    KLineError,
    KLineTimeout,
    MaxRetriesError,
    NotInitializedError,
    ProtocolError,
)
from .frames import build_request, checksum_honda, validate_frame
from .link import KLineLink, RequestResult

__all__ = [
    "ChecksumError",
    "KLineError",
    "KLineTimeout",
    "MaxRetriesError",
    "NotInitializedError",
    "ProtocolError",
    "KLineLink",
    "RequestResult",
    "build_request",
    "checksum_honda",
    "validate_frame",
]
