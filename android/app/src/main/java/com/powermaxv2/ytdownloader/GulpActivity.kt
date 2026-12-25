package com.powermaxv2.ytdownloader

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.core.content.IntentCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.powermaxv2.ytdownloader.core.Edition
import com.powermaxv2.ytdownloader.core.entry.ToolEntry
import com.powermaxv2.ytdownloader.core.i18n.Lang
import com.powermaxv2.ytdownloader.core.i18n.LanguageSwitch
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.core.warranty.WarrantyStore
import com.powermaxv2.ytdownloader.ui.AppRoot
import com.powermaxv2.ytdownloader.ui.MainViewModel
import com.powermaxv2.ytdownloader.ui.Tab
import com.powermaxv2.ytdownloader.ui.hub.ToolRegistry
import com.powermaxv2.ytdownloader.ui.skin.tokensFor
import kotlinx.coroutines.launch

class GulpActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(Lang.wrap(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        applySystemBars(tokensFor(App.instance.prefs.settings.value.look).isLight)
        super.onCreate(savedInstanceState)
        if (LanguageSwitch.follow(this)) return
        if (savedInstanceState == null) handleIntent(intent)
        setContent {
            // Status / navigation bar icons follow the skin: dark on Papier, light on the dark skins.
            val settings by viewModel.prefs.settings.collectAsStateWithLifecycle()
            val light = tokensFor(settings.look).isLight
            LaunchedEffect(light) { applySystemBars(light) }
            AppRoot(viewModel)
        }
    }

    private fun applySystemBars(light: Boolean) {
        val style = if (light) {
            SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        } else {
            SystemBarStyle.dark(Color.TRANSPARENT)
        }
        enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        App.instance.inForeground = true
    }

    override fun onResume() {
        super.onResume()
        if (Edition.STORE) return
        val updater = App.instance.updater
        // Back from "Installer des applis inconnues": the waiting update installs if it is now allowed.
        updater.resumeInstall()
        App.instance.scope.launch { runCatching { updater.check(force = false) } }
    }

    override fun onStop() {
        App.instance.inForeground = false
        super.onStop()
    }

    private fun handleIntent(intent: Intent?) {
        // Shortcut, widget, tile or selected text, through the non-exported alias only: opens a tool, does nothing in it.
        if (intent?.component?.className == ToolEntry.ENTRY) {
            ToolEntry.opened(intent)?.let { viewModel.openToolWithText(it.tool.id, it.text) }
            return
        }
        val opened = intent?.action == Intent.ACTION_VIEW && intent.component?.className == PREVIEW_ENTRY
        val shared = if (intent == null || opened) emptyList() else sharedFiles(intent)
        if (opened || shared.isNotEmpty()) {
            // content:// only: file:// paths (and anything else) could point into our own private files.
            val uris = (if (opened) listOfNotNull(intent?.data) else shared).filter { it.scheme == ContentResolver.SCHEME_CONTENT }
            when {
                uris.isEmpty() -> viewModel.toast(tr("Ce fichier ne peut pas être ouvert ici."), success = false)
                opened -> viewModel.openToolWithFile(ToolRegistry.PREVIEW, uris.first())
                else -> viewModel.receiveFiles(uris)
            }
            return
        }
        when (intent?.action) {
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)?.let(viewModel::onSharedText)
            ACTION_SHOW_DOWNLOADS -> if (!Edition.STORE) viewModel.showInDownloader(Tab.DOWNLOADS)
            // Only from our own notification (non-exported alias): GulpActivity is exported for the launcher and Partager.
            ACTION_APP_UPDATE -> if (!Edition.STORE && intent.component?.className == UPDATE_ENTRY) viewModel.startAppUpdate()
            // From a Minuteur et chrono notification: only opens the tool.
            ACTION_OPEN_TIMERS -> viewModel.openTool(ToolRegistry.TIMER)
            // From a capsule's reminder: only opens the tool, on its keypad.
            ACTION_OPEN_VAULT -> viewModel.openTool(ToolRegistry.VAULT)
            // Only from our own reminder (non-exported alias); the card's id is checked, then looked up among the cards.
            ACTION_OPEN_WARRANTY -> if (intent.component?.className == WARRANTY_ENTRY) {
                intent.data?.schemeSpecificPart?.takeIf(WarrantyStore::isId)?.let(App.instance.warranties::open)
                viewModel.openTool(ToolRegistry.WARRANTIES)
            }
        }
    }

    /**
     * The files of "Partager → Gulp", or a .txt file shared to "Télécharger avec Gulp". A picture that comes with a link
     * (the YouTube app shares its thumbnail) is a link to download.
     */
    private fun sharedFiles(intent: Intent): List<Uri> {
        val link = intent.getStringExtra(Intent.EXTRA_TEXT)?.contains("http", ignoreCase = true) == true
        val streams = when (intent.action) {
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            else -> return emptyList()
        }
        if (link && intent.component?.className != SHARE_ENTRY) return emptyList()
        return streams.ifEmpty { intent.clipData?.let { clip -> (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri } }.orEmpty() }
    }

    companion object {
        const val ACTION_SHOW_DOWNLOADS = "com.powermaxv2.ytdownloader.SHOW_DOWNLOADS"
        const val ACTION_APP_UPDATE = "com.powermaxv2.ytdownloader.APP_UPDATE"
        const val ACTION_OPEN_TIMERS = "com.powermaxv2.ytdownloader.OPEN_TIMERS"
        const val ACTION_OPEN_VAULT = "com.powermaxv2.ytdownloader.OPEN_VAULT"

        const val ACTION_OPEN_WARRANTY = "com.powermaxv2.ytdownloader.OPEN_WARRANTY"

        /** Non-exported activity-alias that an end-of-warranty reminder opens. */
        const val WARRANTY_ENTRY = "com.powermaxv2.ytdownloader.WarrantyEntry"

        /** activity-alias of the manifest that the update notification opens. */
        const val UPDATE_ENTRY = "com.powermaxv2.ytdownloader.UpdateEntry"

        /** Exported activity-alias "Gulp" of the share sheet (SEND and SEND_MULTIPLE of any files). */
        const val SHARE_ENTRY = "com.powermaxv2.ytdownloader.ShareEntry"

        /** Exported activity-alias "Ouvrir avec → Gulp" (VIEW of a content:// file). */
        const val PREVIEW_ENTRY = "com.powermaxv2.ytdownloader.PreviewEntry"
    }
}
