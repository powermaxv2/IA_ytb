package com.powermaxv2.ytdownloader.ui.hub

import android.content.ActivityNotFoundException
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.powermaxv2.ytdownloader.core.Skin
import com.powermaxv2.ytdownloader.core.files.ImportedFile
import com.powermaxv2.ytdownloader.core.i18n.Lang
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.core.timer.Timers
import com.powermaxv2.ytdownloader.ui.LocalAccent
import com.powermaxv2.ytdownloader.ui.LocalEntranceSkipped
import com.powermaxv2.ytdownloader.ui.MainViewModel
import com.powermaxv2.ytdownloader.ui.Palette
import com.powermaxv2.ytdownloader.ui.TonalButton
import com.powermaxv2.ytdownloader.ui.UpdateBanner
import com.powermaxv2.ytdownloader.ui.brand.GulpMark
import com.powermaxv2.ytdownloader.ui.brand.gulpStyle
import com.powermaxv2.ytdownloader.ui.brand.LocalGulpPulse
import com.powermaxv2.ytdownloader.ui.skin.LocalSkin
import com.powermaxv2.ytdownloader.ui.skin.LocalTokens
import com.powermaxv2.ytdownloader.ui.skin.SkinCategoryChips
import com.powermaxv2.ytdownloader.ui.skin.SkinComingSoon
import com.powermaxv2.ytdownloader.ui.skin.SkinHomeHeader
import com.powermaxv2.ytdownloader.ui.skin.SkinHomeSection
import com.powermaxv2.ytdownloader.ui.skin.SkinSearchBar
import com.powermaxv2.ytdownloader.ui.skin.SkinToolBubble
import com.powermaxv2.ytdownloader.ui.skin.SkinToolCard
import com.powermaxv2.ytdownloader.ui.staggeredEntrance
import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.delay

/**
 * Home screen of the hub: search bar and category chips, the starred tools ("Favoris"), the last tool used in a
 * big card, the other tools that are out as small bubbles grouped by category, then the "À venir" ones.
 */
@Composable
fun HomeScreen(vm: MainViewModel, insets: PaddingValues) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> vm.importFiles(uris) }
    HomeContent(
        tools = ToolRegistry.tools,
        lastUsedId = vm.lastToolId,
        favoriteIds = vm.favorites,
        onStar = { vm.toggleFavorite(it.id) },
        onOpen = { tool ->
            // With a file on the home screen, the tool opens on it.
            val files = vm.imported?.all?.map { it.file.uri }
            if (files != null) vm.openToolWithFiles(tool.id, files) else vm.openTool(tool.id)
        },
        onSettings = vm::openSettings,
        onWish = vm::openWish,
        weekly = remember(vm.favorites, vm.lastToolId) { WeeklyTools.of(LocalDate.now(), vm.favorites + listOfNotNull(vm.lastToolId)) },
        onExample = vm::tryExample,
        contentPadding = PaddingValues(
            top = insets.calculateTopPadding() + 16.dp,
            bottom = insets.calculateBottomPadding() + 32.dp,
        ),
        // The update card lives here too: the hub is where the app opens.
        banner = { UpdateBanner(vm) },
        importer = HomeImport(
            doc = vm.imported,
            busy = vm.importing,
            removed = vm.removedFile,
            onPick = {
                try {
                    picker.launch(arrayOf("*/*"))
                } catch (e: ActivityNotFoundException) {
                    vm.toast(tr("Aucun sélecteur de fichiers sur ce téléphone."), success = false)
                }
            },
            onRemove = vm::removeFile,
            onUndo = vm::undoRemoveFile,
            onUndoGone = vm::forgetRemovedFile,
        ),
    )
}

/**
 * Stateless form of [HomeScreen] (also used by the screenshot tests): the search bar and the category chips
 * filter the tools; with neither, the starred tools come first, then the last tool used big (unless it is
 * starred), and the others grouped by category. Every tool wears its star when [onStar] is given.
 *
 * A sentence typed in the search ("mon fichier est trop lourd") is answered by a tool already set ([Wishes]).
 * [weekly] is the tool of the week, with its example.
 *
 * With an [importer], a button under the title imports a file; while there is one, the search, the categories and
 * the other tools make way for the tools that take it ([FileTools]).
 */
@Composable
fun HomeContent(
    tools: List<GulpTool>,
    lastUsedId: String?,
    onOpen: (GulpTool) -> Unit,
    favoriteIds: List<String> = emptyList(),
    onStar: ((GulpTool) -> Unit)? = null,
    onSettings: () -> Unit,
    contentPadding: PaddingValues,
    banner: @Composable () -> Unit = {},
    initialQuery: String = "",
    initialCategory: ToolCategory? = null,
    importer: HomeImport? = null,
    onWish: ((Wish) -> Unit)? = null,
    weekly: WeeklyTool? = null,
    onExample: (WeeklyTool) -> Unit = {},
) {
    var query by rememberSaveable { mutableStateOf(initialQuery) }
    var categoryName by rememberSaveable { mutableStateOf(initialCategory?.name) }
    val category = categoryName?.let { name -> ToolCategory.entries.firstOrNull { it.name == name } }
    val catalog = remember(tools) { HomeCatalog(tools) }
    val ready = catalog.ready
    val doc = importer?.doc
    val docTools = remember(doc, tools) { doc?.let { FileTools.of(it, tools) }.orEmpty() }
    val filtering = doc == null && (query.isNotBlank() || category != null)
    // Back first clears the search, then leaves the app as before.
    BackHandler(enabled = filtering) {
        query = ""
        categoryName = null
    }
    val favorites = remember(favoriteIds, catalog) { Favorites.of(favoriteIds, ready) }
    val wishes = remember(catalog, query, filtering) { if (filtering) Wishes.read(query).filter { catalog[it.toolId] != null } else emptyList() }
    val wish = wishes.firstOrNull()
    // Under the best answer: the other ways to read the sentence, then the tools that hold its words.
    val found = remember(catalog, query, category, filtering) {
        if (!filtering) emptyList() else (wishes.mapNotNull { catalog[it.toolId] } + catalog.find(query, category)).distinct()
    }
    val open = { tool: GulpTool ->
        val asked = wishes.firstOrNull { it.toolId == tool.id }
        if (asked != null && onWish != null) onWish(asked) else onOpen(tool)
    }
    var justStarred by remember { mutableStateOf<String?>(null) }
    val stars = StarRef(
        favoriteIds,
        onStar?.let { star ->
            { tool: GulpTool ->
                justStarred = if (tool.id in favoriteIds) null else tool.name
                star(tool)
            }
        },
    )
    val bobClock = rememberInfiniteTransition(label = "homeBob")
        .animateFloat(0f, 1f, infiniteRepeatable(tween(BOB_PERIOD_MS, easing = LinearEasing)), label = "homeBobPhase")
    val list = rememberLazyListState()
    // Only the first screenful cascades in; what the scroll brings is already in place.
    val scrolled = remember(list) { { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 0 } }
    val direction = LocalLayoutDirection.current
    val glide = remember { Glide() }
    val changes = remember { Changes(doc) }
    if (changes.last != doc) {
        // The file came or went: the tools leave from where they stand now, and the screen starts from its top.
        SideEffect {
            changes.last = doc
            list.requestScrollToItem(0)
        }
        glide.freeze()
    }
    LaunchedEffect(doc) {
        delay(GLIDE_START_MS)
        glide.forget()
    }
    val flight = remember { DocFlight() }
    val remove = {
        if (doc != null && importer != null) {
            flight.launch(doc)
            importer.onRemove()
        }
    }
    BackHandler(enabled = doc != null) { remove() }
    CompositionLocalProvider(LocalJustStarred provides justStarred, LocalBobClock provides bobClock, LocalEntranceSkipped provides scrolled) {
        DocGlow(doc?.look?.color)
        // Lazy: only the cards on screen exist, so opening the home screen and scrolling it stay light with 45 tools.
        LazyColumn(
            state = list,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = contentPadding.calculateStartPadding(direction) + 18.dp,
                top = contentPadding.calculateTopPadding(),
                end = contentPadding.calculateEndPadding(direction) + 18.dp,
                bottom = contentPadding.calculateBottomPadding(),
            ),
        ) {
            item(key = "header", contentType = "header") {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    // The logo swallows the file that is thrown at it.
                    CompositionLocalProvider(LocalGulpPulse provides LocalGulpPulse.current + flight.swallowed) {
                        Box(Modifier.onGloballyPositioned { flight.logo = it.positionInRoot() }) {
                            if (doc == null) {
                                SkinHomeHeader(ready.size, catalog.upcoming.size, onSettings)
                            } else {
                                SkinHomeHeader(docTools.size, 0, onSettings, doc.look)
                            }
                        }
                    }
                    banner()
                }
            }
            if (importer != null) block("import") { ImportSlot(importer, flight, onTrash = remove) }
            if (doc != null) {
                val best = docTools.firstOrNull()
                if (best != null) {
                    section("file:best") { SkinHomeSection(tr("Le plus utile"), order = 0) }
                    block("fileBest:${best.id}") {
                        GlideBox(best.id, glide) {
                            SkinToolCard(best, catalog.number(best), best.id in favoriteIds, stars.onStar?.let { star -> { star(best) } }) { onOpen(best) }
                        }
                    }
                }
                val rest = docTools.drop(1)
                if (rest.isNotEmpty()) {
                    section("file:rest") { SkinHomeSection(tr("Aussi pour {0}", doc.look.what), order = 1) }
                    bubbles("file:${doc.commonType}:${doc.more.isEmpty()}", rest, catalog, firstOrder = 2, stars, onOpen, glide)
                }
                return@LazyColumn
            }
            block("search") {
                SkinSearchBar(
                    query = query,
                    onQueryChange = { query = it },
                    suggestions = catalog.hints,
                    onSubmit = { if (found.size == 1 || wish != null) open(found.first()) },
                )
            }
            block("categories") {
                SkinCategoryChips(
                    categories = catalog.categories,
                    counts = catalog.counts,
                    total = ready.size,
                    selected = category,
                    onSelect = { categoryName = it?.name },
                )
            }
            if (filtering) {
                val title = when {
                    query.isNotBlank() -> resultsText(found.size)
                    else -> category!!.label
                }
                // Keyed by the filter: every new search deals its bubbles again, in cascade.
                val search = "found:${category?.name}:${ToolCategories.fold(listOf(query))}"
                if (wish != null) {
                    val best = found.first()
                    section("wish") { SkinHomeSection(tr("Compris"), order = 0) }
                    block("wish:${best.id}") {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            WishAnswer(wish)
                            SkinToolCard(best, catalog.number(best), best.id in favoriteIds, stars.onStar?.let { star -> { star(best) } }) { open(best) }
                        }
                    }
                    val others = found.drop(1)
                    if (others.isNotEmpty()) {
                        section(search) { SkinHomeSection(tr("Ou bien"), order = 1) }
                        bubbles(search, others, catalog, firstOrder = 2, stars, open, glide)
                    }
                    return@LazyColumn
                }
                section(search) { SkinHomeSection(title, order = 0) }
                if (found.isEmpty()) {
                    block("$search:empty") {
                        HomeEmpty(query, category) {
                            query = ""
                            categoryName = null
                        }
                    }
                } else {
                    bubbles(search, found, catalog, firstOrder = 1, stars, onOpen, glide)
                }
            } else {
                var order = 0
                if (favorites.isNotEmpty()) {
                    // Keyed by the list: a new star deals the favourites again, in cascade, with the new one in place.
                    val key = "favorites:$favoriteIds"
                    val titleOrder = order++
                    section(key) { FavoritesSection(favorites.size, order = titleOrder) }
                    bubbles(key, favorites, catalog, firstOrder = order, stars, onOpen, glide)
                    order += favorites.size
                } else if (onStar != null) {
                    val hintOrder = order++
                    block("favoritesHint") { FavoritesHint(order = hintOrder) }
                }
                // The big card shows the last tool used, unless it is already up there in the favourites.
                val week = weekly?.let { catalog[it.toolId] }?.takeIf { it !in favorites }
                val others = ready.filterNot { it in favorites || it == week }
                val featured = if (others.isEmpty() || favorites.any { it.id == lastUsedId }) null else featuredTool(others, lastUsedId)
                if (featured != null) {
                    val titleOrder = order++
                    section("featured") { SkinHomeSection(if (featured.id == lastUsedId) tr("Dernier utilisé") else tr("Pour commencer"), order = titleOrder) }
                    // Keyed by the tool, so a new featured tool plays its entrance again instead of morphing the old card.
                    block("featured:${featured.id}") {
                        GlideBox(featured.id, glide) {
                            SkinToolCard(featured, catalog.number(featured), featured.id in favoriteIds, stars.onStar?.let { star -> { star(featured) } }) { onOpen(featured) }
                        }
                    }
                }
                if (week != null) {
                    val titleOrder = order++
                    section("weekly") { SkinHomeSection(tr("L'outil de la semaine"), order = titleOrder) }
                    block("weekly:${week.id}") {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            GlideBox(week.id, glide) {
                                SkinToolCard(week, catalog.number(week), false, stars.onStar?.let { star -> { star(week) } }) { onOpen(week) }
                            }
                            TonalButton(tr("Essayer avec un exemple"), Icons.Rounded.AutoAwesome, Modifier.fillMaxWidth()) { onExample(weekly) }
                        }
                    }
                }
                catalog.byCategory.forEach { (c, all) ->
                    val inCategory = all.filter { it != featured && it != week && it !in favorites }
                    if (inCategory.isNotEmpty()) {
                        val titleOrder = order++
                        section(c.name) { SkinHomeSection(c.label, order = titleOrder) }
                        bubbles(c.name, inCategory, catalog, firstOrder = order, stars, onOpen, glide)
                        order += inCategory.size
                    }
                }
                if (catalog.upcoming.isNotEmpty()) block("upcoming") { SkinComingSoon(catalog.upcoming, firstNumber = ready.size + 1) }
            }
        }
        if (importer != null) ImportOverlay(importer, flight, scrolledFar = { list.firstVisibleItemIndex > 1 }, contentPadding)
    }
}

/** What the home screen derives from the registry, worked out once instead of at each letter typed or star touched. */
private class HomeCatalog(tools: List<GulpTool>) {
    val ready = tools.filter { it.available }
    val upcoming = tools.filterNot { it.available }

    /** What the empty search bar shows in turn: a sentence, a few tools, another sentence… */
    val hints = Wishes.examples.zip(ready.map { it.name }.chunked(3).take(Wishes.examples.size)).flatMap { (sentence, names) -> listOf(sentence) + names }
    private val byId = ready.associateBy { it.id }
    val categories = ToolCategories.present(ready)
    val byCategory = categories.map { c -> c to ready.filter { ToolCategories.of(it) == c } }
    val counts = byCategory.associate { (c, inCategory) -> c to inCategory.size }
    private val numbers = ready.withIndex().associate { (i, tool) -> tool.id to i }

    operator fun get(id: String): GulpTool? = byId[id]

    /** Numbers follow the registry, so a tool keeps its number wherever it sits on the screen. */
    fun number(tool: GulpTool): Int = numbers[tool.id] ?: -1

    fun find(query: String, category: ToolCategory?): List<GulpTool> =
        ready.filter { (category == null || ToolCategories.of(it) == category) && ToolCategories.matches(it, query) }
}

/** Which tools are starred, and what a star does (null: no stars drawn). */
private class StarRef(val ids: List<String>, val onStar: ((GulpTool) -> Unit)?)

/** What leaves the home screen fades out where it is, what stays slides to its new place; the entrances are the cards' own. */
private fun LazyItemScope.homeItem(): Modifier =
    Modifier.animateItem(fadeInSpec = null, placementSpec = spring(dampingRatio = 0.85f, stiffness = 380f, visibilityThreshold = IntOffset.VisibilityThreshold), fadeOutSpec = tween(240))

/** Last document drawn, to tell a change from a first composition. */
private class Changes(var last: ImportedFile?)

/** A full-width part of the home screen, 16 dp under the previous one. */
private fun LazyListScope.block(key: String, content: @Composable () -> Unit) {
    item(key = key, contentType = key.substringBefore(':')) { Box(homeItem().padding(top = 16.dp)) { content() } }
}

private fun LazyListScope.section(key: String, content: @Composable () -> Unit) {
    item(key = "title:$key", contentType = "title") { Box(homeItem().padding(top = 16.dp)) { content() } }
}

/** Tools as small bubbles, two per row of equal height, each with its star. */
private fun LazyListScope.bubbles(
    key: String,
    tools: List<GulpTool>,
    catalog: HomeCatalog,
    firstOrder: Int,
    stars: StarRef,
    onOpen: (GulpTool) -> Unit,
    glide: Glide,
) {
    tools.chunked(2).forEachIndexed { row, pair ->
        item(key = "$key:$row", contentType = "bubbles") {
            Row(
                homeItem().padding(top = if (row == 0) 16.dp else 12.dp).fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                pair.forEachIndexed { col, tool ->
                    GlideBox(tool.id, glide, Modifier.weight(1f).fillMaxHeight()) {
                        SkinToolBubble(
                            tool,
                            catalog.number(tool),
                            order = firstOrder + row * 2 + col,
                            modifier = Modifier.fillMaxSize(),
                            starred = tool.id in stars.ids,
                            onStar = stars.onStar?.let { star -> { star(tool) } },
                        ) { onOpen(tool) }
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/** What Gulp understood of the sentence, next to its logo that swallows it. */
@Composable
private fun WishAnswer(wish: Wish) {
    val terminal = LocalSkin.current == Skin.TERMINAL
    Row(Modifier.fillMaxWidth().staggeredEntrance(0), verticalAlignment = Alignment.CenterVertically) {
        GulpMark(34.dp, loop = false, gulpKey = wish, style = gulpStyle())
        Spacer(Modifier.width(11.dp))
        Text(
            listOfNotNull(wish.answer, wish.setup?.words).joinToString(" "),
            color = Palette.TextPrimary,
            fontSize = 15.sp,
            lineHeight = 20.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

/** What is already set, in the answer. */
private val WishSetup.words: String
    get() = when (this) {
        is WishSetup.Compress -> goal?.let { tr("Réglé pour tenir dans {0} Mo ({1}).", it.bytes / 1_000_000, it.label) } ?: tr("Réglé au plus petit.")
        is WishSetup.Speed -> tr("Réglé sur ×{0}.", if (speed % 1.0 == 0.0) speed.toInt() else speed.toString().replace(".", Lang.decimal))
        is WishSetup.Timer -> tr("Réglé sur {0}.", Timers.words(durationMs))
    }

/** Title of the starred tools: the skin's section title, with a slowly turning star in front. */
@Composable
private fun FavoritesSection(count: Int, order: Int) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        FavoritesGlyph(Modifier.padding(end = 8.dp, top = 4.dp).staggeredEntrance(order, baseDelay = 220))
        Box(Modifier.weight(1f)) { SkinHomeSection(if (count > 1) tr("Favoris · {0}", count) else tr("Favoris"), order = order) }
    }
}

/** No star yet: one line telling where they are, its star turning. */
@Composable
private fun FavoritesHint(order: Int) {
    val terminal = LocalSkin.current == Skin.TERMINAL
    Row(
        Modifier
            .fillMaxWidth()
            .staggeredEntrance(order, baseDelay = 220)
            .clip(RoundedCornerShape(LocalTokens.current.cardRadius))
            .background(Palette.Surface.copy(alpha = 0.6f))
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FavoritesGlyph(size = 16.dp)
        Spacer(Modifier.width(10.dp))
        Text(
            if (terminal) tr("# touche [ ] sur un outil pour l'épingler ici") else tr("Touche l'étoile d'un outil pour l'épingler ici, en haut."),
            color = Palette.TextSecondary,
            fontSize = 13.sp,
            lineHeight = 17.sp,
        )
    }
}

/** Nothing matches: a magnifier that searches left and right, and what to try instead. */
@Composable
private fun HomeEmpty(query: String, category: ToolCategory?, onReset: () -> Unit) {
    val terminal = LocalSkin.current == Skin.TERMINAL
    val transition = rememberInfiniteTransition(label = "emptySearch")
    val t by transition.animateFloat(0f, 1f, infiniteRepeatable(tween(2600, easing = LinearEasing)), label = "emptySearchT")
    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 28.dp)
            .staggeredEntrance(1),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            Icons.Rounded.Search,
            contentDescription = null,
            tint = LocalAccent.current.start,
            modifier = Modifier
                .size(46.dp)
                .graphicsLayer {
                    val a = t * 2f * PI.toFloat()
                    translationX = sin(a) * 14.dp.toPx()
                    translationY = -kotlin.math.abs(cos(a)) * 6.dp.toPx()
                    rotationZ = sin(a) * 12f
                },
        )
        Spacer(Modifier.height(14.dp))
        Text(
            if (query.isBlank()) tr("Aucun outil ici pour l'instant") else tr("Aucun outil pour « {0} »", query.trim()),
            color = Palette.TextPrimary,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = LocalTokens.current.display,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            if (category != null) tr("Essaie un autre mot, ou la catégorie « Tout ».") else tr("Essaie un autre mot, ou une phrase : « {0} ».", Wishes.examples.first()),
            color = Palette.TextSecondary,
            fontSize = 13.5.sp,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(16.dp))
        com.powermaxv2.ytdownloader.ui.TonalButton(
            text = if (terminal) tr("[ TOUT AFFICHER ]") else tr("Tout afficher"),
            icon = null,
            compact = true,
            onClick = onReset,
        )
    }
}

/**
 * The tool shown big at the top of the home screen: the last one used, or the video downloader as long as
 * nothing has been used (or when the last one is gone from this version).
 */
internal fun featuredTool(ready: List<GulpTool>, lastUsedId: String?): GulpTool =
    ready.firstOrNull { it.id == lastUsedId } ?: ready.firstOrNull { it.id == ToolRegistry.DOWNLOADER } ?: ready.first()

/** "1 outil prêt", "3 à venir". */
internal fun readyText(count: Int): String = if (count > 1) tr("{0} outils prêts", count) else tr("{0} outil prêt", count)

internal fun upcomingText(count: Int): String = tr("{0} à venir", count)

/** "1 outil trouvé", "3 outils trouvés", "Aucun outil trouvé". */
internal fun homeCountText(ready: Int, upcoming: Int, doc: DocLook?): String = when {
    doc == null -> "${readyText(ready)} · ${upcomingText(upcoming)}"
    ready > 1 -> tr("{0} outils pour {1}", ready, doc.what)
    else -> tr("{0} outil pour {1}", ready, doc.what)
}

internal fun resultsText(count: Int): String = when (count) {
    0 -> tr("Aucun outil trouvé")
    1 -> tr("1 outil trouvé")
    else -> tr("{0} outils trouvés", count)
}

/** "01", "02"… */
internal fun toolNumber(n: Int): String = n.toString().padStart(2, '0')

/**
 * Slow floating motion (platform logos on the cards): each [index] is out of phase with the previous one,
 * so a row of them ripples like a wave.
 */
@Composable
fun Modifier.bob(index: Int, amplitude: Dp = 3.dp, periodMs: Int = 2400): Modifier {
    // On the home screen every bubble reads the same clock: one animator instead of one per bubble.
    val shared = LocalBobClock.current
    val own = if (shared == null && periodMs > 0) {
        val transition = rememberInfiniteTransition(label = "bob")
        transition.animateFloat(0f, 1f, infiniteRepeatable(tween(periodMs, easing = LinearEasing)), label = "bobPhase")
    } else {
        null
    }
    return graphicsLayer {
        val t = (shared ?: own)?.value ?: 0f
        val angle = (t * 2f * PI.toFloat()) - index * 0.9f
        translationY = sin(angle) * amplitude.toPx()
        rotationZ = sin(angle + 0.6f) * 3f
    }
}

/** The home screen's shared floating clock (0..1 over [BOB_PERIOD_MS]); null elsewhere, where each [bob] runs its own. */
val LocalBobClock = staticCompositionLocalOf<State<Float>?> { null }

private const val BOB_PERIOD_MS = 2400

/** Periodic nudge to the right (arrows of the "Ouvrir" buttons): rests, then a quick double push. */
@Composable
fun Modifier.nudgeRight(distance: Dp = 4.dp, periodMs: Int = 2200): Modifier {
    val transition = rememberInfiniteTransition(label = "nudge")
    val t = transition.animateFloat(0f, 1f, infiniteRepeatable(tween(periodMs, easing = LinearEasing)), label = "nudgeX")
    // Derived: the layer is left alone while the arrow rests.
    val pull by remember(t) {
        derivedStateOf { if (t.value < 0.6f) 0f else sin((t.value - 0.6f) / 0.4f * 2f * PI.toFloat()).coerceAtLeast(0f) }
    }
    return graphicsLayer {
        translationX = pull * distance.toPx()
    }
}
