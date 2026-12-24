package com.powermaxv2.ytdownloader.core.samples

import androidx.core.content.FileProvider

/** Robolectric gives each test its own cache folder, but FileProvider remembers the first one for the whole run. */
fun forgetFileProviderFolders() {
    val cache = FileProvider::class.java.getDeclaredField("sCache").apply { isAccessible = true }.get(null) as MutableMap<*, *>
    synchronized(cache) { cache.clear() }
}
