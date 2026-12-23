package com.powermaxv2.ytdownloader.core.speed

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri

/** What [SpeedPlan.args] needs to know of a video. Shared by the Vitesse vidéo and the Recettes. */
object SpeedProbe {
    /** Frame rate of the video track and sample rate of the sound track, when the container says (else null). */
    fun tracks(context: Context, uri: Uri): Pair<Double?, Int?> {
        val extractor = MediaExtractor()
        var fps: Double? = null
        var rate: Int? = null
        try {
            extractor.setDataSource(context, uri, null)
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/") && fps == null && format.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                    fps = runCatching { format.getInteger(MediaFormat.KEY_FRAME_RATE).toDouble() }
                        .recoverCatching { format.getFloat(MediaFormat.KEY_FRAME_RATE).toDouble() }
                        .getOrNull()
                }
                if (mime.startsWith("audio/") && rate == null && format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                    rate = runCatching { format.getInteger(MediaFormat.KEY_SAMPLE_RATE) }.getOrNull()
                }
            }
        } catch (e: Exception) {
            // Unknown: the plan falls back to 30 fps and 48 kHz.
        } finally {
            runCatching { extractor.release() }
        }
        return fps to rate
    }
}
