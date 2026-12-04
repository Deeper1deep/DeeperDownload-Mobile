package com.deeper.download.core

import java.io.IOException

/** A web server answered with an error code. */
class HttpFailure(val code: Int) : IOException("HTTP $code")

/** Why a stream or file could not be read, short enough to show after the message. */
data class FailReason(val kind: Kind, val code: Int = 0) {
    enum class Kind { HTTP, NOT_PLAYLIST, NETWORK, OTHER, UNAVAILABLE, PLAYLIST_TOO_LARGE }

    companion object {
        val NOT_PLAYLIST = FailReason(Kind.NOT_PLAYLIST)

        fun of(e: Throwable): FailReason = when (e) {
            is HttpFailure -> FailReason(Kind.HTTP, e.code)
            is IOException -> FailReason(Kind.NETWORK)
            else -> FailReason(Kind.OTHER)
        }
    }
}
