package com.powermaxv2.ytdownloader.core.recipes

import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.core.speed.SpeedPlan
import com.powermaxv2.ytdownloader.core.watermark.Watermark
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

/** What the file held: [damaged] when a recipe in it could not be read. */
data class LoadedRecipes(val recipes: List<Recipe>, val damaged: Boolean)

object RecipeJson {
    const val VERSION = 1

    fun encode(recipes: List<Recipe>): String =
        JSONObject().put("version", VERSION).put("recipes", JSONArray().apply { recipes.forEach { put(toJson(it)) } }).toString()

    /** Null when [text] is not a recipe file at all; an unreadable recipe is left out and counts as damage. */
    fun decode(text: String): LoadedRecipes? {
        val array = runCatching {
            val root = JSONObject(text)
            require(root.getInt("version") >= 1)
            root.getJSONArray("recipes")
        }.getOrNull() ?: return null
        val recipes = (0 until array.length()).mapNotNull { i -> runCatching { fromJson(array.getJSONObject(i)) }.getOrNull() }.distinctBy { it.id }
        return LoadedRecipes(recipes, damaged = recipes.size != array.length())
    }

    private fun toJson(r: Recipe) = JSONObject()
        .put("id", r.id)
        .put("name", r.name)
        .put("input", r.input.name)
        .put("steps", JSONArray().apply { r.steps.forEach { put(toJson(it)) } })

    private fun toJson(step: RecipeStep): JSONObject {
        val o = JSONObject().put("type", step.type.name)
        return when (step) {
            is RecipeStep.Resize -> o.put("side", step.side.name).put("crop", step.crop.name)
            is RecipeStep.Wipe -> o.put("scope", step.scope.name)
            is RecipeStep.Stamp -> o.put("text", step.text).put("date", step.withDate).put("strength", step.strength.name).put("mode", step.mode.name)
            is RecipeStep.Lighten -> o.put("level", step.level.name)
            is RecipeStep.ConvertPhoto -> o.put("target", step.target.name)
            is RecipeStep.MakeCollage -> o.put("layout", step.layout.name).put("format", step.format.name)
            is RecipeStep.ToPdf -> o.put("each", step.each)
            is RecipeStep.ToImages -> o.put("target", step.target.name)
            is RecipeStep.Speed -> o.put("speed", step.speed).put("sound", step.sound.name)
            RecipeStep.Mute -> o
            is RecipeStep.ConvertVideo -> o.put("target", step.target.name).put("resolution", step.resolution.name)
            is RecipeStep.ExtractSound -> o.put("target", step.target.name)
            is RecipeStep.ConvertSound -> o.put("target", step.target.name)
        }
    }

    /** Throws when the recipe makes no sense: better set aside than run differently from what was saved. */
    private fun fromJson(o: JSONObject): Recipe {
        val array = o.getJSONArray("steps")
        val recipe = Recipe(
            id = o.getString("id").also { require(it.isNotBlank() && it.length <= 64) },
            name = o.getString("name").take(RecipePlan.MAX_NAME),
            input = o.enum("input"),
            steps = (0 until array.length()).map { step(array.getJSONObject(it)) },
        )
        require(RecipePlan.problem(recipe) == null)
        return recipe
    }

    private fun step(o: JSONObject): RecipeStep = when (o.enum<StepType>("type")) {
        StepType.RESIZE -> RecipeStep.Resize(o.enum("side"), o.enum("crop"))
        StepType.WIPE -> RecipeStep.Wipe(o.enum("scope"))
        StepType.WATERMARK -> RecipeStep.Stamp(o.getString("text").take(Watermark.MAX_TEXT), o.getBoolean("date"), o.enum("strength"), o.enum("mode"))
        StepType.LIGHTEN -> RecipeStep.Lighten(o.enum("level"))
        StepType.CONVERT_PHOTO -> RecipeStep.ConvertPhoto(o.among("target", RecipeStep.PHOTO_TARGETS))
        StepType.COLLAGE -> RecipeStep.MakeCollage(o.enum("layout"), o.enum("format"))
        StepType.TO_PDF -> RecipeStep.ToPdf(o.getBoolean("each"))
        StepType.TO_IMAGES -> RecipeStep.ToImages(o.among("target", RecipeStep.PAGE_TARGETS))
        StepType.SPEED -> RecipeStep.Speed(o.getDouble("speed").also { require(it in SpeedPlan.SPEEDS) }, o.enum("sound"))
        StepType.MUTE -> RecipeStep.Mute
        StepType.CONVERT_VIDEO -> RecipeStep.ConvertVideo(o.among("target", RecipeStep.VIDEO_TARGETS), o.among("resolution", RecipeStep.RESOLUTIONS))
        StepType.EXTRACT_SOUND -> RecipeStep.ExtractSound(o.among("target", RecipeStep.SOUND_TARGETS))
        StepType.CONVERT_SOUND -> RecipeStep.ConvertSound(o.among("target", RecipeStep.SOUND_TARGETS))
    }

    private inline fun <reified T : Enum<T>> JSONObject.enum(key: String): T = enumValueOf(getString(key))

    private inline fun <reified T : Enum<T>> JSONObject.among(key: String, allowed: List<T>): T = enum<T>(key).also { require(it in allowed) }
}

/**
 * The recipes on disk, in [dir] (private): `recipes.json`, always written whole through a temporary file. A damaged
 * file is renamed `damaged-N.json`, never deleted; what can be read of it is kept. Blocking.
 */
class RecipeStore(private val dir: File) {
    private val main = File(dir, FILE)

    /** The saved recipes, or the ready ones the first time (and when nothing could be read back). */
    fun load(): LoadedRecipes {
        if (!main.exists()) return LoadedRecipes(ReadyRecipes.all, damaged = false)
        val loaded = try {
            RecipeJson.decode(main.readText())
        } catch (e: IOException) {
            null
        }
        if (loaded != null && !loaded.damaged) return loaded
        val aside = generateSequence(1) { it + 1 }.map { File(dir, "damaged-$it.json") }.first { !it.exists() }
        if (!main.renameTo(aside)) runCatching { main.copyTo(aside) }
        val recipes = loaded?.recipes.orEmpty().ifEmpty { ReadyRecipes.all }
        runCatching { save(recipes) }
        return LoadedRecipes(recipes, damaged = true)
    }

    /** Throws [IOException] when the phone refuses the write (then the old file is intact). */
    fun save(recipes: List<Recipe>) {
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException(tr("Dossier privé indisponible."))
        val tmp = File(dir, "$FILE.tmp")
        tmp.outputStream().use {
            it.write(RecipeJson.encode(recipes).toByteArray())
            it.fd.sync()
        }
        if (!tmp.renameTo(main)) {
            tmp.delete()
            throw IOException(tr("Écriture refusée."))
        }
    }

    companion object {
        const val FILE = "recipes.json"
        const val FOLDER = "recipes"
    }
}
