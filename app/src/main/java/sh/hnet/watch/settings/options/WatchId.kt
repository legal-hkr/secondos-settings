package sh.hnet.watch.settings.options

import java.security.MessageDigest

/**
 * Which watch this is, for what a phone keeps for one watch and not for another – the backup of its settings
 * (bridge LOGIKA-5, owner's D87): a digest of the serial number. The same for this watch whatever is reset or paired
 * again; the number itself stays on the watch, and the digest doesn't give it back. Null for a watch that doesn't
 * say its number.
 */
internal fun watchId(serial: String?): String? {
    val number = serial?.trim()?.takeIf { it.isNotEmpty() && !it.equals(UNKNOWN, ignoreCase = true) } ?: return null
    val digest = MessageDigest.getInstance("SHA-256").digest((DOMAIN + number).toByteArray())
    return digest.take(ID_BYTES).joinToString("") { "%02x".format(it) }
}

/** What Android says for a serial number it doesn't have (`Build.UNKNOWN`). */
private const val UNKNOWN = "unknown"

/** Said before the number: a digest for this purpose alone, not the one another use of the same number would make. */
private const val DOMAIN = "sh.hnet.secondos.watch:"

/** Sixteen characters: far more than tells a person's watches apart, short enough for a file's name. */
private const val ID_BYTES = 8
