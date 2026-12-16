package pl.hvfr.hondadtool.core

/** K-Line exception hierarchy (port of core/exceptions.py). */
open class KLineError(message: String) : Exception(message)
class KLineTimeout(message: String) : KLineError(message)
class ChecksumError(message: String) : KLineError(message)
class ProtocolError(message: String) : KLineError(message)
class MaxRetriesError(message: String) : KLineError(message)
