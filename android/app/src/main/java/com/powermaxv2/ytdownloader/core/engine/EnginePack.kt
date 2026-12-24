package com.powermaxv2.ytdownloader.core.engine

import com.powermaxv2.ytdownloader.core.i18n.tr
import java.io.File

/**
 * The bytes of one file inside a published library: where they start in it, how many there are, their size once
 * inflated, and the SHA-256 they must have.
 */
data class PackSlice(val offset: Long, val packed: Long, val size: Long, val sha256: String)

/**
 * The two big engines, left out of the APK and fetched the first time a tool needs them (they weigh more than twice
 * all the rest). Both are files of youtubedl-android [VERSION] as published on Maven Central: only the part for the
 * phone's processor is downloaded, straight out of the library's archive, and it is refused unless its fingerprint is
 * the one written here. EnginePackTest checks this table against the library the app is built with.
 */
enum class EnginePack(
    val title: String,
    /** Artifact of the library holding the file. */
    val artifact: String,
    /** Folder youtubedl-android looks into, under "packages". */
    val folder: String,
    /** File of the library, per processor folder. */
    val file: String,
    /** Where youtubedl-android notes the size of the archive it unpacked. */
    val prefKey: String,
    val slices: Map<String, PackSlice>,
) {
    PYTHON(
        tr("moteur de téléchargement"), "library", "python", "libpython.zip.so", "pythonLibVersion",
        mapOf(
            "arm64-v8a" to PackSlice(3_062_405, 14_052_725, 14_305_904, "8952dbc4d321bc672b9579863047d204feb1e9d98304cdc035c4da11d70bf083"),
            "armeabi-v7a" to PackSlice(17_551_241, 12_571_232, 12_822_487, "d7b51d66df797aff18f205d08f1b75d4fbec0635018a2c40140882e72706ff20"),
            "x86" to PackSlice(30_518_666, 13_711_470, 13_979_299, "76bd42632a470e7dd1ce5934d8c29af1ada20ba4e4d8d0c48176ca50ebfba2aa"),
            "x86_64" to PackSlice(44_696_446, 14_046_902, 14_302_766, "064c2345cdcf85a5cdb4846233e4ecab5cfbdd83d299dbddb13ea95e9996388b"),
        ),
    ),
    FFMPEG(
        tr("moteur vidéo et son"), "ffmpeg", "ffmpeg", "libffmpeg.zip.so", "ffmpegLibVersion",
        mapOf(
            "arm64-v8a" to PackSlice(143_854, 35_438_741, 35_624_931, "c0f9fd588ad801548c777d22a45d5900eb385c3b40950b0ccd0e7ddfaf194a7a"),
            "armeabi-v7a" to PackSlice(35_794_629, 30_317_526, 30_476_956, "6261cda73568df5a4f80d7f9e330b42bb2147c1e79025fe9dc7d501d86fe3499"),
            "x86" to PackSlice(66_340_534, 34_327_004, 34_544_829, "56b55c385a7044bcabc853648df89988e46dde3788de042d028654d4b5d862db"),
            "x86_64" to PackSlice(100_894_712, 38_391_830, 38_595_503, "bef44fd9cf1e74a1f3badbc8aa6eef0d1309412d260c467e4a4b189c178a8bb6"),
        ),
    );

    val urls: List<String> get() = MIRRORS.map { "$it/io/github/junkfood02/youtubedl-android/$artifact/$VERSION/$artifact-$VERSION.aar" }

    companion object {
        const val VERSION = "0.18.1"

        /** Everything FFmpeg needs: it borrows a few libraries from Python's folder. */
        val MEDIA: List<EnginePack> = listOf(PYTHON, FFMPEG)

        /** Google's copy of Maven Central first (it takes many small requests well), then Maven Central itself. */
        private val MIRRORS = listOf(
            "https://maven-central.storage-download.googleapis.com/maven2",
            "https://repo1.maven.org/maven2",
        )

        /** The processor folder the app was installed for, from the folder of its native libraries ("…/lib/arm64"). */
        fun abiOf(nativeLibraryDir: String): String? = when (File(nativeLibraryDir).name) {
            "arm64", "arm64-v8a" -> "arm64-v8a"
            "arm", "armeabi-v7a" -> "armeabi-v7a"
            "x86" -> "x86"
            "x86_64" -> "x86_64"
            else -> null
        }
    }
}
