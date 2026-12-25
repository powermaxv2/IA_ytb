package com.powermaxv2.ytdownloader.core

import com.powermaxv2.ytdownloader.BuildConfig

/**
 * The two editions of Gulp, made from the same code: the full one (GitHub releases) and the Google Play one (build type
 * "play", android/PLAY_STORE.md). Google Play refuses the downloader and the YouTube player, apps that update themselves,
 * programs downloaded after the installation, and the reading of the whole gallery.
 *
 * [STORE] is a constant: what sits behind it is cut out of the other edition when it is built, and
 * ci/check-play-edition.sh makes sure that nothing of it is left.
 */
object Edition {
    /** True in the Google Play edition. */
    const val STORE = BuildConfig.STORE
}
