package com.example.tviptv

import android.util.Base64

/**
 * Obfuscation layer for backup files.
 *
 * WARNING: This is NOT encryption. It is a reversible transformation whose algorithm lives in
 * this APK. Anyone who inspects the app's bytecode (or just tries a few common transforms) can
 * decode a backup file. Credentials in the backup are effectively readable by a determined
 * attacker. Do not advertise this as encryption to users.
 *
 * The file format is a magic header line followed by the encoded body. If real encryption is
 * added later (AES-GCM + a password-derived key), only encode() and decode() need to change.
 */
object BackupCodec {

    private const val MAGIC = "IVYTV_BACKUP_V1"

    // Caesar shift amount. Change freely; does not affect security.
    private const val SHIFT = 7

    /** Encodes plaintext into the file body format: MAGIC line + newline + payload. */
    fun encode(plaintext: String): String {
        val step1 = Base64.encodeToString(plaintext.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        val step2 = step1.reversed()
        val step3 = caesarShift(step2, SHIFT)
        val step4 = Base64.encodeToString(step3.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        return "$MAGIC\n$step4"
    }

    /** Reverses [encode]. Returns null if the content isn't a valid IvyTV backup. */
    fun decode(fileContents: String): String? {
        return try {
            val lines = fileContents.trim().split("\n", limit = 2)
            if (lines.size != 2 || lines[0] != MAGIC) return null

            val step3 = String(Base64.decode(lines[1], Base64.NO_WRAP), Charsets.UTF_8)
            val step2 = caesarShift(step3, -SHIFT)
            val step1 = step2.reversed()
            String(Base64.decode(step1, Base64.NO_WRAP), Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    private fun caesarShift(input: String, delta: Int): String {
        val d = ((delta % 26) + 26) % 26
        if (d == 0) return input
        return buildString(input.length) {
            for (c in input) {
                when (c) {
                    in 'a'..'z' -> append(((c - 'a' + d) % 26 + 'a'.code).toChar())
                    in 'A'..'Z' -> append(((c - 'A' + d) % 26 + 'A'.code).toChar())
                    else -> append(c)
                }
            }
        }
    }
}
