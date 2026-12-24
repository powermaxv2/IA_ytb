package com.powermaxv2.ytdownloader.core.recipes

import com.powermaxv2.ytdownloader.core.collage.Collage
import com.powermaxv2.ytdownloader.core.collage.CollageFormat
import com.powermaxv2.ytdownloader.core.collage.CollageLayout
import com.powermaxv2.ytdownloader.core.compress.Level
import com.powermaxv2.ytdownloader.core.convert.Resolution
import com.powermaxv2.ytdownloader.core.convert.Target
import com.powermaxv2.ytdownloader.core.files.FileKind
import com.powermaxv2.ytdownloader.core.files.SafeNames
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.core.resize.CropRatio
import com.powermaxv2.ytdownloader.core.resize.SidePreset
import com.powermaxv2.ytdownloader.core.speed.SpeedPlan
import com.powermaxv2.ytdownloader.core.speed.SpeedSound
import com.powermaxv2.ytdownloader.core.watermark.Watermark
import com.powermaxv2.ytdownloader.core.watermark.WatermarkMode
import com.powermaxv2.ytdownloader.core.wipe.WipeChoices

// A recipe: what it takes, and the steps each file goes through. Pure (no Android types): unit tested in RecipeTest.

/** What goes through a recipe. */
enum class Stuff(val label: String, val one: String, val many: String, val mimes: List<String>) {
    PHOTO(tr("Photos"), tr("une photo"), tr("des photos"), listOf("image/*")),
    PDF("PDF", tr("un PDF"), tr("des PDF"), listOf("application/pdf")),
    VIDEO(tr("Vidéos"), tr("une vidéo"), tr("des vidéos"), listOf("video/*")),
    SOUND(tr("Sons"), tr("un son"), tr("des sons"), listOf("audio/*")),
    ;

    /** "3 photos", "1 PDF". */
    fun count(n: Int): String = when (this) {
        PHOTO -> if (n > 1) tr("{0} photos", n) else tr("{0} photo", n)
        PDF -> "$n PDF"
        VIDEO -> if (n > 1) tr("{0} vidéos", n) else tr("{0} vidéo", n)
        SOUND -> if (n > 1) tr("{0} sons", n) else tr("{0} son", n)
    }

    companion object {
        /** Null for what no recipe takes; an animated GIF would lose its movement, so it is refused. */
        fun of(kind: FileKind, name: String): Stuff? = when (kind) {
            FileKind.IMAGE -> PHOTO.takeUnless { SafeNames.extensionOf(name) == "gif" }
            FileKind.PDF -> PDF
            FileKind.VIDEO -> VIDEO
            FileKind.AUDIO -> SOUND
            else -> null
        }
    }
}

/** What comes out of a step and goes into the next one. [silent]: videos whose sound was taken out. */
data class Flow(val stuff: Stuff, val many: Boolean, val silent: Boolean = false)

enum class StepType(val label: String, val detail: String, val accepts: Set<Stuff>) {
    RESIZE(tr("Redimensionner"), tr("Plus petite, ou recadrée"), setOf(Stuff.PHOTO)),
    WIPE(tr("Effacer les traces"), tr("Lieu, téléphone, auteur"), setOf(Stuff.PHOTO)),
    WATERMARK(tr("Filigrane"), tr("Un texte par-dessus"), setOf(Stuff.PHOTO, Stuff.PDF)),
    LIGHTEN(tr("Alléger"), tr("Moins de mégaoctets"), setOf(Stuff.PHOTO, Stuff.PDF, Stuff.VIDEO, Stuff.SOUND)),
    CONVERT_PHOTO(tr("Convertir"), tr("JPG, PNG ou WebP"), setOf(Stuff.PHOTO)),
    COLLAGE(tr("Collage"), tr("Les photos en une image"), setOf(Stuff.PHOTO)),
    TO_PDF(tr("En PDF"), tr("Les photos en pages"), setOf(Stuff.PHOTO)),
    TO_IMAGES(tr("En images"), tr("Une image par page"), setOf(Stuff.PDF)),
    SPEED(tr("Vitesse"), tr("Ralenti ou accéléré"), setOf(Stuff.VIDEO)),
    MUTE(tr("Couper le son"), tr("Vidéo muette"), setOf(Stuff.VIDEO)),
    CONVERT_VIDEO(tr("Convertir la vidéo"), "MP4, WebM, MKV", setOf(Stuff.VIDEO)),
    EXTRACT_SOUND(tr("Garder le son"), tr("La vidéo devient un son"), setOf(Stuff.VIDEO)),
    CONVERT_SOUND(tr("Convertir le son"), "MP3, M4A, Opus…", setOf(Stuff.SOUND)),
    ;

    fun default(): RecipeStep = when (this) {
        RESIZE -> RecipeStep.Resize()
        WIPE -> RecipeStep.Wipe()
        WATERMARK -> RecipeStep.Stamp()
        LIGHTEN -> RecipeStep.Lighten()
        CONVERT_PHOTO -> RecipeStep.ConvertPhoto()
        COLLAGE -> RecipeStep.MakeCollage()
        TO_PDF -> RecipeStep.ToPdf()
        TO_IMAGES -> RecipeStep.ToImages()
        SPEED -> RecipeStep.Speed()
        MUTE -> RecipeStep.Mute
        CONVERT_VIDEO -> RecipeStep.ConvertVideo()
        EXTRACT_SOUND -> RecipeStep.ExtractSound()
        CONVERT_SOUND -> RecipeStep.ConvertSound()
    }
}

/** How much the wipe erases. */
enum class WipeScope(val label: String, val choices: WipeChoices) {
    PLACE(tr("Le lieu"), WipeChoices(location = true, device = false, author = false, date = false)),
    PERSONAL(tr("Lieu, téléphone, auteur"), WipeChoices()),
    ALL(tr("Tout, date comprise"), WipeChoices(date = true)),
}

/** How visible the watermark is. */
enum class StampStrength(val label: String, val opacity: Float) {
    LIGHT(tr("Discret"), 0.2f),
    NORMAL(tr("Lisible"), 0.32f),
    STRONG(tr("Bien visible"), 0.55f),
}

/** One step with its settings. */
sealed interface RecipeStep {
    val type: StepType

    /** The settings in a few words ("1080 px · 4:5"), or null when there is none. */
    val summary: String?

    data class Resize(val side: SidePreset = SidePreset.POST, val crop: CropRatio = CropRatio.NONE) : RecipeStep {
        override val type get() = StepType.RESIZE
        override val summary get() = "${side.px} px" + if (crop == CropRatio.NONE) "" else " · ${crop.label}"
    }

    data class Wipe(val scope: WipeScope = WipeScope.PERSONAL) : RecipeStep {
        override val type get() = StepType.WIPE
        override val summary get() = scope.label
    }

    data class Stamp(
        val text: String = Watermark.DEFAULT_TEXT,
        val withDate: Boolean = true,
        val strength: StampStrength = StampStrength.NORMAL,
        val mode: WatermarkMode = WatermarkMode.TILED,
    ) : RecipeStep {
        override val type get() = StepType.WATERMARK
        override val summary get() = tr("« {0} »", text.trim().ifEmpty { Watermark.DEFAULT_TEXT }) + if (withDate) tr(" + date") else ""
    }

    data class Lighten(val level: Level = Level.BALANCED) : RecipeStep {
        override val type get() = StepType.LIGHTEN
        override val summary get() = level.label
    }

    data class ConvertPhoto(val target: Target = Target.JPG) : RecipeStep {
        override val type get() = StepType.CONVERT_PHOTO
        override val summary get() = tr("En {0}", target.label)
    }

    data class MakeCollage(val layout: CollageLayout = CollageLayout.GRID, val format: CollageFormat = CollageFormat.SQUARE) : RecipeStep {
        override val type get() = StepType.COLLAGE
        override val summary get() = "${layout.label} · ${format.label}"
    }

    /** [each]: one PDF per photo instead of one for all. */
    data class ToPdf(val each: Boolean = false) : RecipeStep {
        override val type get() = StepType.TO_PDF
        override val summary get() = if (each) tr("Un PDF par photo") else tr("Un seul PDF")
    }

    data class ToImages(val target: Target = Target.JPG) : RecipeStep {
        override val type get() = StepType.TO_IMAGES
        override val summary get() = tr("En {0}", target.label)
    }

    data class Speed(val speed: Double = 2.0, val sound: SpeedSound = SpeedSound.NATURAL) : RecipeStep {
        override val type get() = StepType.SPEED
        override val summary get() = "${SpeedPlan.label(speed)} · ${sound.label.lowercase()}"
    }

    data object Mute : RecipeStep {
        override val type get() = StepType.MUTE
        override val summary: String? get() = null
    }

    data class ConvertVideo(val target: Target = Target.MP4, val resolution: Resolution = Resolution.P1080) : RecipeStep {
        override val type get() = StepType.CONVERT_VIDEO
        override val summary get() = "${target.label} · ${resolution.label}"
    }

    data class ExtractSound(val target: Target = Target.MP3) : RecipeStep {
        override val type get() = StepType.EXTRACT_SOUND
        override val summary get() = tr("En {0}", target.label)
    }

    data class ConvertSound(val target: Target = Target.MP3) : RecipeStep {
        override val type get() = StepType.CONVERT_SOUND
        override val summary get() = tr("En {0}", target.label)
    }

    companion object {
        val PHOTO_TARGETS = listOf(Target.JPG, Target.PNG, Target.WEBP)
        val PAGE_TARGETS = listOf(Target.JPG, Target.PNG)
        val VIDEO_TARGETS = listOf(Target.MP4, Target.WEBM, Target.MKV)
        val SOUND_TARGETS = listOf(Target.MP3, Target.M4A, Target.OPUS, Target.FLAC, Target.WAV)
        val RESOLUTIONS = listOf(Resolution.ORIGINAL, Resolution.P1080, Resolution.P720, Resolution.P480)
    }
}

data class Recipe(val id: String, val name: String, val input: Stuff, val steps: List<RecipeStep>)

/** Step [index] cannot stay where it is, because of [reason] (French, shown as is). */
data class ChainProblem(val index: Int, val reason: String)

object RecipePlan {
    const val MAX_FILES = 50
    const val MAX_STEPS = 8
    const val MAX_NAME = 40

    /** Most files alive at once: the pages of big PDF turned into images. */
    const val MAX_PIECES = 500

    /** Why [step] cannot take [flow], or null when it can. */
    fun refusal(flow: Flow, step: RecipeStep): String? {
        val type = step.type
        return when {
            flow.stuff !in type.accepts -> tr("« {0} » prend {1}, mais reçoit ici {2}.", type.label, wants(type), if (flow.many) flow.stuff.many else flow.stuff.one)
            type == StepType.COLLAGE && !flow.many -> tr("Un collage réunit plusieurs photos : ici il n'en reste qu'une.")
            type == StepType.MUTE && flow.silent -> tr("Le son est déjà coupé à cette étape.")
            type == StepType.EXTRACT_SOUND && flow.silent -> tr("Le son a été coupé avant : il n'y a plus rien à garder.")
            else -> null
        }
    }

    private fun wants(type: StepType): String = type.accepts.map { it.many }.let { list ->
        if (list.size == 1) list.single() else list.dropLast(1).joinToString(", ") + tr(" ou ") + list.last()
    }

    /** What [step] gives from [flow]. */
    fun after(flow: Flow, step: RecipeStep): Flow = when (step) {
        is RecipeStep.MakeCollage -> Flow(Stuff.PHOTO, many = false)
        is RecipeStep.ToPdf -> Flow(Stuff.PDF, many = step.each && flow.many)
        is RecipeStep.ToImages -> Flow(Stuff.PHOTO, many = true)
        is RecipeStep.ExtractSound -> Flow(Stuff.SOUND, flow.many)
        is RecipeStep.Speed -> flow.copy(silent = flow.silent || step.sound == SpeedSound.MUTE)
        RecipeStep.Mute -> flow.copy(silent = true)
        else -> flow
    }

    /** What reaches each step, then what comes out in the end ([steps] + 1 entries); a refused step is skipped over. */
    fun flows(input: Stuff, steps: List<RecipeStep>): List<Flow> =
        steps.runningFold(Flow(input, many = true)) { flow, step -> if (refusal(flow, step) == null) after(flow, step) else flow }

    fun problems(input: Stuff, steps: List<RecipeStep>): List<ChainProblem> {
        val flows = flows(input, steps)
        return steps.mapIndexedNotNull { i, step -> refusal(flows[i], step)?.let { ChainProblem(i, it) } }
    }

    /** Steps that can be put at [index] without breaking what follows. */
    fun possible(input: Stuff, steps: List<RecipeStep>, index: Int): List<StepType> {
        if (steps.size >= MAX_STEPS || index !in 0..steps.size) return emptyList()
        val before = problems(input, steps).size
        val flow = flows(input, steps)[index]
        return StepType.entries.filter { type ->
            val step = type.default()
            refusal(flow, step) == null && problems(input, steps.toMutableList().apply { add(index, step) }).size <= before
        }
    }

    /** Why moving step [from] to [to] is refused, or null when the chain still holds. */
    fun moveRefusal(input: Stuff, steps: List<RecipeStep>, from: Int, to: Int): String? {
        if (from !in steps.indices || to !in steps.indices) return tr("Impossible de déplacer cette étape.")
        if (from == to) return null
        val after = problems(input, Collage.move(steps, from, to))
        return if (after.size > problems(input, steps).size) after.first().reason else null
    }

    /** What keeps [recipe] from being saved or run, or null. */
    fun problem(recipe: Recipe): String? = when {
        recipe.name.isBlank() -> tr("Donne un nom à ta recette.")
        recipe.steps.isEmpty() -> tr("Ajoute au moins une étape.")
        recipe.steps.size > MAX_STEPS -> tr("{0} étapes au plus.", MAX_STEPS)
        else -> problems(recipe.input, recipe.steps).firstOrNull()?.reason
    }

    /** Files needed at least: a collage of the given photos needs two of them. */
    fun minFiles(recipe: Recipe): Int {
        val collage = recipe.steps.indexOfFirst { it is RecipeStep.MakeCollage }
        val pages = recipe.steps.indexOfFirst { it is RecipeStep.ToImages }
        return if (collage >= 0 && (pages < 0 || pages > collage)) Collage.MIN_PHOTOS else 1
    }

    /** Why [recipe] cannot take these [files], or null when it can. */
    fun mismatch(recipe: Recipe, files: List<Stuff?>): String? = when {
        files.isEmpty() -> tr("Choisis au moins un fichier.")
        files.any { it != recipe.input } -> tr("Cette recette prend {0}.", recipe.input.many)
        files.size > MAX_FILES -> tr("{0} fichiers au plus à la fois.", MAX_FILES)
        files.size < minFiles(recipe) -> tr("Il faut au moins {0}.", recipe.input.count(minFiles(recipe)))
        else -> null
    }

    /** "des photos → un PDF". */
    fun outcome(recipe: Recipe): String {
        val out = flows(recipe.input, recipe.steps).last()
        return "${recipe.input.label} → ${if (out.many) out.stuff.label.lowercaseUnlessPdf() else out.stuff.one}"
    }

    private fun String.lowercaseUnlessPdf() = if (this == "PDF") this else lowercase()

    /** Cuts [items] in groups of at most [max], as even as possible (10 photos in collages of 9 are 5 and 5, never 9 and 1). */
    fun <T> groups(items: List<T>, max: Int): List<List<T>> {
        if (items.isEmpty()) return emptyList()
        val count = (items.size + max - 1) / max
        val small = items.size / count
        val big = items.size % count
        var at = 0
        return List(count) { i ->
            val size = if (i < big) small + 1 else small
            items.subList(at, at + size).also { at += size }
        }
    }

    /** Name of a result: "IMG_12 - Photos de vente.jpg"; just the recipe's name when it holds several files ([base] null). */
    fun finalName(base: String?, recipe: String, ext: String): String {
        val title = SafeNames.sanitize(recipe, tr("recette"))
        if (base.isNullOrBlank() || base == title) return SafeNames.withExtension("$title.x", ext)
        val suffix = " - $title"
        val room = (SafeNames.MAX_LENGTH - suffix.length - ext.length - 1).coerceAtLeast(1)
        return SafeNames.withExtension(base.take(room).trimEnd('.', ' ') + "$suffix.x", ext)
    }
}

/** The recipes Gulp comes with. */
object ReadyRecipes {
    val all: List<Recipe> = listOf(
        Recipe("ready-sale", tr("Photos de vente"), Stuff.PHOTO, listOf(RecipeStep.Resize(SidePreset.POST), RecipeStep.Wipe(), RecipeStep.MakeCollage())),
        Recipe(
            "ready-identity", tr("Copie d'identité"), Stuff.PHOTO,
            listOf(RecipeStep.Stamp(), RecipeStep.Wipe(WipeScope.ALL), RecipeStep.ToPdf()),
        ),
        Recipe("ready-light", tr("Envoi léger"), Stuff.PHOTO, listOf(RecipeStep.Resize(SidePreset.FULL_HD), RecipeStep.Lighten(), RecipeStep.Wipe())),
        Recipe("ready-pdf", tr("Photos en PDF"), Stuff.PHOTO, listOf(RecipeStep.Resize(SidePreset.FULL_HD), RecipeStep.ToPdf())),
        Recipe(
            "ready-video", tr("Vidéo pour discussion"), Stuff.VIDEO,
            listOf(RecipeStep.ConvertVideo(Target.MP4, Resolution.P720), RecipeStep.Lighten()),
        ),
    )
}
