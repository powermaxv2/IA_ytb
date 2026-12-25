package com.powermaxv2.ytdownloader.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

/** Where Gulp looks for its new versions, before and after the code's repository becomes private. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class ReleaseFeedTest {
    private val releases = "powermaxv2/gulp-releases"
    private val code = "powermaxv2/IA_ytb"

    private fun release(repository: String, version: String, host: String = "github.com", abi: String = "arm64-v8a", extra: String = "") =
        """{"tag_name":"android-v$version","body":"Notes","assets":[{"name":"YT-Downloader-$version-$abi.apk","size":12,
            "digest":"sha256:AB","browser_download_url":"https://$host/$repository/releases/download/android-v$version/a.apk"}]$extra}"""

    private fun newest(vararg pages: Pair<String, String?>) = ReleaseFeed.newest(listOf("arm64-v8a")) { url ->
        pages.toMap().entries.first { url.startsWith("https://api.github.com/repos/${it.key}/") }.value ?: throw IOException("404")
    }

    @Test
    fun `the repository of the APKs comes first`() {
        val found = newest(releases to "[${release(releases, "1.20.0")},${release(releases, "1.21.0")}]", code to "[${release(code, "1.19.0")}]")
        assertEquals("1.21.0", found?.version)
        assertEquals("ab", found?.sha256)
    }

    @Test
    fun `the code's repository serves until something is published in the other`() {
        assertEquals("1.20.0", newest(releases to null, code to "[${release(code, "1.20.0")}]")?.version)
        assertEquals("1.20.0", newest(releases to "[]", code to "[${release(code, "1.20.0")}]")?.version)
    }

    @Test
    fun `a private code repository changes nothing`() {
        assertEquals("1.20.0", newest(releases to "[${release(releases, "1.20.0")}]", code to null)?.version)
        assertNull(newest(releases to "[]", code to null))
    }

    @Test
    fun `no answer at all is an error, not an up to date app`() {
        assertThrows(IOException::class.java) { newest(releases to null, code to null) }
    }

    @Test
    fun `drafts, pre-releases, other tags and files from elsewhere are left out`() {
        val page = listOf(
            release(releases, "9.0.0", extra = ""","draft":true"""),
            release(releases, "8.0.0", extra = ""","prerelease":true"""),
            release(code, "7.0.0"),
            release(releases, "6.0.0", host = "example.com"),
            release(releases, "5.0.0", abi = "x86"),
            release(releases, "4.0.0").replace("android-v4.0.0\",\"body", "v4.0.0\",\"body"),
            release(releases, "1.20.0", abi = "universal"),
        )
        assertEquals("1.20.0", newest(releases to page.toString(), code to null)?.version)
    }
}
