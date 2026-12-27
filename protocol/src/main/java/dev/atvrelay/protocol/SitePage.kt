package dev.atvrelay.protocol

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Only a public HTTPS website may be handed to the TV's site player.
 * This syntax check is also used on the UI thread. Check DNS off-thread.
 */
fun sitePage(value: String): HttpUrl? {
    if (value.length !in 1..8192 || !value.startsWith("https://", ignoreCase = true) ||
        value.any { it.isWhitespace() || it.isISOControl() || it == '\\' } ||
        '@' in value.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#')) return null
    return value.toHttpUrlOrNull()?.takeIf { url ->
        val host = url.host
        url.isHttps && url.port == 443 && url.username.isEmpty() && url.password.isEmpty() &&
            '.' in host && host.split('.').all { it.isNotEmpty() } &&
            host.substringAfterLast('.').first().isLetter() &&
            listOf("localhost", "local", "internal", "home.arpa", "lan", "localdomain", "home")
                .none { host == it || host.endsWith(".$it") }
    }
}
