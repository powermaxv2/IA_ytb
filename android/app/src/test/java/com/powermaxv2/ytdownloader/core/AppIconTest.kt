package com.powermaxv2.ytdownloader.core

import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class AppIconTest {
    private val context = ApplicationProvider.getApplicationContext<android.app.Application>()

    private fun icons(): List<String> = context.packageManager
        .queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(context.packageName), 0)
        .map { it.activityInfo.name.substringAfterLast('.') }

    /** The name the activity had until 1.18: the icons already on the home screens point to it. */
    @Test fun oneIconAtATime() {
        assertEquals(listOf("MainActivity"), icons())
        Look.entries.forEach { look ->
            AppIcon.apply(context, Settings(look = look, matchIcon = true))
            assertEquals(look.name, listOf(AppIcon.alias(look).substringAfterLast('.')), icons())
        }
        AppIcon.apply(context, Settings(look = Look.NEON, matchIcon = true))
        assertEquals(listOf("IconNeon"), icons())
        AppIcon.apply(context, Settings(look = Look.NEON, matchIcon = false))
        assertEquals(listOf("MainActivity"), icons())
    }
}
