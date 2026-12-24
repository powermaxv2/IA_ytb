package com.powermaxv2.ytdownloader.core.shop

import com.powermaxv2.ytdownloader.core.files.SafeNames
import com.powermaxv2.ytdownloader.core.direct.Countries
import com.powermaxv2.ytdownloader.core.direct.Country
import com.powermaxv2.ytdownloader.core.i18n.Lang
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.core.mylink.MyLink
import com.powermaxv2.ytdownloader.core.mylink.MyLinks
import com.powermaxv2.ytdownloader.core.quickreply.QuickReplies
import com.powermaxv2.ytdownloader.core.quickreply.QuickReply
import com.powermaxv2.ytdownloader.core.quickreply.QuickVars
import org.json.JSONObject
import java.net.URLEncoder
import java.time.LocalDateTime
import java.util.Currency
import java.util.Locale

// "Gulp Boutique": a small shop typed once (name, WhatsApp number, hours, address, menu), from which Gulp makes the
// WhatsApp link, the poster, the printed menu and the answers sent again and again. Kept on the phone only.

/** Colour of the shop; every one is dark enough for white letters on it and for a readable QR code. */
enum class ShopColor(val label: String, val argb: Int) {
    RED(tr("Rouge"), 0xFFB9281C.toInt()),
    ORANGE(tr("Orange"), 0xFFA84300.toInt()),
    GREEN(tr("Vert"), 0xFF1C6640.toInt()),
    TEAL(tr("Turquoise"), 0xFF0A656B.toInt()),
    BLUE(tr("Bleu"), 0xFF1D4C99.toInt()),
    PURPLE(tr("Violet"), 0xFF673796.toInt()),
    PINK(tr("Rose"), 0xFFAD225B.toInt()),
    BLACK(tr("Noir"), 0xFF222222.toInt()),
}

/** Look of the printed sheets. */
enum class ShopStyle(val label: String) { BLOCK(tr("Couleur")), FRAME(tr("Cadre")), CHALK(tr("Ardoise")) }

/** What the poster invites to do. */
enum class ShopCall(val label: String, val poster: String, val greeting: String) {
    WRITE(tr("Une question"), tr("Écrivez-nous sur WhatsApp"), tr("Bonjour ! J'ai une question.")),
    ORDER(tr("Une commande"), tr("Commandez sur WhatsApp"), tr("Bonjour ! Je voudrais passer une commande.")),
    BOOK(tr("Un rendez-vous"), tr("Prenez rendez-vous sur WhatsApp"), tr("Bonjour ! Je voudrais prendre rendez-vous.")),
}

data class Shop(
    val name: String = "",
    /** What it sells, in a few words ("Pizzas au feu de bois"). */
    val trade: String = "",
    val number: String = "",
    val country: Country = Countries.france,
    val hours: String = "",
    val address: String = "",
    /** The menu as typed, one line per item: see [ShopMenu]. */
    val menu: String = "",
    val color: ShopColor = ShopColor.RED,
    val style: ShopStyle = ShopStyle.BLOCK,
    val call: ShopCall = ShopCall.ORDER,
) {
    /** The wa.me link, with the client's first message already written. */
    val link: MyLink get() = MyLinks.build(number, country, call.greeting)
    val ready: MyLink.Ready? get() = link as? MyLink.Ready

    /** The number as people of the country dial it ("06 12 34 56 78"), for the printed sheets. */
    val phone: String
        get() {
            val r = ready ?: return ""
            val c = r.country ?: return r.pretty
            return if (c.trunkZero) r.pretty.replaceFirst("+${c.code} ", "0") else r.pretty
        }
    val sections: List<MenuSection> get() = ShopMenu.parse(menu, ShopMenu.currencyOf(country))
}

data class MenuItem(val name: String, val price: String? = null, val detail: String? = null)

/** [title] is null for what is written before the first heading. */
data class MenuSection(val title: String?, val items: List<MenuItem>)

/**
 * The menu is typed (or pasted) as plain text: "Café 1,50" is an item, a line without a price is a heading at the
 * start or after an empty line, and the description of the item above it otherwise. A line ending with ":" is always
 * a heading.
 */
object ShopMenu {
    const val MAX_TEXT = 6_000

    val EXAMPLE = tr("Entrées\nSalade verte 4,50\nSoupe du jour 5\nservie avec du pain grillé\n\nPlats\nPoulet rôti 11,90\nCouscous 12\nlégumes, pois chiches, merguez\n\nBoissons\nCafé 1,50\nThé à la menthe 2")

    private const val UNITS = "€|\\$|£|euros?|eur|f\\s?cfa|cfa|francs?|frs?|f|dhs?|mad|dt|da|chf|ar|gnf"
    private val ITEM = Regex(
        "^(.*?\\S)(?:\\s*[:=.…·_–—-]+\\s*|\\s+)(\\d{1,3}(?:[ \\u00A0\\u202F]\\d{3})+|\\d{1,7})(?:[.,](\\d{1,2}))?\\s*($UNITS)?$",
        RegexOption.IGNORE_CASE,
    )

    /** "7€50", as prices are often written by hand. */
    private val SPLIT_PRICE = Regex("(\\d+)\\s*€\\s*(\\d{2})$")

    fun parse(text: String, currency: String): List<MenuSection> {
        val out = mutableListOf<MenuSection>()
        var title: String? = null
        var items = mutableListOf<MenuItem>()
        fun close() {
            if (title != null || items.isNotEmpty()) out += MenuSection(title, items)
            items = mutableListOf()
        }

        var fresh = true
        for (raw in text.take(MAX_TEXT).lines()) {
            val line = raw.trim().trimStart('-', '•', '*').trim()
            if (line.isEmpty()) {
                fresh = true
                continue
            }
            val item = item(line, currency)
            val last = items.lastOrNull()
            when {
                line.endsWith(":") || line.startsWith("#") || (item == null && fresh) -> {
                    close()
                    title = line.trim('#', ':', ' ')
                }
                item != null -> items += item
                last != null -> items[items.lastIndex] = last.copy(detail = listOfNotNull(last.detail, line).joinToString(" "))
                // Right under a heading, and not a price in sight: an item all the same.
                else -> items += MenuItem(line)
            }
            fresh = false
        }
        close()
        return out
    }

    private fun item(line: String, currency: String): MenuItem? {
        val m = ITEM.matchEntire(SPLIT_PRICE.replace(line, "$1,$2 €")) ?: return null
        val (name, whole, cents, unit) = m.destructured
        val amount = if (cents.isEmpty()) whole else "$whole${Lang.decimal}${cents.padEnd(2, '0')}"
        val symbol = if (unit.isEmpty()) currency else symbol(unit)
        return MenuItem(name.trim(), "$amount\u00A0$symbol".trim('\u00A0'))
    }

    private fun symbol(typed: String): String {
        val u = typed.lowercase(Locale.ROOT).replace(" ", "")
        return when {
            u.startsWith("eur") -> "€"
            u == "fcfa" || u == "cfa" -> "FCFA"
            u.startsWith("fr") || u == "f" -> "F"
            u.startsWith("dh") -> "DH"
            else -> typed.uppercase(Locale.ROOT)
        }
    }

    /** What follows a price typed without a unit, from the country of the shop's number. */
    fun currencyOf(country: Country): String {
        val code = runCatching { Currency.getInstance(Locale.Builder().setRegion(country.iso).build())?.currencyCode }.getOrNull()
        return when (code) {
            null -> ""
            "EUR" -> "€"
            "XOF", "XAF" -> "FCFA"
            "MAD" -> "DH"
            "TND" -> "DT"
            "DZD" -> "DA"
            "USD", "CAD" -> "$"
            "GBP" -> "£"
            else -> code
        }
    }

    /** The menu to send in a message. */
    fun asText(sections: List<MenuSection>): String = sections.joinToString("\n\n") { s ->
        (listOfNotNull(s.title?.let { "*$it*" }) + s.items.map { i -> "• ${i.name}" + i.price?.let { " : $it" }.orEmpty() }).joinToString("\n")
    }

    fun count(sections: List<MenuSection>): String {
        val items = sections.sumOf { it.items.size }
        val titles = sections.count { it.title != null }
        return tr("{0} article{1}", items, if (items > 1) "s" else "") + if (titles == 0) "" else tr(", {0} rubrique{1}", titles, if (titles > 1) "s" else "")
    }
}

object ShopReplies {
    /** The answers a shop types all day, already filled with what is known of it. */
    fun of(shop: Shop): List<QuickReply> {
        val name = shop.name.trim()
        // "Chez Lina" already says it.
        val at = if (name.startsWith("chez ", ignoreCase = true)) tr("chez ") + name.drop(5) else tr("chez {0}", name)
        val list = buildList {
            add(tr("Accueil") to tr("{bonjour} et bienvenue {0} ! 👋 Que puis-je faire pour vous ?", at))
            if (shop.hours.isNotBlank()) add(tr("Horaires") to tr("{bonjour} ! Voici nos horaires :\n{0}", shop.hours.trim()))
            if (shop.address.isNotBlank()) {
                val line = shop.address.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString(", ")
                add(tr("Adresse") to tr("Nous sommes ici : {0} 📍\nhttps://www.google.com/maps/search/?api=1&query={1}", line, encode("$name, $line")))
            }
            val sections = shop.sections
            if (sections.any { it.items.isNotEmpty() }) add(tr("Menu") to menu(sections))
            when (shop.call) {
                ShopCall.BOOK -> add(tr("Rendez-vous") to tr("C'est noté {prénom}, rendez-vous {jour du rendez-vous} {0}. À bientôt !", at))
                else -> add(tr("Commande reçue") to tr("Merci {prénom} ! Votre commande est notée, elle sera prête vers {heure+30}."))
            }
            if (shop.call != ShopCall.BOOK) add(tr("C'est prêt") to tr("{bonjour} {prénom}, votre commande est prête ✅ À tout de suite {0}.", at))
            add(tr("Fermé") to tr("{bonjour} ! {0} est fermé pour le moment, je vous réponds dès l'ouverture.", name) + shop.hours.trim().takeIf { it.isNotEmpty() }?.let { "\n$it" }.orEmpty())
        }
        return list.mapIndexed { i, (title, text) -> QuickReply(i + 1L, title, text.take(QuickReplies.MAX_TEXT)) }
    }

    /** The whole menu, or as many lines as a kept message holds. */
    private fun menu(sections: List<MenuSection>): String {
        val text = tr("Voici notre menu :\n\n") + ShopMenu.asText(sections)
        if (text.length <= QuickReplies.MAX_TEXT) return text
        return text.take(QuickReplies.MAX_TEXT - 2).substringBeforeLast('\n') + "\n…"
    }

    private fun encode(text: String) = URLEncoder.encode(text, "UTF-8")

    /** [text] to send right now: the clock's words filled, those to complete ("{prénom}") taken out. */
    fun direct(text: String, now: LocalDateTime): String {
        val bare = QuickVars.asked(text).fold(text) { t, v -> t.replace(Regex("[  ]?" + Regex.escape("{${v.name}}")), "") }
        return QuickVars.fill(bare, emptyMap(), now)
    }

    private const val PREFIX = "Boutique · "

    /** [mine] put on top of the kept messages, marked as the shop's; one added before is rewritten where it is. */
    fun merge(kept: List<QuickReply>, mine: List<QuickReply>): List<QuickReply> {
        var out = kept
        mine.asReversed().forEach { reply ->
            val title = PREFIX + reply.title
            val old = out.firstOrNull { it.title == title }
            out = if (old != null) QuickReplies.update(out, old.id, title, reply.text) else QuickReplies.add(out, title, reply.text)
        }
        return out
    }
}

object ShopJson {
    fun encode(s: Shop): String = JSONObject()
        .put("name", s.name).put("trade", s.trade).put("number", s.number).put("country", s.country.iso)
        .put("hours", s.hours).put("address", s.address).put("menu", s.menu)
        .put("color", s.color.name).put("style", s.style.name).put("call", s.call.name)
        .toString()

    /** Null when nothing readable is kept. */
    fun decode(text: String?): Shop? = runCatching {
        val o = JSONObject(text ?: return null)
        Shop(
            name = o.optString("name"),
            trade = o.optString("trade"),
            number = o.optString("number"),
            country = Countries.byIso(o.optString("country")) ?: Countries.france,
            hours = o.optString("hours"),
            address = o.optString("address"),
            menu = o.optString("menu"),
            color = ShopColor.entries.firstOrNull { it.name == o.optString("color") } ?: ShopColor.RED,
            style = ShopStyle.entries.firstOrNull { it.name == o.optString("style") } ?: ShopStyle.BLOCK,
            call = ShopCall.entries.firstOrNull { it.name == o.optString("call") } ?: ShopCall.ORDER,
        )
    }.getOrNull()
}

/** The sheets to print. */
enum class ShopDoc(val label: String) {
    POSTER(tr("Affiche")),
    MENU(tr("Menu"));

    fun fileName(shop: Shop): String = "$label ${SafeNames.sanitize(shop.name.trim(), tr("boutique")).take(50).trim()}"
}
