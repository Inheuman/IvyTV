package com.noircipher.ivytv

import android.net.Uri
import java.security.cert.CertificateException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException

/** Handles links written as "http://host/stream|User-Agent=x&Referer=y". */
object StreamHeaders {
    /** Headers of the channel that is playing now. */
    @Volatile var current: Map<String, String> = emptyMap()

    /** Remembers the headers after "|" and returns the link without them. */
    fun apply(url: String): String {
        val extra = url.substringAfter('|', "")
        current = extra.split('&').mapNotNull { part ->
            val name = part.substringBefore('=', "").trim()
            val value = Uri.decode(part.substringAfter('=', "")).trim()
            // Skip anything that is not legal in an HTTP header, which would crash the request.
            val legal = name.isNotEmpty() && name.all { it.code in 33..126 } &&
                value.isNotEmpty() && value.all { it.code in 32..126 }
            if (legal) name to value else null
        }.toMap()
        return url.substringBefore('|')
    }
}

/** A readable message if [error] was caused by a bad SSL certificate, otherwise null. */
fun certificateMessage(error: Throwable): String? {
    val bad = generateSequence(error) { it.cause }.take(10).any {
        it is SSLHandshakeException || it is SSLPeerUnverifiedException || it is CertificateException
    }
    return if (bad) "Secure connection failed. Check the server's certificate and the TV's date and time." else null
}
