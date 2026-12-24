package com.powermaxv2.ytdownloader.ui.tools.shop

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import android.print.PrintAttributes
import android.print.PrintManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.Share
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.powermaxv2.ytdownloader.core.MediaExporter
import com.powermaxv2.ytdownloader.core.SavedFile
import com.powermaxv2.ytdownloader.core.direct.Countries
import com.powermaxv2.ytdownloader.core.direct.DirectNumbers
import com.powermaxv2.ytdownloader.core.files.WorkDir
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.core.mylink.MyLinks
import com.powermaxv2.ytdownloader.core.quickreply.QuickReply
import com.powermaxv2.ytdownloader.core.quickreply.QuickReplyStore
import com.powermaxv2.ytdownloader.core.shop.Shop
import com.powermaxv2.ytdownloader.core.shop.ShopCall
import com.powermaxv2.ytdownloader.core.shop.ShopDoc
import com.powermaxv2.ytdownloader.core.shop.ShopFonts
import com.powermaxv2.ytdownloader.core.shop.ShopJson
import com.powermaxv2.ytdownloader.core.shop.ShopMenu
import com.powermaxv2.ytdownloader.core.shop.ShopPrint
import com.powermaxv2.ytdownloader.core.shop.ShopReplies
import com.powermaxv2.ytdownloader.core.shop.ShopSheet
import com.powermaxv2.ytdownloader.core.shop.ShopStyle
import com.powermaxv2.ytdownloader.ui.MainViewModel
import com.powermaxv2.ytdownloader.ui.hub.ToolRegistry
import com.powermaxv2.ytdownloader.ui.staggeredEntrance
import com.powermaxv2.ytdownloader.ui.tools.SendTo
import com.powermaxv2.ytdownloader.ui.tools.ToolScaffold
import com.powermaxv2.ytdownloader.ui.tools.compress.Hint
import com.powermaxv2.ytdownloader.ui.tools.convert.BlockLabel
import com.powermaxv2.ytdownloader.ui.tools.convert.MainButton
import com.powermaxv2.ytdownloader.ui.tools.convert.OptionChips
import com.powermaxv2.ytdownloader.ui.tools.convert.SideButton
import com.powermaxv2.ytdownloader.ui.tools.convert.toolCard
import com.powermaxv2.ytdownloader.ui.tools.direct.CountryButton
import com.powermaxv2.ytdownloader.ui.tools.direct.CountryChips
import com.powermaxv2.ytdownloader.ui.tools.direct.NumberVerdict
import com.powermaxv2.ytdownloader.ui.tools.qr.QrField
import com.powermaxv2.ytdownloader.ui.tools.quickreply.sendToWhatsApp
import com.powermaxv2.ytdownloader.ui.tools.shareSavedFiles
import com.powermaxv2.ytdownloader.ui.tools.styled.MiniAction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDateTime
import java.util.Locale

val SHOP_TITLE = tr("Gulp Boutique")
val SHOP_COMMAND = tr("boutique")
val SHOP_SUBTITLE = tr("Remplis ta boutique une fois : lien WhatsApp, affiche, menu et réponses sont prêts.")

enum class ShopTab(val label: String) { SHOP(tr("Boutique")), MENU(tr("Menu")), PRINT(tr("Imprimer")), REPLIES(tr("Réponses")) }

/** What the screen can ask for; every callback defaults to nothing (screenshot tests). */
data class ShopActions(
    val onTab: (ShopTab) -> Unit = {},
    val onShop: (Shop) -> Unit = {},
    val onCountries: () -> Unit = {},
    val onShareLink: () -> Unit = {},
    val onCopyLink: () -> Unit = {},
    val onDoc: (ShopDoc) -> Unit = {},
    val onPdf: () -> Unit = {},
    val onPictures: () -> Unit = {},
    val onPrint: () -> Unit = {},
    val onReply: (QuickReply) -> Unit = {},
    val onKeepReplies: () -> Unit = {},
)

/** The pages of a sheet as shown on screen. */
data class ShopPreview(val doc: ShopDoc, val pages: List<ImageBitmap>)

/** Everything the screen draws (stateless: also drawn by the screenshot tests). */
data class ShopUiState(
    val shop: Shop = Shop(),
    val tab: ShopTab = ShopTab.SHOP,
    val countriesOpen: Boolean = false,
    val doc: ShopDoc = ShopDoc.POSTER,
    val preview: ShopPreview? = null,
    val busy: Boolean = false,
    /** The last files saved, and what they were made of: the same ones are not saved twice. */
    val saved: List<SavedFile> = emptyList(),
    val savedFor: Any? = null,
    val repliesKept: Boolean = false,
    /** Clock of the answers; fixed in the screenshot tests. */
    val now: LocalDateTime = LocalDateTime.now(),
) {
    val named: Boolean get() = shop.name.isNotBlank()

    /** Why nothing can be printed yet, or null. */
    val missing: String?
        get() = when {
            !named -> tr("Donne d'abord un nom à ta boutique.")
            doc == ShopDoc.MENU && shop.sections.none { it.items.isNotEmpty() } -> tr("Écris d'abord ton menu.")
            else -> null
        }
}

/**
 * Gulp Boutique (ToolRegistry.SHOP): a shop's name, number, hours and menu, typed once and kept on the phone, turned
 * into its WhatsApp link, a poster and a menu to print in its colour, and ready answers for its clients.
 */
@Composable
fun ShopTool(vm: MainViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
    var state by remember {
        val shop = ShopJson.decode(prefs.getString(KEY_SHOP, null)) ?: firstShop(context)
        mutableStateOf(ShopUiState(shop, tab = if (shop.name.isBlank()) ShopTab.SHOP else ShopTab.PRINT))
    }
    LaunchedEffect(state.shop) {
        prefs.edit().putString(KEY_SHOP, ShopJson.encode(state.shop)).apply()
    }
    // The sheet on screen follows the shop, a moment after the last change.
    LaunchedEffect(state.shop, state.doc, state.tab) {
        if (state.tab != ShopTab.PRINT || state.missing != null) return@LaunchedEffect
        if (state.preview != null) delay(120)
        val doc = state.doc
        val pages = withContext(Dispatchers.Default) {
            val sheet = sheet(context, state.shop, doc)
            List(minOf(sheet.pages, MAX_SHOWN)) { sheet.bitmap(it, PREVIEW_W).asImageBitmap() }
        }
        state = state.copy(preview = ShopPreview(doc, pages))
    }

    // Android 9 and older: saving needs the storage permission.
    var afterPermission by remember { mutableStateOf<(() -> Unit)?>(null) }
    val storage = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) afterPermission?.invoke() else vm.toast(tr("Gulp a besoin de l'accès au stockage pour enregistrer."), success = false)
        afterPermission = null
    }

    /** Saves what [make] writes, once for the same sheet, then [then] with the files. */
    fun save(kind: String, make: (ShopSheet, File, String) -> List<File>, then: (List<SavedFile>) -> Unit) {
        val shop = state.shop
        val doc = state.doc
        val key = Triple(shop, doc, kind)
        if (state.busy || state.missing != null) return
        if (state.savedFor == key) return then(state.saved)
        val run = {
            state = state.copy(busy = true)
            scope.launch {
                var dir: File? = null
                try {
                    val saved = withContext(Dispatchers.Default) {
                        val work = WorkDir.create(context).also { dir = it }
                        make(sheet(context, shop, doc), work, doc.fileName(shop))
                    }.map { MediaExporter.export(context, it, ToolRegistry.SHOP) }
                    state = state.copy(saved = saved, savedFor = key)
                    then(saved)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    vm.toast(tr("Le fichier n'a pas pu être enregistré."), success = false)
                } finally {
                    state = state.copy(busy = false)
                    dir?.let { WorkDir.delete(context, it) }
                }
            }
            Unit
        }
        val needs = Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        if (needs) {
            afterPermission = run
            storage.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            run()
        }
    }

    val actions = ShopActions(
        onTab = { state = state.copy(tab = it, now = LocalDateTime.now()) },
        onShop = { state = state.copy(shop = it, countriesOpen = state.countriesOpen && it.country == state.shop.country, repliesKept = false) },
        onCountries = { state = state.copy(countriesOpen = !state.countriesOpen) },
        onShareLink = {
            state.shop.ready?.let { sendToWhatsApp(context, "${state.shop.call.poster} :\n${it.link}", vm) }
        },
        onCopyLink = {
            state.shop.ready?.let {
                context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(SHOP_TITLE, it.link))
                // Android 13+ shows its own "Copié" bubble.
                if (Build.VERSION.SDK_INT < 33) vm.toast(tr("Lien copié"))
            }
        },
        onDoc = { state = state.copy(doc = it) },
        onPdf = {
            save("pdf", { sheet, dir, name -> listOf(File(dir, "$name.pdf").also { sheet.writePdf(it) }) }) { vm.toast(tr("Enregistré dans {0}", it.first().location)) }
        },
        onPictures = {
            save("png", ::writePictures) { shareSavedFiles(context, it, vm) }
        },
        onPrint = {
            val shop = state.shop
            val doc = state.doc
            if (state.missing == null) {
                runCatching {
                    val attributes = PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).setColorMode(PrintAttributes.COLOR_MODE_COLOR).build()
                    context.getSystemService(PrintManager::class.java).print(doc.fileName(shop), ShopPrintAdapter(doc.fileName(shop), sheet(context, shop, doc)), attributes)
                }.onFailure { vm.toast(tr("L'impression n'est pas disponible sur ce téléphone : enregistre le PDF."), success = false) }
            }
        },
        onReply = { sendToWhatsApp(context, ShopReplies.direct(it.text, LocalDateTime.now()), vm) },
        onKeepReplies = {
            val mine = ShopReplies.of(state.shop)
            val merged = ShopReplies.merge(QuickReplyStore.load(context), mine)
            QuickReplyStore.save(context, merged)
            state = state.copy(repliesKept = true)
            vm.toast(tr("Rangées dans Réponses rapides"))
        },
    )

    val scroll = rememberScrollState()
    ToolScaffold(vm, title = SHOP_TITLE, command = SHOP_COMMAND, subtitle = SHOP_SUBTITLE, scrollState = scroll) {
        ShopContent(state, actions)
    }
}

/** Body of the tool for a [state]. */
@Composable
fun ColumnScope.ShopContent(state: ShopUiState, actions: ShopActions) {
    ShopFront(state.shop, Modifier.fillMaxWidth().staggeredEntrance(0, baseDelay = 40))
    OptionChips(ShopTab.entries, state.tab, { it.label }, actions.onTab, Modifier.staggeredEntrance(1, baseDelay = 40))
    AnimatedContent(
        targetState = state.tab,
        transitionSpec = {
            val side = if (targetState > initialState) 1 else -1
            (slideInHorizontally(spring(dampingRatio = 0.85f, stiffness = 380f)) { it / 4 * side } + fadeIn()) togetherWith
                (slideOutHorizontally { -it / 4 * side } + fadeOut())
        },
        modifier = Modifier.fillMaxWidth().staggeredEntrance(2, baseDelay = 40),
        label = "shopTab",
    ) { tab ->
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            when (tab) {
                ShopTab.SHOP -> ShopForm(state, actions)
                ShopTab.MENU -> MenuForm(state, actions)
                ShopTab.PRINT -> PrintPage(state, actions)
                ShopTab.REPLIES -> RepliesPage(state, actions)
            }
        }
    }
}

@Composable
private fun ShopForm(state: ShopUiState, actions: ShopActions) {
    val shop = state.shop
    Card {
        QrField(tr("Nom de la boutique"), shop.name, { actions.onShop(shop.copy(name = it)) }, placeholder = tr("Chez Lina"), maxLength = 60)
        QrField(tr("Ce que tu proposes (facultatif)"), shop.trade, { actions.onShop(shop.copy(trade = it)) }, placeholder = tr("Cuisine maison à emporter"), maxLength = 90)
        BlockLabel(tr("Ta couleur"))
        ColorDots(shop.color) { actions.onShop(shop.copy(color = it)) }
    }
    Card {
        BlockLabel(tr("WhatsApp de la boutique"))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CountryButton(shop.country, state.countriesOpen, onClick = actions.onCountries)
            QrField(tr("Numéro"), shop.number, { actions.onShop(shop.copy(number = it)) }, Modifier.weight(1f), KeyboardType.Phone, placeholder = "06 12 34 56 78", maxLength = 40)
        }
        AnimatedVisibility(state.countriesOpen, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            CountryChips(shop.country) { actions.onShop(shop.copy(country = it)) }
        }
        NumberVerdict(DirectNumbers.parse(shop.number, shop.country))
        BlockLabel(tr("Tes clients t'écrivent surtout pour"))
        OptionChips(ShopCall.entries, shop.call, { it.label }, { actions.onShop(shop.copy(call = it)) })
        Hint(tr("En scannant ton code, ils trouvent déjà écrit : « {0} »", shop.call.greeting))
        AnimatedVisibility(shop.ready != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MiniAction(tr("Envoyer mon lien"), Icons.Rounded.Share, onClick = actions.onShareLink)
                MiniAction(tr("Copier"), Icons.Rounded.ContentCopy, onClick = actions.onCopyLink)
            }
        }
    }
    Card {
        QrField(tr("Horaires (facultatif)"), shop.hours, { actions.onShop(shop.copy(hours = it)) }, singleLine = false, placeholder = tr("Mardi à samedi : 11h à 21h\nDimanche : 11h à 15h"), maxLength = 400)
        QrField(tr("Adresse (facultatif)"), shop.address, { actions.onShop(shop.copy(address = it)) }, singleLine = false, placeholder = tr("3 rue Haute, 69001 Lyon"), maxLength = 200)
    }
    if (state.named) {
        MainButton(tr("Voir mon affiche"), icon = Icons.Rounded.Print, onClick = { actions.onTab(ShopTab.PRINT) })
    }
    Hint(tr("Tout reste sur ce téléphone. Seul ton numéro est dans le lien, pour que tes clients puissent t'écrire."), modifier = Modifier.padding(horizontal = 8.dp))
}

@Composable
private fun MenuForm(state: ShopUiState, actions: ShopActions) {
    val shop = state.shop
    val sections = remember(shop.menu, shop.country) { shop.sections }
    Card {
        MenuField(shop.menu) { actions.onShop(shop.copy(menu = it)) }
        if (shop.menu.isBlank()) {
            MiniAction(tr("Partir d'un exemple"), Icons.Rounded.PlaylistAdd) { actions.onShop(shop.copy(menu = ShopMenu.EXAMPLE)) }
        }
        Hint(tr("Une ligne par article, le prix à la fin. Une ligne sans prix sous un article le décrit ; après une ligne vide, ou finie par « : », c'est une rubrique."))
    }
    AnimatedVisibility(sections.isNotEmpty(), enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Card {
                BlockLabel(tr("Gulp a compris : {0}", ShopMenu.count(sections)))
                MenuCard(sections, shop.color)
            }
            MainButton(tr("Voir le menu imprimé"), icon = Icons.Rounded.Print, onClick = { actions.onDoc(ShopDoc.MENU); actions.onTab(ShopTab.PRINT) })
        }
    }
}

@Composable
private fun PrintPage(state: ShopUiState, actions: ShopActions) {
    val shop = state.shop
    val missing = state.missing
    Card {
        OptionChips(ShopDoc.entries, state.doc, { it.label }, actions.onDoc)
        if (missing != null) {
            Hint(missing)
            MiniAction(if (state.named) tr("Écrire mon menu") else tr("Remplir ma boutique"), Icons.Rounded.Check) { actions.onTab(if (state.named) ShopTab.MENU else ShopTab.SHOP) }
        } else {
            PrinterPreview(state.preview?.takeIf { it.doc == state.doc })
            BlockLabel(tr("Style"))
            OptionChips(ShopStyle.entries, shop.style, { it.label }, { actions.onShop(shop.copy(style = it)) })
            BlockLabel(tr("Couleur"))
            ColorDots(shop.color) { actions.onShop(shop.copy(color = it)) }
        }
    }
    if (missing != null) return
    if (shop.ready == null) Hint(tr("Sans numéro WhatsApp, la feuille n'a pas de QR code : ajoute-le dans « Boutique »."), modifier = Modifier.padding(horizontal = 8.dp))
    if (shop.style == ShopStyle.CHALK) Hint(tr("L'ardoise couvre toute la page d'encre : plus jolie envoyée ou affichée sur un écran."), modifier = Modifier.padding(horizontal = 8.dp))
    MainButton(tr("Imprimer"), icon = Icons.Rounded.Print, subtitle = tr("Page A4"), enabled = !state.busy, onClick = actions.onPrint)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SideButton(tr("Garder le PDF"), Icons.Rounded.Download, Modifier.weight(1f)) { actions.onPdf() }
        SideButton(tr("Envoyer l'image"), Icons.Rounded.Share, Modifier.weight(1f)) { actions.onPictures() }
    }
    if (state.saved.isNotEmpty()) SendTo(state.saved)
}

@Composable
private fun RepliesPage(state: ShopUiState, actions: ShopActions) {
    if (!state.named) {
        Card {
            Hint(tr("Donne d'abord un nom à ta boutique."))
            MiniAction(tr("Remplir ma boutique"), Icons.Rounded.Check) { actions.onTab(ShopTab.SHOP) }
        }
        return
    }
    val replies = remember(state.shop) { ShopReplies.of(state.shop) }
    ReplyBubbles(replies.map { it to ShopReplies.direct(it.text, state.now) }, state.shop.color, actions.onReply)
    MainButton(
        if (state.repliesKept) tr("Rangées dans Réponses rapides") else tr("Garder ces {0} réponses", replies.size),
        icon = if (state.repliesKept) Icons.Rounded.Check else Icons.Rounded.PlaylistAdd,
        subtitle = if (state.repliesKept) null else tr("Dans l'outil Réponses rapides"),
        enabled = !state.repliesKept,
        onClick = actions.onKeepReplies,
    )
    Hint(tr("Touche une réponse pour l'envoyer. Dans Réponses rapides, Gulp te demandera aussi le prénom du client."), modifier = Modifier.padding(horizontal = 8.dp))
}

@Composable
private fun Card(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .toolCard()
            .animateContentSize(spring(dampingRatio = 0.85f, stiffness = 400f))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

// MARK: - Files and intents

private const val PREFS = "shop"
private const val KEY_SHOP = "shop"

/** Width of the pages on screen, and how many of them are shown. */
private const val PREVIEW_W = 720
private const val MAX_SHOWN = 6

/** Pictures of the sheets: sharp enough to be printed too. */
private const val PICTURE_W = 1654

/** The first time: the number kept by Mon lien WhatsApp, when there is one. */
private fun firstShop(context: Context): Shop {
    val digits = context.getSharedPreferences("mylink", Context.MODE_PRIVATE).getString("digits", null)
    val number = MyLinks.restore(digits)
    val country = number.takeIf { it.isNotEmpty() }?.let { Countries.ofInternational(it.drop(1)) }
    return Shop(number = number, country = country ?: Countries.default(Locale.getDefault().country))
}

private fun sheet(context: Context, shop: Shop, doc: ShopDoc): ShopSheet = ShopPrint(shop, ShopFonts.of(context, shop.style)).sheet(doc)

private fun writePictures(sheet: ShopSheet, dir: File, name: String): List<File> = List(sheet.pages) { i ->
    File(dir, if (sheet.pages == 1) "$name.png" else "$name ${i + 1}.png").also { file ->
        val bitmap = sheet.bitmap(i, PICTURE_W)
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }
}
