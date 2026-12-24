package com.powermaxv2.ytdownloader.core.entry

import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.core.qr.QrCodec
import com.powermaxv2.ytdownloader.core.qr.QrDraft
import com.powermaxv2.ytdownloader.core.qr.QrKind
import com.powermaxv2.ytdownloader.core.qr.QrPayload

/** A text selected in another app, made safe to take in. Pure Kotlin. */
object SelectedText {
    /** Longest text taken from another app; each tool then keeps what it can hold. */
    const val MAX_CHARS = 100_000

    /** Bytes a QR code holds at its largest, at the correction level of QrCodec's long codes (2 331, less its header). */
    private const val QR_BYTES = 2_300

    /** Longest address the QR tool's link field takes; a longer one goes in as a text (a scan opens it all the same). */
    private const val QR_LINK_CHARS = 300

    /** [raw] as plain text of at most [MAX_CHARS] characters; null when there is nothing to read in it. */
    fun of(raw: CharSequence?): String? = raw?.let { cut(it, MAX_CHARS) }?.takeIf { it.isNotBlank() }

    /** The first [max] characters of [text], never half an emoji. */
    fun cut(text: CharSequence, max: Int): String {
        if (text.length <= max) return text.toString()
        val end = if (max > 0 && Character.isHighSurrogate(text[max - 1]) && Character.isLowSurrogate(text[max])) max - 1 else max
        return text.subSequence(0, end).toString()
    }

    /** What of [text] fits in a QR code: [QrCodec.MAX_CHARS] characters, fewer in the scripts that weigh more. */
    fun forQr(text: String): String {
        val clean = cut(text.trim(), QrCodec.MAX_CHARS)
        var bytes = 0
        var i = 0
        while (i < clean.length) {
            val code = Character.codePointAt(clean, i)
            bytes += when {
                code < 0x80 -> 1
                code < 0x800 -> 2
                code < 0x10000 -> 3
                else -> 4
            }
            if (bytes > QR_BYTES) return clean.substring(0, i)
            i += Character.charCount(code)
        }
        return clean
    }

    /** The QR tool's form filled with [text]: the link field for a web address, the text field otherwise. */
    fun qrDraft(text: String): QrDraft {
        val fitting = forQr(text)
        val link = (QrPayload.parse(fitting) as? QrPayload.Link)?.url
        return if (link != null && link.length <= QR_LINK_CHARS) {
            QrDraft(kind = QrKind.LINK, link = link)
        } else {
            QrDraft(kind = QrKind.TEXT, text = fitting)
        }
    }

    /** The line a tool shows when it could only keep the first [kept] characters. */
    fun cutNote(kept: Int, why: String): String = tr("Texte coupé : {0} Seuls les {1} premiers caractères sont là.", why, grouped(kept))

    /** 20000 → "20 000". */
    fun grouped(n: Int): String = n.toString().reversed().chunked(3).joinToString("\u00A0").reversed()
}
