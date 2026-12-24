package com.powermaxv2.ytdownloader.ui.tools.dossier

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddAPhoto
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CropFree
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.MarkEmailRead
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Rotate90DegreesCw
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.powermaxv2.ytdownloader.core.Skin
import com.powermaxv2.ytdownloader.core.blur.BlurEffect
import com.powermaxv2.ytdownloader.core.blur.FaceSearch
import com.powermaxv2.ytdownloader.core.blur.ZoneShape
import com.powermaxv2.ytdownloader.core.dossier.DossierDraft
import com.powermaxv2.ytdownloader.core.dossier.DossierKind
import com.powermaxv2.ytdownloader.core.dossier.DossierPage
import com.powermaxv2.ytdownloader.core.dossier.DossierPhase
import com.powermaxv2.ytdownloader.core.dossier.DossierPiece
import com.powermaxv2.ytdownloader.core.dossier.DossierPlan
import com.powermaxv2.ytdownloader.core.dossier.DossierStep
import com.powermaxv2.ytdownloader.core.dossier.DossierUiState
import com.powermaxv2.ytdownloader.core.dossier.WeightLimit
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.core.scan.Quad
import com.powermaxv2.ytdownloader.core.scan.ScanFilter
import com.powermaxv2.ytdownloader.ui.AnimatedCheckbox
import com.powermaxv2.ytdownloader.ui.LocalAccent
import com.powermaxv2.ytdownloader.ui.Palette
import com.powermaxv2.ytdownloader.ui.shimmer
import com.powermaxv2.ytdownloader.ui.skin.LocalSkin
import com.powermaxv2.ytdownloader.ui.skin.LocalTokens
import com.powermaxv2.ytdownloader.ui.staggeredEntrance
import com.powermaxv2.ytdownloader.ui.tools.SendTo
import com.powermaxv2.ytdownloader.ui.tools.ToolErrorCard
import com.powermaxv2.ytdownloader.ui.tools.blur.BlurStage
import com.powermaxv2.ytdownloader.ui.tools.blur.EffectTiles
import com.powermaxv2.ytdownloader.ui.tools.blur.ZoneCounter
import com.powermaxv2.ytdownloader.ui.tools.compress.Hint
import com.powermaxv2.ytdownloader.ui.tools.compress.bytes
import com.powermaxv2.ytdownloader.ui.tools.convert.BlockLabel
import com.powermaxv2.ytdownloader.ui.tools.convert.MainButton
import com.powermaxv2.ytdownloader.ui.tools.convert.OptionChips
import com.powermaxv2.ytdownloader.ui.tools.convert.SideButton
import com.powermaxv2.ytdownloader.ui.tools.convert.toolCard
import com.powermaxv2.ytdownloader.ui.tools.scan.CornerEditor
import com.powermaxv2.ytdownloader.ui.tools.scan.PageSheet

/** What makes a different screen: a step, an editor on a page… The envelope stays put while the PDF is being made. */
internal fun screenKey(state: DossierUiState): Any = when (val phase = state.phase) {
    DossierPhase.Loading, DossierPhase.Resume -> phase
    is DossierPhase.Crop, is DossierPhase.Mask -> phase
    DossierPhase.Edit -> state.draft?.step ?: DossierStep.MODEL
    else -> DossierStep.MAKE
}

/** Body of the tool for a [state] (stateless: also drawn by the screenshot tests). */
@Composable
fun ColumnScope.DossierContent(state: DossierUiState, actions: DossierActions) {
    val step = state.draft?.step ?: DossierStep.MODEL
    val phase = state.phase
    if (phase != DossierPhase.Loading && phase != DossierPhase.Resume) {
        val locked = state.draft == null || phase is DossierPhase.Working
        DossierStepper(step, enabled = !locked, onStep = actions.onStep)
    }
    AnimatedVisibility(state.notice != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
        // Kept while the card folds away.
        val text = remember { mutableStateOf("") }
        state.notice?.let { text.value = it }
        NoticeCard(text.value)
    }
    AnimatedContent(
        targetState = state,
        contentKey = ::screenKey,
        transitionSpec = {
            // Steps slide the way the user goes.
            val back = (targetState.draft?.step ?: DossierStep.MODEL) < (initialState.draft?.step ?: DossierStep.MODEL)
            val enter = fadeIn(tween(240, delayMillis = 60)) +
                slideInHorizontally(spring(dampingRatio = 0.8f, stiffness = 300f)) { if (back) -it / 5 else it / 5 }
            enter togetherWith fadeOut(tween(150))
        },
        label = "dossierScreen",
        modifier = Modifier.fillMaxWidth(),
    ) { current ->
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            val draft = current.draft
            when (val shown = current.phase) {
                DossierPhase.Loading -> Box(Modifier.fillMaxWidth().height(180.dp).toolCard().shimmer())
                DossierPhase.Resume -> draft?.let { ResumeStep(current, it, actions) }
                is DossierPhase.Crop -> draft?.page(shown.pageId)?.let { CropStep(current, draft, it, actions) }
                is DossierPhase.Mask -> draft?.page(shown.pageId)?.let { MaskStep(current, draft, it, actions) }
                DossierPhase.Edit -> {
                    if (current.inbox.isNotEmpty() || (current.importing[0L] ?: 0) > 0) InboxCard(current, actions)
                    when (draft?.step) {
                        null, DossierStep.MODEL -> ModelStep(draft, actions)
                        DossierStep.PIECES -> PiecesStep(current, draft, actions)
                        DossierStep.PROTECT -> ProtectStep(current, draft, actions)
                        DossierStep.MAKE -> MakeStep(current, draft, actions)
                    }
                    if (draft != null) EraseButton(draft.pages.size, actions.onErase)
                }
                else -> draft?.let { MakeStep(current, it, actions) }
            }
        }
    }
}

@Composable
private fun NoticeCard(text: String) {
    Text(
        if (LocalSkin.current == Skin.TERMINAL) "! $text" else text,
        color = Palette.TextPrimary,
        fontSize = 13.5.sp,
        lineHeight = 19.sp,
        modifier = Modifier
            .fillMaxWidth()
            .toolCard()
            .background(LocalAccent.current.start.copy(alpha = 0.10f))
            .padding(14.dp),
    )
}

// MARK: - Coming back

@Composable
private fun ResumeStep(state: DossierUiState, draft: DossierDraft, actions: DossierActions) {
    Column(
        Modifier
            .fillMaxWidth()
            .toolCard()
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        DossierEnvelope(state.covers(draft), progress = 0f, closed = false)
        Spacer(Modifier.height(10.dp))
        Title(tr("Tu avais un dossier en cours"))
        Spacer(Modifier.height(4.dp))
        Text(
            "${draft.kind.title} · ${DossierPlan.progressText(draft)} · ${DossierPlan.pagesText(draft.pages.size)}",
            color = Palette.TextSecondary,
            fontSize = 14.sp,
            textAlign = TextAlign.Center,
        )
    }
    MainButton(tr("Reprendre"), icon = Icons.Rounded.Folder, modifier = Modifier.staggeredEntrance(1, baseDelay = 120), onClick = actions.onResume)
    EraseButton(draft.pages.size, actions.onErase)
    Hint(tr("Il est resté dans l'espace privé de Gulp, sur ce téléphone seulement."), modifier = Modifier.padding(horizontal = 8.dp))
}

@Composable
private fun InboxCard(state: DossierUiState, actions: DossierActions) {
    val draft = state.draft
    Column(
        Modifier
            .fillMaxWidth()
            .staggeredEntrance(0)
            .toolCard()
            .background(LocalAccent.current.start.copy(alpha = 0.08f))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (state.inbox.isEmpty()) {
            Text(tr("Lecture des fichiers reçus…"), color = Palette.TextSecondary, fontSize = 14.sp, modifier = Modifier.fillMaxWidth().shimmer())
            return@Column
        }
        Title("${DossierPlan.pagesText(state.inbox.size)} ${if (state.inbox.size > 1) tr("reçues") else tr("reçue")}")
        if (draft == null) {
            Text(tr("Choisis un modèle ci-dessous, tu rangeras ensuite."), color = Palette.TextSecondary, fontSize = 14.sp)
        } else {
            Text(tr("Dans quelle pièce les ranger ?"), color = Palette.TextSecondary, fontSize = 14.sp)
            val choices: List<DossierPiece?> = draft.pieces + if (draft.pieces.size < DossierPlan.MAX_PIECES) listOf(null) else emptyList()
            // Nothing is chosen yet: a value outside the list.
            OptionChips(choices, NO_PIECE, { it?.name ?: tr("+ Nouvelle pièce") }, { actions.onFileInbox(it?.id) })
        }
        SideButton(tr("Ne pas les garder"), Icons.Rounded.DeleteOutline, Modifier.fillMaxWidth(), onClick = actions.onDropInbox)
    }
}

private val NO_PIECE = DossierPiece(-1, "")

// MARK: - 1. Model

@Composable
private fun ModelStep(draft: DossierDraft?, actions: DossierActions) {
    Column(Modifier.staggeredEntrance(0), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        DossierKind.entries.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { kind -> KindTile(kind, kind == draft?.kind, Modifier.weight(1f)) { actions.onKind(kind) } }
            }
        }
    }
    if (draft == null) {
        Hint(
            tr("Choisis pour quoi est ton dossier. Tout se passe sur le téléphone, hors ligne : rien n'est envoyé."),
            modifier = Modifier.padding(horizontal = 8.dp),
        )
        return
    }
    Column(
        Modifier
            .fillMaxWidth()
            .staggeredEntrance(1, baseDelay = 60)
            .toolCard()
            .padding(16.dp),
    ) {
        BlockLabel(tr("Tes pièces"))
        Spacer(Modifier.height(4.dp))
        Hint(tr("Liste indicative, pas un avis juridique : vérifie ce qu'on te demande vraiment. Touche un nom pour le changer."))
        Spacer(Modifier.height(8.dp))
        // As tall as its rows: it only slides them when the order changes.
        LazyColumn(
            state = rememberLazyListState(),
            userScrollEnabled = false,
            modifier = Modifier.fillMaxWidth().height(pieceRow * draft.pieces.size),
        ) {
            itemsIndexed(draft.pieces, key = { _, p -> p.id }) { i, piece ->
                PieceRow(piece, first = i == 0, last = i == draft.pieces.lastIndex, actions, Modifier.animateItem())
            }
        }
        if (draft.pieces.size < DossierPlan.MAX_PIECES) {
            Spacer(Modifier.height(8.dp))
            AddPieceField(actions.onAddPiece)
        }
    }
    MainButton(
        tr("Ajouter mes papiers"),
        icon = Icons.AutoMirrored.Rounded.ArrowForward,
        enabled = draft.pieces.isNotEmpty(),
        modifier = Modifier.staggeredEntrance(2, baseDelay = 80),
    ) { actions.onStep(DossierStep.PIECES) }
}

@Composable
private fun AddPieceField(onAdd: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    val add = {
        if (text.isNotBlank()) onAdd(text)
        text = ""
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        LineField(text, tr("Ajouter une pièce"), { text = it.take(DossierPlan.MAX_NAME) }, Modifier.weight(1f), onDone = add)
        Spacer(Modifier.width(8.dp))
        SquareButton(Icons.Rounded.Add, tr("Ajouter cette pièce"), enabled = text.isNotBlank(), filled = true, onClick = add)
    }
}

// MARK: - 2. Pieces

@Composable
private fun PiecesStep(state: DossierUiState, draft: DossierDraft, actions: DossierActions) {
    ProgressCard(draft, Modifier.staggeredEntrance(0))
    draft.pieces.forEachIndexed { i, piece ->
        Column(
            Modifier
                .fillMaxWidth()
                .staggeredEntrance(i + 1, key = piece.id, baseDelay = 40)
                .toolCard()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AnimatedCheckbox(piece.ready)
                Spacer(Modifier.width(12.dp))
                Text(
                    piece.name,
                    color = Palette.TextPrimary,
                    fontSize = 16.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (piece.ready) Text(DossierPlan.pagesText(piece.pages.size), color = Palette.TextSecondary, fontSize = 13.sp)
            }
            val importing = state.importing[piece.id] ?: 0
            AnimatedVisibility(piece.ready || importing > 0, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                PageStrip(piece.pages, state.thumbs, tr("Retoucher"), importing, onOpen = actions.onOpenPage)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PieceButton(tr("Photo"), Icons.Rounded.AddAPhoto, tr("Photographier : {0}", piece.name), Modifier.weight(1f)) { actions.onShoot(piece.id) }
                PieceButton(tr("Images, PDF"), Icons.Rounded.PhotoLibrary, tr("Choisir des fichiers : {0}", piece.name), Modifier.weight(1.25f)) {
                    actions.onPick(piece.id)
                }
            }
        }
    }
    MainButton(
        tr("Protéger mes papiers"),
        subtitle = if (draft.pages.isEmpty()) tr("Ajoute d'abord une page") else tr("Masquer un numéro, marquer une copie"),
        icon = Icons.AutoMirrored.Rounded.ArrowForward,
        enabled = draft.pages.isNotEmpty() && !state.reading,
    ) { actions.onStep(DossierStep.PROTECT) }
    Hint(tr("Les photos prises ici ne vont pas dans la Galerie."), modifier = Modifier.padding(horizontal = 8.dp))
}

@Composable
private fun CropStep(state: DossierUiState, draft: DossierDraft, page: DossierPage, actions: DossierActions) {
    val piece = draft.pieceOf(page.id) ?: return
    val place = piece.pages.indexOfFirst { it.id == page.id }
    PageTitle(piece, place)
    val framed = !page.pdf && page.zones.isEmpty()
    if (framed) {
        CornerEditor(
            photo = state.editorImage,
            aspect = page.width / page.height,
            quad = page.quad,
            rotation = page.rotation,
            onQuad = { actions.onQuad(page.id, it) },
        )
        Hint(
            if (page.quad == Quad.FULL) tr("Tire les coins sur ceux de la feuille.") else tr("Le cadre n'est pas juste ? Déplace un coin."),
            modifier = Modifier.padding(horizontal = 6.dp),
        )
    } else {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            PageSheet(state.thumbs[page.id], Modifier.heightIn(max = 340.dp))
        }
        if (page.zones.isNotEmpty() && !page.pdf) {
            Hint(
                tr("Pour recadrer, retire d'abord ce qui est masqué : sinon les zones ne tomberaient plus au bon endroit."),
                modifier = Modifier.padding(horizontal = 6.dp),
            )
            SideButton(tr("Retirer les zones masquées"), null, Modifier.fillMaxWidth()) { actions.onClearZones(page.id) }
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        LabelledTool(Icons.Rounded.Rotate90DegreesCw, tr("Tourner"), Modifier.weight(1f)) { actions.onRotate(page.id) }
        if (framed && page.detected != null) LabelledTool(Icons.Rounded.AutoFixHigh, tr("Cadre auto"), Modifier.weight(1f)) { actions.onAutoQuad(page.id) }
        if (framed) LabelledTool(Icons.Rounded.CropFree, tr("Tout garder"), Modifier.weight(1f)) { actions.onFullQuad(page.id) }
        LabelledTool(Icons.Rounded.DeleteOutline, tr("Retirer"), Modifier.weight(1f), danger = true) { actions.onRemovePage(page.id) }
    }
    if (!page.pdf) {
        Row(
            Modifier
                .fillMaxWidth()
                .toolCard()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (framed) {
                Box(Modifier.size(84.dp, 112.dp), contentAlignment = Alignment.Center) { PageSheet(state.thumbs[page.id]) }
                Spacer(Modifier.width(14.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                BlockLabel(tr("Nettoyage"))
                OptionChips(ScanFilter.entries, page.filter, { it.label }, { actions.onFilter(page.id, it) })
            }
        }
    }
    if (piece.pages.size > 1) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SideButton(tr("Plus tôt"), Icons.AutoMirrored.Rounded.KeyboardArrowLeft, Modifier.weight(1f)) { actions.onMovePage(page.id, -1) }
            SideButton(tr("Plus tard"), Icons.AutoMirrored.Rounded.KeyboardArrowRight, Modifier.weight(1f)) { actions.onMovePage(page.id, 1) }
        }
    }
    MainButton(tr("C'est bon"), icon = Icons.Rounded.Check, onClick = actions.onCloseEditor)
    SideButton(tr("Photographier la page suivante"), Icons.Rounded.AddAPhoto, Modifier.fillMaxWidth()) {
        actions.onCloseEditor()
        actions.onShoot(piece.id)
    }
}

/** "Pièce d'identité", then "Page 1 sur 2". */
@Composable
private fun PageTitle(piece: DossierPiece, place: Int) {
    Column(Modifier.padding(horizontal = 4.dp)) {
        Title(piece.name, TextAlign.Start)
        Text(tr("Page {0} sur {1}", place + 1, piece.pages.size), color = Palette.TextSecondary, fontSize = 13.5.sp)
    }
}

// MARK: - 3. Protect

@Composable
private fun ProtectStep(state: DossierUiState, draft: DossierDraft, actions: DossierActions) {
    Column(
        Modifier
            .fillMaxWidth()
            .staggeredEntrance(0)
            .toolCard()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BlockLabel(tr("Filigrane"))
        LineField(draft.stampText, DossierPlan.stampText(draft.kind), actions.onStampText)
        SwitchLine(tr("Ajouter la date"), tr("{0}, sur chaque copie marquée", state.date), draft.stampDate, actions.onStampDate)
        Hint(tr("Écris à qui tu l'envoies : une copie marquée se réutilise moins facilement."))
    }
    draft.pieces.filter { it.ready }.forEachIndexed { i, piece ->
        Column(
            Modifier
                .fillMaxWidth()
                .staggeredEntrance(i + 1, key = piece.id, baseDelay = 60)
                .toolCard()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SwitchLine(piece.name, if (piece.watermark) tr("Marquée du filigrane") else tr("Sans filigrane"), piece.watermark, bold = true) {
                actions.onWatermark(piece.id, it)
            }
            PageStrip(piece.pages, state.thumbs, tr("Masquer"), 0, large = true, onOpen = actions.onOpenMask)
        }
    }
    if (draft.pages.isEmpty()) {
        Hint(tr("Aucune page pour l'instant : ajoute-en à l'étape Pièces."), modifier = Modifier.padding(horizontal = 8.dp))
    } else {
        Hint(
            tr("Touche une page pour masquer un numéro. Une page masquée ou marquée devient une image : ce qui est dessous n'est plus dans le PDF."),
            modifier = Modifier.padding(horizontal = 8.dp),
        )
    }
    MainButton(
        tr("Préparer l'envoi"),
        icon = Icons.AutoMirrored.Rounded.ArrowForward,
        enabled = draft.pages.isNotEmpty(),
    ) { actions.onStep(DossierStep.MAKE) }
}

@Composable
private fun MaskStep(state: DossierUiState, draft: DossierDraft, page: DossierPage, actions: DossierActions) {
    val piece = draft.pieceOf(page.id) ?: return
    PageTitle(piece, piece.pages.indexOfFirst { it.id == page.id })
    Column(
        Modifier
            .fillMaxWidth()
            .toolCard()
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val image = state.editorImage ?: state.thumbs[page.id]
        BlurStage(
            preview = state.editorImage,
            aspect = image?.let { it.width.toFloat() / it.height } ?: 0.7f,
            zones = page.zones,
            selected = state.selectedZone,
            searching = false,
            busy = false,
            actions = actions.stage,
        )
        ZoneCounter(page.zones.size, FaceSearch.Idle)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SideButton(tr("Annuler"), Icons.AutoMirrored.Rounded.Undo, Modifier.weight(1f), onClick = actions.stage.onUndo)
            state.selectedZone?.let { zone ->
                SideButton(tr("Retirer"), Icons.Rounded.DeleteOutline, Modifier.weight(1f)) { actions.stage.onDelete(zone) }
            }
        }
    }
    MainButton(tr("C'est bon"), icon = Icons.Rounded.Check, onClick = actions.onCloseEditor)
    val pages = draft.pages
    val at = pages.indexOfFirst { it.id == page.id }
    if (pages.size > 1) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SideButton(tr("Précédente"), Icons.AutoMirrored.Rounded.KeyboardArrowLeft, Modifier.weight(1f)) {
                pages.getOrNull(at - 1)?.let { actions.onOpenMask(it.id) }
            }
            SideButton(tr("Suivante"), Icons.AutoMirrored.Rounded.KeyboardArrowRight, Modifier.weight(1f)) {
                pages.getOrNull(at + 1)?.let { actions.onOpenMask(it.id) }
            }
        }
    }
    Column(
        Modifier
            .fillMaxWidth()
            .toolCard()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BlockLabel(tr("Masquer avec"))
        EffectTiles(page.effect, actions.onEffect)
        if (page.effect == BlurEffect.BAR) {
            Hint(tr("Noir opaque : rien ne reste dessous."))
        } else {
            Hint(tr("Un flou ou des pixels se devinent parfois. Pour un numéro, garde le noir."), warning = true)
        }
        BlockLabel(tr("Forme"))
        val shape = page.zones.firstOrNull { it.id == state.selectedZone }?.shape ?: state.zoneShape
        OptionChips(ZoneShape.entries, shape, { it.label }, actions.onShape)
    }
    if (page.pdf) {
        Hint(
            tr("Avec une zone masquée, toutes les pages de ce PDF deviennent des images : leur texte ne se copiera plus."),
            modifier = Modifier.padding(horizontal = 8.dp),
        )
    }
}

// MARK: - 4. Make

/** The last step, the work and the result: one screen, so the envelope fills then closes without a cut. */
@Composable
private fun MakeStep(state: DossierUiState, draft: DossierDraft, actions: DossierActions) {
    val phase = state.phase
    Column(
        Modifier
            .fillMaxWidth()
            .toolCard()
            .padding(horizontal = 16.dp, vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        DossierEnvelope(
            state.covers(draft),
            progress = when (phase) {
                is DossierPhase.Working -> phase.progress
                is DossierPhase.Done -> 1f
                else -> 0f
            },
            closed = phase is DossierPhase.Done,
        )
        Spacer(Modifier.height(12.dp))
        AnimatedContent(
            targetState = phase,
            contentKey = { it::class },
            transitionSpec = { fadeIn(tween(240, delayMillis = 80)) togetherWith fadeOut(tween(120)) },
            label = "dossierMake",
        ) { shown ->
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                when (shown) {
                    is DossierPhase.Working -> {
                        Title(tr("Je range tes papiers…"))
                        Spacer(Modifier.height(4.dp))
                        Text(shown.text, color = Palette.TextSecondary, fontSize = 13.5.sp)
                    }
                    is DossierPhase.Done -> DoneText(shown)
                    else -> {
                        Title(if (draft.missing.isEmpty()) tr("Tout y est") else DossierPlan.progressText(draft))
                        Spacer(Modifier.height(4.dp))
                        Text(
                            if (draft.missing.isEmpty()) DossierPlan.pagesText(draft.pages.size) else tr("Sans : {0}", draft.missing.joinToString(", ") { it.name }),
                            color = Palette.TextSecondary,
                            fontSize = 13.5.sp,
                            lineHeight = 18.sp,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
    when (phase) {
        is DossierPhase.Working -> SideButton(tr("Annuler"), null, Modifier.fillMaxWidth(), onClick = actions.onCancel)
        is DossierPhase.Done -> DoneButtons(draft, phase, actions)
        is DossierPhase.Failed -> {
            ToolErrorCard(phase.message, phase.debug, title = tr("Le PDF n'a pas été créé"))
            MainButton(tr("Réessayer"), icon = Icons.Rounded.Refresh, onClick = actions.onMake)
            SideButton(tr("Modifier"), Icons.Rounded.Edit, Modifier.fillMaxWidth(), onClick = actions.onBack)
        }
        else -> MakeOptions(state, draft, actions)
    }
}

@Composable
private fun MakeOptions(state: DossierUiState, draft: DossierDraft, actions: DossierActions) {
    Column(
        Modifier
            .fillMaxWidth()
            .staggeredEntrance(1, baseDelay = 60)
            .toolCard()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SwitchLine(tr("Page de garde"), tr("Le titre, la date et la liste des pièces"), draft.cover, onChange = actions.onCover)
        BlockLabel(tr("Poids maximum"))
        OptionChips(WeightLimit.entries, draft.limit, { it.label }, actions.onLimit)
        if (draft.limit != WeightLimit.NONE) Hint(tr("Gulp allège les pages tant qu'elles restent lisibles, et te dit si la limite est tenue."))
        BlockLabel(tr("Nom du fichier"))
        LineField(draft.name, DossierPlan.defaultName(draft, state.date), actions.onName, suffix = ".pdf")
    }
    MainButton(
        tr("Fabriquer mon dossier"),
        subtitle = if (draft.pages.isEmpty()) tr("Ajoute d'abord une page") else tr("Un PDF de {0}", DossierPlan.pagesText(DossierPlan.pageCount(draft))),
        icon = Icons.Rounded.MarkEmailRead,
        enabled = draft.pages.isNotEmpty() && !state.reading,
        modifier = Modifier.staggeredEntrance(2, baseDelay = 80),
        onClick = actions.onMake,
    )
}

@Composable
private fun DoneText(done: DossierPhase.Done) {
    val verdict = done.verdict
    Title(tr("Dossier prêt"))
    Spacer(Modifier.height(4.dp))
    Text(
        tr("{0} · {1} · dans {2}", DossierPlan.pagesText(done.pages), bytes(verdict.size), done.saved.location),
        color = Palette.TextSecondary,
        fontSize = 13.5.sp,
        textAlign = TextAlign.Center,
    )
    Spacer(Modifier.height(2.dp))
    Text(done.saved.name, color = Palette.TextPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
    if (verdict.limit == WeightLimit.NONE) return
    Spacer(Modifier.height(12.dp))
    val tint = if (verdict.reached) Palette.Success else Palette.Danger
    Text(
        if (verdict.reached) {
            tr("Sous la limite de {0}", verdict.limit.label)
        } else {
            tr("Au-dessus de la limite de {0}. Plus léger, les pages deviendraient illisibles : retire des pages ou envoie-le en deux fois.", verdict.limit.label)
        },
        color = if (verdict.reached) tint else Palette.TextPrimary,
        fontSize = 13.5.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.SemiBold,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .clip(RoundedCornerShape(LocalTokens.current.fieldRadius))
            .background(tint.copy(alpha = 0.12f))
            .padding(horizontal = 14.dp, vertical = 9.dp),
    )
}

@Composable
private fun DoneButtons(draft: DossierDraft, done: DossierPhase.Done, actions: DossierActions) {
    MainButton(tr("Partager"), icon = Icons.Rounded.Share, modifier = Modifier.staggeredEntrance(1, baseDelay = 300)) { actions.onShare(done.saved) }
    Row(Modifier.fillMaxWidth().staggeredEntrance(2, baseDelay = 300), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SideButton(tr("Ouvrir"), Icons.Rounded.OpenInNew, Modifier.weight(1f)) { actions.onOpen(done.saved) }
        SideButton(tr("Modifier"), Icons.Rounded.Edit, Modifier.weight(1f), onClick = actions.onBack)
    }
    SendTo(listOf(done.saved))
    if (done.redrawn > 0) {
        val became = if (done.redrawn > 1) tr("sont devenues des images") else tr("est devenue une image")
        Hint(
            tr("{0} de PDF {1} : le texte ne s'y copie plus.", DossierPlan.pagesText(done.redrawn), became),
            modifier = Modifier.padding(horizontal = 8.dp),
        )
    }
    Hint(
        tr("Tes papiers restent dans l'espace privé de Gulp pour une prochaine fois. Le PDF, lui, est dans tes fichiers : l'effacement ne le touche pas."),
        modifier = Modifier.padding(horizontal = 8.dp),
    )
    EraseButton(draft.pages.size, actions.onErase)
}

@Composable
internal fun Title(text: String, align: TextAlign = TextAlign.Center) {
    Text(
        if (LocalSkin.current == Skin.TERMINAL) text.uppercase() else text,
        color = Palette.TextPrimary,
        fontSize = if (LocalSkin.current == Skin.TERMINAL) 18.sp else 21.sp,
        lineHeight = 26.sp,
        fontWeight = FontWeight.ExtraBold,
        fontFamily = LocalTokens.current.display,
        textAlign = align,
    )
}

/** The first pages, for the sheets that go into the envelope. */
private fun DossierUiState.covers(draft: DossierDraft): List<android.graphics.Bitmap?> =
    // One page per piece first: the sheets look different from each other.
    (draft.pieces.mapNotNull { it.pages.firstOrNull() } + draft.pages).distinctBy { it.id }.take(ENVELOPE_SHEETS).map { thumbs[it.id] }
