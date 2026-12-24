package com.powermaxv2.ytdownloader.core.wipe

import android.graphics.Bitmap
import android.media.ExifInterface
import com.powermaxv2.ytdownloader.core.convert.ConversionError
import com.powermaxv2.ytdownloader.core.convert.Images
import com.powermaxv2.ytdownloader.core.files.FileIntake
import com.powermaxv2.ytdownloader.core.files.SafeNames
import com.powermaxv2.ytdownloader.core.i18n.tr
import java.io.ByteArrayOutputStream
import java.io.File

/** A cleaned copy, not saved yet; [after] = what it still tells. */
class Wiped(val file: File, val reencoded: Boolean, val after: PhotoFacts)

/** Cleans one photo already copied into a work dir. Shared by the Gomme and the Recettes. */
object WipeWork {
    /** Writes the cleaned [copy] (named after [name]) into [outDir] and checks it; [facts] = what the original tells. */
    fun clean(copy: File, name: String, facts: PhotoFacts, choices: WipeChoices, outDir: File): Wiped {
        val bytes = copy.readBytes()
        val format = MetaStrip.formatOf(bytes)
        val reencoded = format == null
        val cleaned = if (format != null) {
            MetaStrip.strip(bytes, ExifWriter.build(kept(facts, choices)))
        } else {
            // HEIC and the like: the picture is decoded (upright) and written again as JPEG, without any metadata.
            val bitmap = Images.decode(copy)
            try {
                val out = ByteArrayOutputStream()
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, REENCODE_QUALITY, out)) throw ConversionError(tr("Impossible d'écrire la photo."))
                MetaStrip.jpeg(out.toByteArray(), ExifWriter.build(kept(facts, choices).copy(orientation = 1)))
            } finally {
                bitmap.recycle()
            }
        }
        outDir.mkdirs()
        val out = FileIntake.uniqueFile(outDir, if (reencoded) SafeNames.withExtension(name, "jpg") else name)
        out.writeBytes(cleaned)
        val after = verify(out, choices)
        return Wiped(out, reencoded, after)
    }

    fun facts(exif: ExifInterface): PhotoFacts {
        fun text(tag: String) = exif.getAttribute(tag)?.trim()?.takeIf { it.isNotEmpty() && it.any(Char::isLetterOrDigit) }
        val latLong = FloatArray(2)
        val hasGps = exif.getLatLong(latLong) && !(latLong[0] == 0f && latLong[1] == 0f)
        val gpsTags = exif.getAttribute(ExifInterface.TAG_GPS_LATITUDE) != null || exif.getAttribute(ExifInterface.TAG_GPS_LONGITUDE) != null
        val extra = listOf(
            ExifInterface.TAG_SOFTWARE,
            "BodySerialNumber",
            "LensModel",
            "LensMake",
            "LensSerialNumber",
            "CameraOwnerName",
        ).any { text(it) != null }
        return PhotoFacts(
            latitude = if (hasGps) latLong[0].toDouble() else null,
            longitude = if (hasGps) latLong[1].toDouble() else null,
            make = text(ExifInterface.TAG_MAKE),
            model = text(ExifInterface.TAG_MODEL),
            deviceExtra = extra,
            serial = listOf("BodySerialNumber", "LensSerialNumber").any { text(it) != null },
            software = text(ExifInterface.TAG_SOFTWARE),
            locationHidden = !hasGps && gpsTags,
            artist = text(ExifInterface.TAG_ARTIST) ?: text("CameraOwnerName"),
            copyright = text(ExifInterface.TAG_COPYRIGHT),
            date = text(ExifInterface.TAG_DATETIME_ORIGINAL) ?: text(ExifInterface.TAG_DATETIME),
            orientation = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL),
        )
    }

    /** Reads the cleaned photo back: anything the user asked to erase that is still there stops everything. */
    private fun verify(file: File, choices: WipeChoices): PhotoFacts {
        val facts = runCatching { facts(ExifInterface(file.absolutePath)) }.getOrNull() ?: return PhotoFacts()
        val left = (choices.location && facts.hasLocation) || (choices.device && facts.hasDevice) ||
            (choices.author && facts.hasAuthor) || (choices.date && facts.hasDate)
        if (left) throw ConversionError(tr("Gulp n'a pas réussi à tout effacer de « {0} » : rien n'a été enregistré.", file.name))
        return facts
    }

    private fun kept(facts: PhotoFacts, choices: WipeChoices) = KeptExif(
        orientation = facts.orientation,
        make = facts.make.takeUnless { choices.device },
        model = facts.model.takeUnless { choices.device },
        artist = facts.artist.takeUnless { choices.author },
        copyright = facts.copyright.takeUnless { choices.author },
        dateTimeOriginal = facts.date.takeUnless { choices.date },
        latitude = facts.latitude.takeUnless { choices.location },
        longitude = facts.longitude.takeUnless { choices.location },
    )

    private const val REENCODE_QUALITY = 95
}
