package com.powermaxv2.ytdownloader.core.shop

import com.powermaxv2.ytdownloader.core.direct.Countries
import com.powermaxv2.ytdownloader.core.quickreply.QuickReplies
import com.powermaxv2.ytdownloader.core.quickreply.QuickVars
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDateTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class ShopTest {
    private fun price(line: String, currency: String = "€") =
        ShopMenu.parse("Carte\n$line", currency).single().items.single().let { it.name to it.price?.replace('\u00A0', ' ') }

    @Test
    fun prices() {
        assertEquals("Café" to "1,50 €", price("Café 1,50"))
        assertEquals("Café" to "1,50 €", price("- Café : 1.5€"))
        assertEquals("Café" to "7,50 €", price("Café 7€50"))
        assertEquals("Pizza 4 fromages" to "12 €", price("Pizza 4 fromages 12"))
        assertEquals("Coca 33 cl" to "2 €", price("Coca 33 cl ..... 2 euros"))
        assertEquals("Riz sauce" to "1 500 FCFA", price("Riz sauce 1 500", "FCFA"))
        assertEquals("Tajine" to "60 DH", price("Tajine 60 dhs"))
        assertEquals("Eau en carafe" to null, price("Eau en carafe"))
    }

    @Test
    fun menuExample() {
        val menu = ShopMenu.parse(ShopMenu.EXAMPLE, "€")
        assertEquals(listOf("Entrées", "Plats", "Boissons"), menu.map { it.title })
        assertEquals(listOf(2, 2, 2), menu.map { it.items.size })
        assertEquals("légumes, pois chiches, merguez", menu[1].items[1].detail)
        assertEquals("6 articles, 3 rubriques", ShopMenu.count(menu))
        // Without empty lines, ":" makes a heading.
        assertEquals(listOf(null, "Plats"), ShopMenu.parse("Café 1\nPlats :\nRiz 5", "€").map { it.title })
        assertTrue(ShopMenu.parse("  \n\n", "€").isEmpty())
    }

    @Test
    fun currencies() {
        assertEquals("€", ShopMenu.currencyOf(Countries.france))
        assertEquals("FCFA", ShopMenu.currencyOf(Countries.byIso("SN")!!))
        assertEquals("DH", ShopMenu.currencyOf(Countries.byIso("MA")!!))
    }

    @Test
    fun phoneAsDialled() {
        assertEquals("06 12 34 56 78", Shop(number = "+33612345678").phone)
        assertEquals("", Shop(number = "12").phone)
        assertTrue(Shop(number = "771234567", country = Countries.byIso("SN")!!).phone.startsWith("+221"))
    }

    @Test
    fun replies() {
        val shop = Shop("Chez Lina", hours = "9h-19h", address = "3 rue Haute\n69001 Lyon", menu = ShopMenu.EXAMPLE)
        val replies = ShopReplies.of(shop)
        assertEquals(listOf("Accueil", "Horaires", "Adresse", "Menu", "Commande reçue", "C'est prêt", "Fermé"), replies.map { it.title })
        assertTrue("query=Chez+Lina%2C+3+rue+Haute%2C+69001+Lyon" in replies[2].text)
        assertEquals(listOf("prénom"), QuickVars.asked(replies[4].text).map { it.name })
        assertTrue(ShopReplies.of(shop.copy(menu = List(200) { "Plat $it 10,00" }.joinToString("\n"))).all { it.text.length <= QuickReplies.MAX_TEXT })

        assertEquals("Merci ! Votre commande est notée, elle sera prête vers 12h30.", ShopReplies.direct(replies[4].text, LocalDateTime.of(2026, 1, 5, 12, 0)))

        assertTrue("bienvenue chez Lina !" in replies[0].text)
        assertTrue("bienvenue chez L'Épi !" in ShopReplies.of(Shop("L'Épi"))[0].text)

        // Added twice: rewritten in place, and the user's own messages stay.
        val kept = QuickReplies.add(emptyList(), "Accueil", "Mon message à moi")
        val once = ShopReplies.merge(kept, replies)
        val twice = ShopReplies.merge(once, ShopReplies.of(shop.copy(hours = "10h-20h")))
        assertEquals(8, once.size)
        assertEquals(once.map { it.title }, twice.map { it.title })
        assertEquals("Mon message à moi", twice.last().text)
        assertTrue("10h-20h" in twice[1].text)
    }

    @Test
    fun kept() {
        val shop = Shop("L'Épi", "Pain\nau levain", "0612345678", Countries.byIso("BE")!!, "7h", "Ici", "a 1\nb \"2\"", ShopColor.TEAL, ShopStyle.CHALK, ShopCall.BOOK)
        assertEquals(shop, ShopJson.decode(ShopJson.encode(shop)))
        assertNull(ShopJson.decode("{"))
        assertNull(ShopJson.decode(null))
    }
}
