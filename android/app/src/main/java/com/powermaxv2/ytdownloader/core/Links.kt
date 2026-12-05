package com.powermaxv2.ytdownloader.core

import uniffi.gulp_core.FfiPlatform
import uniffi.gulp_core.linksExtract
import uniffi.gulp_core.linksNormalize
import uniffi.gulp_core.linksPlatform

enum class Platform(val label: String) {
    YOUTUBE("YouTube"),
    INSTAGRAM("Instagram"),
    TWITTER("X"),
    TIKTOK("TikTok"),
    SNAPCHAT("Snapchat"),
    FACEBOOK("Facebook"),
    BEREAL("BeReal"),
    OTHER("Lien"),
}

object Links {
    /** First http(s) link found in a shared or pasted text ("Regarde ça : https://youtu.be/…"). */
    fun extract(text: String?): String? = linksExtract(text)

    /** Returns a clean https:// link, or null if the text contains no usable web link. */
    fun normalize(input: String): String? = linksNormalize(input)

    fun platform(url: String?): Platform = when (linksPlatform(url)) {
        FfiPlatform.YOU_TUBE -> Platform.YOUTUBE
        FfiPlatform.INSTAGRAM -> Platform.INSTAGRAM
        FfiPlatform.TWITTER -> Platform.TWITTER
        FfiPlatform.TIK_TOK -> Platform.TIKTOK
        FfiPlatform.SNAPCHAT -> Platform.SNAPCHAT
        FfiPlatform.FACEBOOK -> Platform.FACEBOOK
        FfiPlatform.BE_REAL -> Platform.BEREAL
        FfiPlatform.OTHER -> Platform.OTHER
    }

    fun platformOfText(text: String): Platform = platform(normalize(text))
}
