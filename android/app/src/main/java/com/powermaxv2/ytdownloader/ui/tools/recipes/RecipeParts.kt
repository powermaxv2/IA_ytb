package com.powermaxv2.ytdownloader.ui.tools.recipes

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.runtime.State
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.powermaxv2.ytdownloader.core.SavedFile
import com.powermaxv2.ytdownloader.core.Skin
import com.powermaxv2.ytdownloader.core.collage.CollageFormat
import com.powermaxv2.ytdownloader.core.collage.CollageLayout
import com.powermaxv2.ytdownloader.core.compress.Level
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.core.recipes.DraftStep
import com.powermaxv2.ytdownloader.core.recipes.FileState
import com.powermaxv2.ytdownloader.core.recipes.Recipe
import com.powermaxv2.ytdownloader.core.recipes.RecipeDraft
import com.powermaxv2.ytdownloader.core.recipes.RecipeFailure
import com.powermaxv2.ytdownloader.core.recipes.RecipeInput
import com.powermaxv2.ytdownloader.core.recipes.RecipePhase
import com.powermaxv2.ytdownloader.core.recipes.RecipePlan
import com.powermaxv2.ytdownloader.core.recipes.RecipeStep
import com.powermaxv2.ytdownloader.core.recipes.StampStrength
import com.powermaxv2.ytdownloader.core.recipes.StepType
import com.powermaxv2.ytdownloader.core.recipes.Stuff
import com.powermaxv2.ytdownloader.core.recipes.WipeScope
import com.powermaxv2.ytdownloader.core.resize.CropRatio
import com.powermaxv2.ytdownloader.core.resize.SidePreset
import com.powermaxv2.ytdownloader.core.speed.SpeedPlan
import com.powermaxv2.ytdownloader.core.speed.SpeedSound
import com.powermaxv2.ytdownloader.core.watermark.Watermark
import com.powermaxv2.ytdownloader.core.watermark.WatermarkMode
import com.powermaxv2.ytdownloader.ui.IconBadge
import com.powermaxv2.ytdownloader.ui.LocalAccent
import com.powermaxv2.ytdownloader.ui.Palette
import com.powermaxv2.ytdownloader.ui.bounceClick
import com.powermaxv2.ytdownloader.ui.shimmer
import com.powermaxv2.ytdownloader.ui.skin.LocalSkin
import com.powermaxv2.ytdownloader.ui.skin.LocalTokens
import com.powermaxv2.ytdownloader.ui.staggeredEntrance
import com.powermaxv2.ytdownloader.ui.tools.compress.SwitchRow
import com.powermaxv2.ytdownloader.ui.tools.convert.BlockLabel
import com.powermaxv2.ytdownloader.ui.tools.convert.OptionChips
import com.powermaxv2.ytdownloader.ui.tools.convert.SideButton
import com.powermaxv2.ytdownloader.ui.tools.convert.TerminalProgress
import com.powermaxv2.ytdownloader.ui.tools.convert.toolCard
import com.powermaxv2.ytdownloader.ui.tools.dossier.LineField
import com.powermaxv2.ytdownloader.ui.tools.dossier.SquareButton
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

// Pieces of the Recettes: the pipe the files run through, the recipe cards and the steps being written.

internal val StepType.icon: ImageVector
    get() = when (this) {
        StepType.RESIZE -> Icons.Rounded.AspectRatio
        StepType.WIPE -> Icons.Rounded.AutoFixHigh
        StepType.WATERMARK -> Icons.Rounded.WaterDrop
        StepType.LIGHTEN -> Icons.Rounded.Compress
        StepType.CONVERT_PHOTO -> Icons.Rounded.SwapHoriz
        StepType.COLLAGE -> Icons.Rounded.Dashboard
        StepType.TO_PDF -> Icons.Rounded.PictureAsPdf
        StepType.TO_IMAGES -> Icons.Rounded.Image
        StepType.SPEED -> Icons.Rounded.Speed
        StepType.MUTE -> Icons.Rounded.VolumeOff
        StepType.CONVERT_VIDEO -> Icons.Rounded.SwapHoriz
        StepType.EXTRACT_SOUND -> Icons.Rounded.MusicNote
        StepType.CONVERT_SOUND -> Icons.Rounded.GraphicEq
    }

internal val Stuff.icon: ImageVector
    get() = when (this) {
        Stuff.PHOTO -> Icons.Rounded.Image
        Stuff.PDF -> Icons.Rounded.PictureAsPdf
        Stuff.VIDEO -> Icons.Rounded.VideoFile
        Stuff.SOUND -> Icons.Rounded.MusicNote
    }

/**
 * The pipe: what goes in, the steps, what comes out. [at] (0 = at the entrance, 1 = out) fills it as the work goes;
 * null when nothing runs, and then it stands still.
 */
@Composable
internal fun Pipe(recipe: Recipe, modifier: Modifier = Modifier, at: State<Float>? = null, big: Boolean = false) {
    val accent = LocalAccent.current.start
    val terminal = LocalSkin.current == Skin.TERMINAL
    val wall = Palette.TextPrimary.copy(alpha = 0.1f)
    val out = remember(recipe) { RecipePlan.flows(recipe.input, recipe.steps).last().stuff }
    val icons = listOf(recipe.input.icon) + recipe.steps.map { it.type.icon } + out.icon
    val gulp = if (at == null) null else rememberInfiniteTransition(label = "pipe").animateFloat(0f, 1f, infiniteRepeatable(tween(1100, easing = LinearEasing)), label = "pipeGulp")
    val height = if (big) 56.dp else 40.dp
    Row(
        modifier
            .fillMaxWidth()
            .height(height)
            .semantics { contentDescription = recipe.steps.joinToString(tr(", puis ")) { it.type.label } }
            .drawBehind {
                val cell = size.width / icons.size
                val y = size.height / 2
                val from = cell / 2
                val to = size.width - cell / 2
                drawLine(wall, Offset(from, y), Offset(to, y), (if (big) 10.dp else 6.dp).toPx(), if (terminal) StrokeCap.Butt else StrokeCap.Round)
                if (at != null && gulp != null) {
                    val x = from + (to - from) * at.value.coerceIn(0f, 1f)
                    if (x > from) drawLine(accent, Offset(from, y), Offset(x, y), 10.dp.toPx(), if (terminal) StrokeCap.Butt else StrokeCap.Round)
                    // The bulge of a file going down, up to where the work is.
                    val bulge = from + (x - from) * gulp.value
                    val r = (9f + 3f * sin(gulp.value * PI.toFloat())).dp.toPx()
                    drawCircle(accent, r, Offset(bulge, y), alpha = 1f - gulp.value * 0.4f)
                }
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icons.forEachIndexed { i, icon ->
            val end = i == 0 || i == icons.lastIndex
            val shape = RoundedCornerShape(if (terminal) 3.dp else if (end) 50.dp else 11.dp)
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                Box(
                    Modifier
                        .size(if (big) 40.dp else 32.dp)
                        .graphicsLayer {
                            // The step at work swells.
                            val near = if (at == null) 0f else (1f - abs(at.value * icons.lastIndex - i)).coerceIn(0f, 1f)
                            scaleX = 1f + 0.18f * near
                            scaleY = 1f + 0.18f * near
                        }
                        .clip(shape)
                        .background(if (end) accent else Palette.Surface2)
                        .border(1.dp, if (end) accent else Palette.Stroke, shape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(icon, contentDescription = null, tint = if (end) Palette.OnAccent else Palette.TextPrimary, modifier = Modifier.size(if (big) 21.dp else 17.dp))
                }
            }
        }
    }
}

/** A recipe of the list. [refusal]: why it cannot take the files waiting. */
@Composable
internal fun RecipeCard(recipe: Recipe, refusal: String?, order: Int, actions: RecipeActions) {
    val terminal = LocalSkin.current == Skin.TERMINAL
    Column(
        Modifier
            .fillMaxWidth()
            .staggeredEntrance(order, baseDelay = 60)
            .graphicsLayer { alpha = if (refusal == null) 1f else 0.55f }
            .toolCard()
            .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .bounceClick(enabled = refusal == null) { actions.onRun(recipe) }
                .semantics(mergeDescendants = true) { role = Role.Button },
        ) {
            Text(
                if (terminal) recipe.name.uppercase() else recipe.name,
                color = Palette.TextPrimary,
                fontSize = 19.sp,
                fontWeight = FontWeight.ExtraBold,
                fontFamily = LocalTokens.current.display,
            )
            Text(refusal ?: RecipePlan.outcome(recipe), color = Palette.TextSecondary, fontSize = 13.sp, lineHeight = 17.sp)
            Spacer(Modifier.height(12.dp))
            Pipe(recipe)
            Spacer(Modifier.height(8.dp))
            Text(
                recipe.steps.joinToString(if (terminal) " | " else ", ") { it.type.label.replaceFirstChar(Char::lowercase) }.replaceFirstChar { it.uppercase() },
                color = Palette.TextSecondary,
                fontSize = 13.sp,
                lineHeight = 17.sp,
            )
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier
                    .bounceClick(enabled = refusal == null) { actions.onRun(recipe) }
                    .heightIn(min = 48.dp)
                    .padding(end = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = LocalAccent.current.start, modifier = Modifier.size(24.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (terminal) tr("LANCER") else tr("Lancer"), color = LocalAccent.current.start, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.weight(1f))
            SquareButton(Icons.Rounded.Edit, tr("Modifier {0}", recipe.name), bare = true) { actions.onEdit(recipe.id) }
            SquareButton(Icons.Rounded.ContentCopy, tr("Dupliquer {0}", recipe.name), bare = true) { actions.onDuplicate(recipe.id) }
            SquareButton(Icons.Rounded.DeleteOutline, tr("Supprimer {0}", recipe.name), bare = true) { actions.onDelete(recipe.id) }
        }
    }
}

/** The files waiting for a recipe. */
@Composable
internal fun OfferedCard(files: List<RecipeInput>, onDrop: () -> Unit) {
    val stuff = files.first().stuff
    Row(Modifier.fillMaxWidth().staggeredEntrance(0).toolCard().padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconBadge((stuff ?: Stuff.PHOTO).icon, size = 44.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            val same = files.all { it.stuff == stuff }
            Text(if (same && stuff != null) stuff.count(files.size) else tr("{0} fichiers", files.size), color = Palette.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Text(tr("Touche une recette pour les avaler."), color = Palette.TextSecondary, fontSize = 13.sp)
        }
        SquareButton(Icons.Rounded.Close, tr("Retirer les fichiers"), bare = true, onClick = onDrop)
    }
}

@Composable
internal fun UndoCard(name: String, onUndo: () -> Unit) {
    Row(Modifier.fillMaxWidth().staggeredEntrance(0).toolCard().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(tr("« {0} » supprimée.", name), color = Palette.TextPrimary, fontSize = 14.sp, modifier = Modifier.weight(1f).padding(vertical = 14.dp))
        Text(
            tr("Annuler"),
            color = LocalAccent.current.start,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.bounceClick(onClick = onUndo).padding(horizontal = 12.dp, vertical = 14.dp),
        )
    }
}

@Composable
internal fun LeaveCard(actions: RecipeActions) {
    Column(Modifier.fillMaxWidth().staggeredEntrance(0).toolCard().padding(16.dp)) {
        Text(tr("Quitter sans enregistrer ?"), color = Palette.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Text(tr("Tes changements seront perdus."), color = Palette.TextSecondary, fontSize = 13.5.sp)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SideButton(tr("Quitter"), null, Modifier.weight(1f)) { actions.onLeave(true) }
            SideButton(tr("Continuer"), null, Modifier.weight(1f), onClick = actions.onStay)
        }
    }
}

// MARK: - Writing a recipe

/** The steps, top to bottom, joined by a pipe; a step opens on its settings. */
@Composable
internal fun StepList(draft: RecipeDraft, actions: RecipeActions) {
    var open by remember { mutableStateOf<Long?>(null) }
    val problems = remember(draft.input, draft.steps) { draft.problems.associate { it.index to it.reason } }
    Column(Modifier.fillMaxWidth().staggeredEntrance(1).toolCard().padding(horizontal = 16.dp, vertical = 8.dp)) {
        draft.items.forEachIndexed { i, item ->
            key(item.key) {
                StepRow(
                    item,
                    problem = problems[i],
                    open = open == item.key,
                    canUp = RecipePlan.moveRefusal(draft.input, draft.steps, i, i - 1) == null,
                    canDown = RecipePlan.moveRefusal(draft.input, draft.steps, i, i + 1) == null,
                    last = i == draft.items.lastIndex,
                    onToggle = { open = if (open == item.key) null else item.key },
                    onMove = { actions.onMoveStep(i, i + it) },
                    actions,
                )
            }
        }
    }
}

@Composable
private fun StepRow(
    item: DraftStep,
    problem: String?,
    open: Boolean,
    canUp: Boolean,
    canDown: Boolean,
    last: Boolean,
    onToggle: () -> Unit,
    onMove: (Int) -> Unit,
    actions: RecipeActions,
) {
    val step = item.step
    val wall = Palette.TextPrimary.copy(alpha = 0.1f)
    val settable = step != RecipeStep.Mute
    Column(
        Modifier
            .fillMaxWidth()
            .drawBehind { if (!last) drawLine(wall, Offset(20.dp.toPx(), 52.dp.toPx()), Offset(20.dp.toPx(), size.height + 12.dp.toPx()), 5.dp.toPx(), StrokeCap.Round) }
            .padding(vertical = 6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier
                    .weight(1f)
                    .bounceClick(enabled = settable, pressedScale = 0.98f, onClick = onToggle)
                    .semantics(mergeDescendants = true) { role = Role.Button }
                    .heightIn(min = 52.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconBadge(step.type.icon, size = 40.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(step.type.label, color = Palette.TextPrimary, fontSize = 15.5.sp, fontWeight = FontWeight.Bold)
                    step.summary?.let { Text(it, color = Palette.TextSecondary, fontSize = 12.5.sp, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                }
                if (settable) Icon(Icons.Rounded.Tune, contentDescription = tr("Régler"), tint = if (open) LocalAccent.current.start else Palette.TextTertiary, modifier = Modifier.padding(horizontal = 6.dp).size(20.dp))
            }
            SquareButton(Icons.Rounded.DeleteOutline, tr("Retirer {0}", step.type.label), bare = true) { actions.onRemoveStep(item.key) }
        }
        if (problem != null) Text(problem, color = Palette.Danger, fontSize = 13.sp, lineHeight = 17.sp, modifier = Modifier.padding(start = 52.dp, bottom = 4.dp))
        AnimatedVisibility(open, enter = expandVertically(spring(dampingRatio = 0.85f, stiffness = 420f)) + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Column(Modifier.padding(start = 52.dp, top = 6.dp, bottom = 6.dp)) {
                StepSettings(step) { actions.onStep(item.key, it) }
                Row {
                    SquareButton(Icons.Rounded.KeyboardArrowUp, tr("Avancer {0}", step.type.label), enabled = canUp, bare = true) { onMove(-1) }
                    SquareButton(Icons.Rounded.KeyboardArrowDown, tr("Reculer {0}", step.type.label), enabled = canDown, bare = true) { onMove(1) }
                }
            }
        }
    }
}

/** The settings of [step]; choosing one hands back the step changed. */
@Composable
private fun StepSettings(step: RecipeStep, onChange: (RecipeStep) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        when (step) {
            is RecipeStep.Resize -> {
                BlockLabel(tr("Plus grand côté"))
                OptionChips(SidePreset.entries, step.side, { it.label }, { onChange(step.copy(side = it)) })
                BlockLabel(tr("Forme"))
                OptionChips(CropRatio.entries, step.crop, { it.label }, { onChange(step.copy(crop = it)) })
            }
            is RecipeStep.Wipe -> OptionChips(WipeScope.entries, step.scope, { it.label }, { onChange(step.copy(scope = it)) })
            is RecipeStep.Stamp -> {
                LineField(step.text, Watermark.DEFAULT_TEXT, { onChange(step.copy(text = it.take(Watermark.MAX_TEXT))) }, Modifier.fillMaxWidth())
                OptionChips(StampStrength.entries, step.strength, { it.label }, { onChange(step.copy(strength = it)) })
                OptionChips(WatermarkMode.entries, step.mode, { it.label }, { onChange(step.copy(mode = it)) })
                SwitchRow(tr("Ajouter la date"), tr("Celle du jour où la recette tourne"), step.withDate) { onChange(step.copy(withDate = it)) }
            }
            is RecipeStep.Lighten -> OptionChips(Level.entries, step.level, { it.label }, { onChange(step.copy(level = it)) })
            is RecipeStep.ConvertPhoto -> OptionChips(RecipeStep.PHOTO_TARGETS, step.target, { it.label }, { onChange(step.copy(target = it)) })
            is RecipeStep.MakeCollage -> {
                OptionChips(CollageLayout.entries, step.layout, { it.label }, { onChange(step.copy(layout = it)) })
                OptionChips(CollageFormat.entries, step.format, { it.label }, { onChange(step.copy(format = it)) })
            }
            is RecipeStep.ToPdf -> OptionChips(listOf(false, true), step.each, { if (it) tr("Un par photo") else tr("Un seul PDF") }, { onChange(step.copy(each = it)) })
            is RecipeStep.ToImages -> OptionChips(RecipeStep.PAGE_TARGETS, step.target, { it.label }, { onChange(step.copy(target = it)) })
            is RecipeStep.Speed -> {
                OptionChips(SpeedPlan.SPEEDS, step.speed, SpeedPlan::label, { onChange(step.copy(speed = it)) })
                OptionChips(SpeedSound.entries, step.sound, { it.label }, { onChange(step.copy(sound = it)) })
            }
            RecipeStep.Mute -> Unit
            is RecipeStep.ConvertVideo -> {
                OptionChips(RecipeStep.VIDEO_TARGETS, step.target, { it.label }, { onChange(step.copy(target = it)) })
                OptionChips(RecipeStep.RESOLUTIONS, step.resolution, { it.label }, { onChange(step.copy(resolution = it)) })
            }
            is RecipeStep.ExtractSound -> OptionChips(RecipeStep.SOUND_TARGETS, step.target, { it.label }, { onChange(step.copy(target = it)) })
            is RecipeStep.ConvertSound -> OptionChips(RecipeStep.SOUND_TARGETS, step.target, { it.label }, { onChange(step.copy(target = it)) })
        }
    }
}

/** The steps that can come next. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AddStepCard(possible: List<StepType>, first: Boolean, onAdd: (StepType) -> Unit) {
    val terminal = LocalSkin.current == Skin.TERMINAL
    val shape = RoundedCornerShape(if (terminal) 3.dp else 14.dp)
    Column(Modifier.fillMaxWidth().staggeredEntrance(2).toolCard().padding(16.dp)) {
        BlockLabel(if (first) tr("Par quoi on commence ?") else tr("Et ensuite ?"))
        Spacer(Modifier.height(10.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            possible.forEach { type ->
                Row(
                    Modifier
                        .bounceClick { onAdd(type) }
                        .semantics(mergeDescendants = true) { role = Role.Button }
                        .heightIn(min = 48.dp)
                        .clip(shape)
                        .background(Palette.Surface2)
                        .border(1.dp, Palette.Stroke, shape)
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(type.icon, contentDescription = null, tint = LocalAccent.current.start, modifier = Modifier.size(19.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(type.label, color = Palette.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

// MARK: - The run and its result

@Composable
internal fun ReadingCard(actions: RecipeActions) {
    Box(Modifier.fillMaxWidth().toolCard().shimmer().padding(24.dp)) { Text(tr("Lecture des fichiers…"), color = Palette.TextSecondary, fontSize = 14.sp) }
    SideButton(tr("Annuler"), null, Modifier.fillMaxWidth(), onClick = actions.onCancel)
}

@Composable
internal fun WorkingCard(phase: RecipePhase.Working) {
    val terminal = LocalSkin.current == Skin.TERMINAL
    val progress = phase.progress
    // Along the pipe: the file is at the entrance while it is copied, out once everything is being saved.
    val steps = phase.recipe.steps.size
    val target = when {
        progress.saving -> 1f
        progress.step == null -> 0f
        else -> (progress.step + 1f) / (steps + 1)
    }
    val at = animateFloatAsState(target, spring(dampingRatio = 0.8f, stiffness = 120f), label = "pipeAt")
    Column(Modifier.fillMaxWidth().toolCard().padding(horizontal = 16.dp, vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Pipe(phase.recipe, at = at, big = true)
        Spacer(Modifier.height(20.dp))
        val label = when {
            progress.saving -> tr("Enregistrement")
            progress.step == null -> tr("Ouverture des fichiers")
            else -> phase.recipe.steps[progress.step].type.label
        }
        Text(if (terminal) "> $label" else "$label…", color = Palette.TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Text(progress.current ?: phase.recipe.name, color = Palette.TextSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(18.dp))
        if (terminal) TerminalProgress(progress.fraction) else FillBar(progress.fraction)
        if (progress.states.size > 1) {
            Spacer(Modifier.height(14.dp))
            FileDots(progress.states)
        }
    }
}

@Composable
private fun FillBar(fraction: Float) {
    val accent = LocalAccent.current.start
    val track = Palette.TextPrimary.copy(alpha = 0.08f)
    val shown = animateFloatAsState(fraction.coerceIn(0f, 1f), tween(400), label = "recipeBar")
    Canvas(Modifier.fillMaxWidth().height(10.dp)) {
        val r = size.height / 2
        drawLine(track, Offset(r, r), Offset(size.width - r, r), size.height, StrokeCap.Round)
        drawLine(accent, Offset(r, r), Offset(r + (size.width - 2 * r) * shown.value, r), size.height, StrokeCap.Round)
    }
}

/** One dot per file: waiting, at work, through, or lost. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FileDots(states: List<FileState>) {
    val accent = LocalAccent.current.start
    val done = states.count { it == FileState.READY }
    FlowRow(
        Modifier.fillMaxWidth().semantics { contentDescription = tr("{0} fichiers sur {1}", done, states.size) },
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        states.forEach { state ->
            val color: Color = when (state) {
                FileState.WAITING -> Palette.TextPrimary.copy(alpha = 0.14f)
                FileState.WORKING -> accent.copy(alpha = 0.5f)
                FileState.READY -> accent
                FileState.FAILED -> Palette.Danger
            }
            Box(Modifier.size(9.dp).clip(RoundedCornerShape(50)).background(color))
        }
    }
}

@Composable
internal fun ResultRow(file: SavedFile, index: Int, onOpen: () -> Unit) {
    val icon = when {
        file.mime.startsWith("image/") -> Icons.Rounded.Image
        file.mime.startsWith("video/") -> Icons.Rounded.VideoFile
        file.mime.startsWith("audio/") -> Icons.Rounded.MusicNote
        else -> Icons.Rounded.PictureAsPdf
    }
    Row(
        Modifier
            .fillMaxWidth()
            .staggeredEntrance(index, baseDelay = 320)
            .bounceClick(onClick = onOpen)
            .semantics(mergeDescendants = true) { role = Role.Button }
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = LocalAccent.current.start, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(12.dp))
        Text(file.name, color = Palette.TextPrimary, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The files left behind, each with its reason. */
@Composable
internal fun FailuresCard(failures: List<RecipeFailure>) {
    Column(Modifier.fillMaxWidth().toolCard().padding(16.dp)) {
        BlockLabel(if (failures.size > 1) tr("{0} fichiers laissés de côté", failures.size) else tr("1 fichier laissé de côté"))
        failures.take(SHOWN_FAILURES).forEach {
            Spacer(Modifier.height(8.dp))
            Text(it.name, color = Palette.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(it.step?.let { step -> "${step.label} : ${it.reason}" } ?: it.reason, color = Palette.TextSecondary, fontSize = 13.sp, lineHeight = 17.sp)
        }
        if (failures.size > SHOWN_FAILURES) {
            Spacer(Modifier.height(8.dp))
            Text(tr("et {0} autres.", failures.size - SHOWN_FAILURES), color = Palette.TextSecondary, fontSize = 13.sp)
        }
    }
}

private const val SHOWN_FAILURES = 6
