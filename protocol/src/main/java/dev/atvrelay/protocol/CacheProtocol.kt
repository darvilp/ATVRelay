package dev.atvrelay.protocol

// These zero-body requests use only the pinned connection and existing per-item bearer.
// The receiver cannot supply a URL, headers, filename, or storage limit.
const val CACHE_BEGIN = "/cache/prepare"
const val CACHE_FINISH = "/cache/finish"
const val CACHE_CANCEL = "/cache/cancel"
val cacheCommands = setOf(CACHE_BEGIN, CACHE_FINISH, CACHE_CANCEL)

fun validCachePath(value: String) =
    Regex("""/media/[a-f0-9]{8}-(?:[a-f0-9]{4}-){3}[a-f0-9]{12}/(?:video\.mp4|index\.m3u8)""").matches(value)
