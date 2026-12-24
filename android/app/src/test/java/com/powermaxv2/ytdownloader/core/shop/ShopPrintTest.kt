package com.powermaxv2.ytdownloader.core.shop

import android.content.Context
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import com.powermaxv2.ytdownloader.core.mylink.MyLink
import com.powermaxv2.ytdownloader.core.qr.QrCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** The sheets drawn for real, and their code read back by the scanner of the QR code tool. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class)
class ShopPrintTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun sheet(shop: Shop, doc: ShopDoc) = ShopPrint(shop, ShopFonts.of(context, shop.style)).sheet(doc)

    private fun keep(bitmap: Bitmap, name: String) {
        val dir = File("build/outputs/roborazzi").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun read(bitmap: Bitmap): String? {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return QrCodec.decodePicture(pixels, bitmap.width, bitmap.height)?.text
    }

    @Test
    fun codesCanBeRead() {
        ShopStyle.entries.forEach { style ->
            ShopDoc.entries.forEach { doc ->
                val shop = SAMPLE.copy(style = style)
                val sheet = sheet(shop, doc)
                // The code of a menu is small: read as printed, about 300 dots per inch.
                val bitmap = sheet.bitmap(0, if (doc == ShopDoc.MENU) 2380 else 1190)
                keep(bitmap, "shop_print_${style.name.lowercase()}_${doc.name.lowercase()}")
                assertEquals(1, sheet.pages)
                assertEquals("$style $doc", (shop.link as MyLink.Ready).link, read(bitmap))
            }
        }
    }

    @Test
    fun everyColorCanBeRead() = ShopColor.entries.forEach { color ->
        val shop = SAMPLE.copy(color = color)
        assertEquals(color.name, shop.ready!!.link, read(sheet(shop, ShopDoc.POSTER).bitmap(0, 1190)))
    }

    @Test
    fun hardCases() {
        // Everything long, and nothing but a name.
        val long = SAMPLE.copy(
            name = "Boulangerie pâtisserie de l'Hôtel-de-Ville et de la Gare",
            trade = "Pains spéciaux, viennoiseries, gâteaux de mariage et traiteur pour tous vos événements",
            hours = listOf("Lundi", "Mardi", "Mercredi", "Jeudi", "Vendredi", "Samedi", "Dimanche").joinToString("\n") { "$it : 6h30 à 13h et 15h30 à 19h30" },
            address = "Centre commercial des Quatre-Chemins\n128 bis avenue du Général-de-Gaulle\n93500 Pantin",
            style = ShopStyle.FRAME,
            color = ShopColor.PURPLE,
        )
        keep(sheet(long, ShopDoc.POSTER).bitmap(0, 1190), "shop_print_long")
        assertEquals(long.ready!!.link, read(sheet(long, ShopDoc.POSTER).bitmap(0, 1190)))
        keep(sheet(Shop("Zoé"), ShopDoc.POSTER).bitmap(0, 1190), "shop_print_name")

        val two = SAMPLE.copy(menu = (1..4).joinToString("\n\n") { s -> "Rubrique ${'A' + s}\n" + (1..7).joinToString("\n") { "Plat numéro $it ${8 + it},50\navec sa garniture" } }, color = ShopColor.GREEN)
        keep(sheet(two, ShopDoc.MENU).bitmap(0, 1190), "shop_print_two")
        assertEquals(1, sheet(two, ShopDoc.MENU).pages)

        val many = two.copy(menu = (1..12).joinToString("\n\n") { s -> "Rubrique ${'A' + s}\n" + (1..10).joinToString("\n") { "Plat numéro $it ${8 + it},50\navec sa garniture" } })
        val sheet = sheet(many, ShopDoc.MENU)
        assertTrue(sheet.pages in 2..4)
        keep(sheet.bitmap(1, 1190), "shop_print_many")
        assertEquals(1, sheet(Shop("Vide"), ShopDoc.MENU).pages)
    }

    companion object {
        val SAMPLE = Shop(
            name = "Chez Lina",
            trade = "Cuisine maison à emporter",
            number = "06 12 34 56 78",
            hours = "Mardi à samedi : 11h à 21h\nDimanche : 11h à 15h",
            address = "3 rue Haute, 69001 Lyon",
            menu = ShopMenu.EXAMPLE,
        )
    }
}
