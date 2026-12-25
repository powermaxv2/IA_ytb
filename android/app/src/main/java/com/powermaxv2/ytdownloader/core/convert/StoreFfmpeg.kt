package com.powermaxv2.ytdownloader.core.convert

/**
 * The FFmpeg of the Google Play edition: a build under the LGPL (Bytedeco's), installed with the app. The GPL encoders of
 * the full edition, x264 and x265, are not in it, nor is libvorbis: [adapt] asks for the ones it has instead.
 */
object StoreFfmpeg {
    /** Its program, named like a library so that Android installs it (app/build.gradle.kts, playFfmpeg). */
    const val EXECUTABLE = "libgulpffmpeg.so"

    /**
     * OpenH264 at a fixed quantizer against x264 at a constant quality: this many steps more give about the same
     * picture (PSNR), in a file two to four times as heavy. The Compresseur asks for a bitrate instead (CompressPlan.video).
     */
    private const val QUALITY_STEP = 3
    private const val MAX_QUANTIZER = 51

    /** The arguments made for the full edition's FFmpeg, for this one. */
    fun adapt(args: List<String>): List<String> {
        val codec = args.indexOfFirst { it == "-c:v" }.let { args.getOrNull(it + 1).takeIf { _ -> it >= 0 } }
        val h264 = codec == "libx264" || codec == "libx265"
        val out = ArrayList<String>(args.size + 4)
        var i = 0
        while (i < args.size) {
            val name = args[i]
            val value = args.getOrNull(i + 1)
            when {
                name == "-c:v" && h264 -> out += listOf("-c:v", "libopenh264")
                name == "-preset" && h264 -> Unit
                name == "-crf" && h264 -> {
                    val step = if (codec == "libx265") 0 else QUALITY_STEP
                    val quantizer = "${(value!!.toInt() + step).coerceAtMost(MAX_QUANTIZER)}"
                    out += listOf("-rc_mode", "quality", "-b:v", "0", "-qmin", quantizer, "-qmax", quantizer)
                }
                // An Ogg file holds Opus just as well.
                name == "-c:a" && value == "libvorbis" -> out += listOf("-c:a", "libopus", "-ac", "2")
                else -> {
                    out += name
                    i++
                    continue
                }
            }
            i += 2
        }
        return out
    }
}
