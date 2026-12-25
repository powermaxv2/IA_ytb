package com.powermaxv2.ytdownloader.core.convert

import com.powermaxv2.ytdownloader.core.compress.AudioPlan
import com.powermaxv2.ytdownloader.core.compress.CompressPlan
import com.powermaxv2.ytdownloader.core.compress.VideoPlan
import com.powermaxv2.ytdownloader.core.gif.GifCrop
import com.powermaxv2.ytdownloader.core.gif.GifGeometry
import com.powermaxv2.ytdownloader.core.gif.GifPlan
import com.powermaxv2.ytdownloader.core.gif.GifRange
import com.powermaxv2.ytdownloader.core.gif.GifSettings
import com.powermaxv2.ytdownloader.core.rewind.RewindPlan
import com.powermaxv2.ytdownloader.core.ringtone.RingRange
import com.powermaxv2.ytdownloader.core.ringtone.RingtoneFade
import com.powermaxv2.ytdownloader.core.ringtone.RingtonePlan
import com.powermaxv2.ytdownloader.core.slideshow.Slide
import com.powermaxv2.ytdownloader.core.slideshow.SlideFormat
import com.powermaxv2.ytdownloader.core.slideshow.SlidePlan
import com.powermaxv2.ytdownloader.core.slideshow.SlideTransition
import com.powermaxv2.ytdownloader.core.speed.SpeedPlan
import com.powermaxv2.ytdownloader.core.speed.SpeedSound
import com.powermaxv2.ytdownloader.core.trim.TrimOutput
import com.powermaxv2.ytdownloader.core.trim.TrimPlan
import com.powermaxv2.ytdownloader.core.trim.TrimRange
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile

class StoreFfmpegTest {
    private fun adapt(vararg args: String) = StoreFfmpeg.adapt(args.toList())

    @Test fun x264BecomesOpenH264() {
        assertEquals(
            listOf("-i", "a", "-c:v", "libopenh264", "-rc_mode", "quality", "-b:v", "0", "-qmin", "23", "-qmax", "23", "-pix_fmt", "yuv420p", "o.mp4"),
            adapt("-i", "a", "-c:v", "libx264", "-preset", "veryfast", "-crf", "20", "-pix_fmt", "yuv420p", "o.mp4"),
        )
        assertEquals(
            listOf("-c:v", "libopenh264", "-b:v", "900k", "-maxrate", "1170k", "-bufsize", "1800k"),
            adapt("-c:v", "libx264", "-preset", "veryfast", "-b:v", "900k", "-maxrate", "1170k", "-bufsize", "1800k"),
        )
        assertTrue(adapt("-c:v", "libx264", "-crf", "51").containsAll(listOf("-qmax", "51")))
    }

    @Test fun theOtherEncodersKeepTheirSettings() {
        val vp9 = listOf("-c:v", "libvpx-vp9", "-crf", "33", "-b:v", "0", "-c:a", "libopus")
        assertEquals(vp9, StoreFfmpeg.adapt(vp9))
        assertEquals(listOf("-c:v", "copy"), adapt("-c:v", "copy"))
        assertEquals(listOf("-c:a", "libopus", "-ac", "2", "-b:a", "192k"), adapt("-c:a", "libvorbis", "-b:a", "192k"))
        // A file name is not an option.
        assertEquals(listOf("-i", "/w/-crf", "-metadata", "title=-preset"), adapt("-i", "/w/-crf", "-metadata", "title=-preset"))
    }

    /** Every command line of the tools, run for real by the same FFmpeg, built for the computer of the tests. */
    @Test fun theToolsWorkWithIt() {
        assumeTrue("Linux x86_64 only", ffmpeg != null)
        val root = work.path
        val clip = "$root/clip.mp4"
        run(listOf("-y", "-f", "lavfi", "-i", "testsrc2=s=642x362:r=25:d=2", "-f", "lavfi", "-i", "sine=d=2", "-c:v", "libopenh264", "-pix_fmt", "yuv420p", "-c:a", "aac", clip))
        val frames = File(work, "frames").apply { mkdirs() }.path
        run(listOf("-y", "-f", "lavfi", "-i", "testsrc2=s=720x1280:r=30:d=0.5", "-pix_fmt", "yuvj420p", "-start_number", "0", "$frames/f%05d.jpg"))
        val out = { name: String -> "$root/$name" }

        for (target in listOf(Target.MP4, Target.MOV, Target.MKV, Target.WEBM, Target.AVI, Target.GIF, Target.MP3, Target.M4A, Target.OPUS, Target.OGG, Target.FLAC, Target.WAV)) {
            for (quality in listOf(Quality.HIGH, Quality.LIGHT)) {
                made(FfmpegArgs.build(root, clip, out("c-$quality.${target.ext}"), target, ConvertOptions(quality = quality, audioBitrate = AudioBitrate.entries.last())))
            }
        }
        for (target in listOf(Target.BMP, Target.TIFF)) made(FfmpegArgs.build(root, "$frames/f00001.jpg", out("i.${target.ext}"), target, ConvertOptions()))
        made(CompressPlan.videoArgs(root, clip, out("light.mp4"), VideoPlan(28, null, 240, 96)))
        made(CompressPlan.videoArgs(root, clip, out("goal.mp4"), VideoPlan(null, 400, null, 96)))
        made(CompressPlan.audioArgs(root, clip, out("light.mp3"), AudioPlan(96, "mp3")))
        for (kind in TrimOutput.entries) for (exact in listOf(true, false)) {
            made(TrimPlan.args(root, clip, out("t-$kind-$exact.${TrimPlan.outputExt(kind, "mp4", true, exact)}"), TrimRange(200, 1_400), kind, "mp4", true, exact))
        }
        for (sound in SpeedSound.entries) made(SpeedPlan.args(root, clip, out("s-$sound.mp4"), 2.0, sound, true, 25.0, 44_100))
        for (transition in SlideTransition.entries) {
            val photos = listOf("$frames/f00001.jpg", "$frames/f00009.jpg")
            made(SlidePlan.args(root, photos, photos.mapIndexed { i, f -> Slide(i.toLong(), f, 1_500) }, "$root/c-HIGH.mp3", out("d-$transition.mp4"), SlideFormat.SQUARE, transition))
        }
        made(RewindPlan.args(root, frames, out("rewind.mp4")))
        for (louder in listOf(true, false)) made(RingtonePlan.args(root, clip, out("r-$louder.mp3"), RingRange(0, 1_500), RingtoneFade.SOFT, louder, "Son"))
        made(GifPlan.videoArgs(root, clip, null, out("g.gif"), GifRange(0, 1_000), GifGeometry(GifCrop(0, 0, 640, 360), 320, 180), GifSettings()))
    }

    /** Runs [args] as the Google Play edition does, then reads the whole file it wrote. */
    private fun made(args: List<String>) {
        val file = File(args.last())
        run(StoreFfmpeg.adapt(args))
        assertTrue("$file is empty", file.length() > 0)
        run(listOf("-v", "error", "-xerror", "-i", file.path, "-f", "null", "-"))
    }

    private fun run(args: List<String>) {
        val program = ffmpeg!!
        val log = File(work, "log.txt")
        val process = ProcessBuilder(listOf(program.path) + args).redirectErrorStream(true).redirectOutput(log)
            .apply { environment()["LD_LIBRARY_PATH"] = program.parent }.start()
        process.outputStream.close()
        assertTrue("FFmpeg is stuck: $args", process.waitFor(120, TimeUnit.SECONDS))
        assertEquals("$args\n${log.readText().takeLast(1_500)}", 0, process.exitValue())
    }

    companion object {
        private lateinit var work: File
        private var ffmpeg: File? = null

        /** Takes the program and its libraries out of the archive (app/build.gradle.kts, playFfmpegForTests). */
        @BeforeClass @JvmStatic fun unpack() {
            work = Files.createTempDirectory("gulp-ffmpeg").toFile()
            val archive = System.getProperty("gulp.ffmpeg")?.let(::File)?.takeIf { it.isFile } ?: return
            if (System.getProperty("os.name") != "Linux" || System.getProperty("os.arch") != "amd64") return
            val bin = File(work, "bin").apply { mkdirs() }
            ZipFile(archive).use { zip ->
                zip.entries().asSequence().filter { !it.isDirectory && it.name.startsWith("org/bytedeco/ffmpeg/linux-x86_64/") }.forEach { entry ->
                    val name = entry.name.substringAfterLast('/')
                    if (!name.startsWith("libjni")) zip.getInputStream(entry).use { from -> File(bin, name).outputStream().use(from::copyTo) }
                }
            }
            ffmpeg = File(bin, "ffmpeg").apply { setExecutable(true) }
        }

        @AfterClass @JvmStatic fun clean() {
            work.deleteRecursively()
        }
    }
}
