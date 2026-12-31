package com.noircipher.ivytv

import android.net.Uri
import java.security.cert.CertificateException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException

/** Handles links written as "http://host/stream|User-Agent=x&Referer=y". */
object StreamHeaders {
    /**
     * Headers of the channel that is playing now. Only one player ever streams at a time — the
     * spare one is built ready but never prepares — so "now" is unambiguous, and PlayerScreen
     * applies them on the main thread right before the channel's own requests go out.
     */
    @Volatile var current: Map<String, String> = emptyMap()

    /** Remembers the headers after "|" and returns the link without them. */
    fun apply(url: String): String {
        val extra = url.substringAfter('|', "")
        current = extra.split('&').mapNotNull { part ->
            val name = part.substringBefore('=', "").trim()
            val value = Uri.decode(part.substringAfter('=', "")).trim()
            // Names must be HTTP tokens (no ':' or other separators) and values printable ASCII:
            // OkHttp rejects anything else itself, so a header it would reject is skipped instead
            // of sent broken. A tab is legal in a value.
            val legal = name.isNotEmpty() && name.all(::isTokenChar) &&
                value.isNotEmpty() && value.all { it.code == 9 || it.code in 32..126 }
            if (legal) name to value else null
        }.toMap()
        return url.substringBefore('|')
    }

    /** An RFC 7230 token character: a letter, a digit, or one of !#$%&'*+-.^_`|~. */
    private fun isTokenChar(c: Char): Boolean =
        c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in "!#$%&'*+-.^_`|~"
}

/** A readable message if [error] was caused by a bad SSL certificate, otherwise null. */
fun certificateMessage(error: Throwable): String? {
    val bad = generateSequence(error) { it.cause }.take(10).any {
        it is SSLHandshakeException || it is SSLPeerUnverifiedException || it is CertificateException
    }
    return if (bad) "Secure connection failed. Check the server's certificate and the TV's date and time." else null
}
