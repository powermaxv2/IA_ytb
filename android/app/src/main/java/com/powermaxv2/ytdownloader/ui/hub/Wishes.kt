package com.powermaxv2.ytdownloader.ui.hub

import com.powermaxv2.ytdownloader.core.compress.Level
import com.powermaxv2.ytdownloader.core.compress.SizeGoal
import com.powermaxv2.ytdownloader.core.i18n.tr

// "Dis ce que tu veux": a sentence typed in the search ("mon fichier est trop lourd pour Discord") read as a wish,
// answered by a tool, already set when the sentence says how. Everything is a list of word stems: nothing is guessed
// by a model, nothing leaves the phone.

/** How the tool of a [Wish] is set before it opens. */
sealed interface WishSetup {
    data class Compress(val level: Level, val goal: SizeGoal?) : WishSetup
    data class Speed(val speed: Double) : WishSetup
    data class Timer(val durationMs: Long) : WishSetup
}

/** A sentence understood: the tool, [answer] in Gulp's words, and its settings when the sentence gave them. */
data class Wish(val toolId: String, val answer: String, val setup: WishSetup? = null)

object Wishes {
    /**
     * [tool] answers a sentence that has one stem of every group of [needs]. A stem matches the start of a word
     * ("lourd" finds "lourde"); one ending with "=" is the whole word; one with "_" is a run of words.
     */
    private class Rule(val tool: String, answer: String, vararg needs: String) {
        val answer: String = tr(answer)

        /** The stems of the language in use: the catalogs translate them like any other text. */
        val needs: List<String> = needs.map { tr(it) }
    }

    private const val PHOTO = "photo image selfie"
    private const val VIDEO = "video film clip"
    private const val DOC = "pdf document contrat papier formulaire bail"

    // First rule first when two answer as well as each other.
    private val rules = listOf(
        Rule(ToolRegistry.COMPRESSOR, "On va l'alléger.", "lourd leger allege volumineux gros= grosse= poids passe= taille reduire reduis compress", "fichier $PHOTO $VIDEO $DOC mail email discord whatsapp mo= mega"),
        Rule(ToolRegistry.COMPRESSOR, "On va l'alléger.", "trop_lourd trop_gros trop_volumineux moins_lourd plus_leger depasse_la_limite"),
        Rule(ToolRegistry.VIDEO_SPEED, "On change sa vitesse.", "ralenti ralentir accelere vite= rapide lent= lente= slow vitesse", "$VIDEO plan"),
        Rule(ToolRegistry.TIMER, "Je te préviens à la fin.", "previens previens sonne sonner minuteur minuterie rappelle alarme chrono compte_a_rebours cuisson cuire", "minute minutes= min= mn= seconde heure h= s= pate oeuf four"),
        Rule(ToolRegistry.STATUS_SPLIT, "On la coupe en morceaux.", "statut story", "longue long= coupe decoupe morceau trop_long"),
        Rule(ToolRegistry.STATUSES, "On le garde avant qu'il disparaisse.", "statut", "garder enregistre sauvegarde telecharge recuper"),
        Rule(ToolRegistry.DIRECT_CHAT, "Pas besoin de l'enregistrer.", "ecrire envoyer contacter message parler", "sans_enregistrer sans_l_enregistrer sans_ajouter sans_l_ajouter inconnu numero"),
        Rule(ToolRegistry.VOICE_TEXT, "Gulp l'écrit pour toi.", "vocal vocaux audio enregistrement", "lire texte ecrire ecris ecoute transcri mots ecrit"),
        Rule(ToolRegistry.WIPER, "On efface ce que la photo dit de toi.", "adresse= gps localis lieu metadonnee donnees habite ou_j_habite position", "$PHOTO efface enleve cache supprime"),
        Rule(ToolRegistry.PHOTO_BLUR, "On floute ça.", "flou floute cache masque pixel censure", "visage tete plaque adresse nom= numero $PHOTO"),
        Rule(ToolRegistry.PROFILE_FIT, "Elle rentrera en entier.", "profil avatar", "coupe entier entiere rond rentre $PHOTO"),
        Rule(ToolRegistry.SIGN_PDF, "On le signe au doigt.", "signer signe signature signes", "$DOC doigt ligne imprimer"),
        Rule(ToolRegistry.WATERMARK, "On écrit à quoi il sert, en travers.", "filigrane arnaque usurp vole= voler copie= proteger", "identite carte= papier dossier $PHOTO pdf"),
        Rule(ToolRegistry.DOSSIER, "On monte ton dossier.", "dossier", "appart location logement louer proprio agence ecole inscription emploi"),
        Rule(ToolRegistry.SCANNER, "Photographie-le, Gulp en fait un PDF.", "scanner scan scanne numeriser photographier", "feuille page cours devoir facture $DOC"),
        Rule(ToolRegistry.PDF_JOIN, "On colle tout ensemble.", "assemble colle fusion rassemble reunir mettre_ensemble un_seul separe", "pdf documents pages"),
        Rule(ToolRegistry.PDF_IMAGES, "Chaque page devient une image.", "pdf", "image= images= jpg png"),
        Rule(ToolRegistry.CLEANER, "On fait de la place dans WhatsApp.", "place= plein pleine stockage espace memoire sature nettoie nettoyer", "whatsapp"),
        Rule(ToolRegistry.PHOTO_DUPLICATES, "On retire les photos en double.", "double doublon place= plein pleine stockage espace memoire sature", "telephone $PHOTO galerie portable"),
        Rule(ToolRegistry.FRAME_GRAB, "On fige l'instant.", "photo= image= capture arret instant", VIDEO),
        Rule(ToolRegistry.GIF_MAKER, "On en fait un GIF.", "gif boomerang", "$VIDEO photo faire cree creer anime"),
        Rule(ToolRegistry.RINGTONES, "On en fait ta sonnerie.", "sonnerie reveil", "musique chanson son= mp3 mettre changer faire refrain"),
        Rule(ToolRegistry.TRIMMER, "On garde le bon moment.", "coupe couper decoupe extrait garder debut fin= raccourci bout= passage", "$VIDEO musique chanson audio"),
        Rule(ToolRegistry.CONVERTER, "On change son format.", "mp3 musique son= audio", "$VIDEO converti transforme"),
        Rule(ToolRegistry.CONVERTER, "On change son format.", "converti transforme format ouvre ouvrir marche accepte refuse", "heic webp jpg jpeg png mp4 mov avi wav m4a flac mkv docx"),
        Rule(ToolRegistry.DOWNLOADER, "On la télécharge.", "telecharge recuper enregistre garder download", "$VIDEO musique youtube tiktok instagram insta reel twitter facebook"),
        Rule(ToolRegistry.YT_PLAYER, "On la regarde ici.", "regarde voir mater", "youtube"),
        Rule(ToolRegistry.SLIDESHOW, "On en fait une petite vidéo.", "photos= souvenirs= vacances", "video= musique diaporama montage"),
        Rule(ToolRegistry.COLLAGE, "On les met côte à côte.", "photos= images= avant_apres", "ensemble cote une_seule meme_image assemble collage colle"),
        Rule(ToolRegistry.STICKERS, "On en fait un sticker.", "sticker autocollant", "$PHOTO chien chat tete faire cree creer whatsapp"),
        Rule(ToolRegistry.IMAGE_RESIZER, "On change ses dimensions.", "dimension pixel redimension carre recadre", "$PHOTO images"),
        Rule(ToolRegistry.VAULT, "Range-les au coffre.", "cacher cache secret prive regarde fouille", "photos= fichiers= telephone galerie copain copine parents frere soeur"),
        Rule(ToolRegistry.VAULT, "Écris-toi une lettre, elle s'ouvrira le jour dit.", "lettre capsule ouvrir_dans", "futur dans ans= mois= temporelle"),
        Rule(ToolRegistry.WARRANTIES, "Garde le ticket ici, je te préviens.", "ticket garantie facture", "garde perd perdu retrouv fin= expire achat caisse panne"),
        Rule(ToolRegistry.BILL_SPLIT, "On partage, au centime près.", "addition resto restaurant note= partage divise doit paye", "amis potes combien resto restaurant personnes a_plusieurs"),
        Rule(ToolRegistry.READ_ALOUD, "Ton téléphone te le lit.", "lire lise lis= ecouter voix", "livre article cours pdf texte haute"),
        Rule(ToolRegistry.COURSE, "Écoute, je prends les notes.", "cours amphi reunion conference lecon prof=", "enregistre enregistrer ecrire ecris texte note= notes= prendre transcrire"),
        Rule(ToolRegistry.VOICE_RECORDER, "Le micro est prêt.", "enregistre enregistrer note= memo", "voix idee micro vocal"),
        Rule(ToolRegistry.QR_CODE, "Un QR code, et c'est donné.", "wifi wi_fi", "donner partage mot_de_passe invite code"),
        Rule(ToolRegistry.QR_CODE, "On s'en occupe.", "qr code_barre", "scanne lire creer cree faire fais ouvre"),
        Rule(ToolRegistry.PASSWORDS, "On en crée un solide.", "mot_de_passe mdp", "creer cree solide fort trouve nouveau invente securise idee"),
        Rule(ToolRegistry.LEVEL, "Pose le téléphone dessus.", "droit droite penche horizontal niveau", "cadre etagere tableau mur= meuble table="),
        Rule(ToolRegistry.UNIT_CONVERTER, "On convertit ça.", "combien convertir converti", "miles degre fahrenheit tasse grammes kilo km= pouces litres livres= cl= ml= oz="),
        Rule(ToolRegistry.TEXT_COUNTER, "On compte.", "combien compte compter nombre", "mots= caracteres lettres"),
        Rule(ToolRegistry.CHAT_QUIZ, "Fais tourner le téléphone.", "jeu jouer quiz devine", "discussion messages groupe amis potes whatsapp"),
        Rule(ToolRegistry.CHAT_STATS, "On regarde les temps de réponse.", "qui= combien", "repond reponse vu= messages="),
        Rule(ToolRegistry.CHAT_READER, "On relit tout en bulles.", "relire retrouver lire garder imprimer", "discussion conversation"),
        Rule(ToolRegistry.REWIND, "Ton année, en stories.", "annee bilan wrapped", "resume stories ecoute discussion tiktok spotify mon= mes= ma="),
        Rule(ToolRegistry.COLOR_PICKER, "Touche-la, je te donne son code.", "couleur teinte", "quelle trouver code photo peinture mur= exacte"),
        Rule(ToolRegistry.RENAMER, "On les renomme d'un coup.", "renomme nom= noms=", "fichiers= photos= changer lot="),
        Rule(ToolRegistry.HISTORY, "Tout ce que Gulp a fait est là.", "retrouve ou_est perdu ou_sont", "fichier enregistre fait"),
        Rule(ToolRegistry.STYLED_TEXT, "Écris, je m'occupe du style.", "gras italique gothique joli stylee style", "texte ecrire bio pseudo message"),
        Rule(ToolRegistry.QUICK_REPLIES, "Garde-le tout prêt.", "meme= pareil toujours tout_fait", "message reponse repondre texte"),
        Rule(ToolRegistry.SHOP, "Ouvrons la boutique.", "boutique magasin commerce affiche menu= clients=", "imprimer prix horaires lien whatsapp faire creer commande restaurant vendre"),
        Rule(ToolRegistry.MY_LINK, "On fait ton lien.", "lien", "whatsapp boutique clients ecrire"),
        Rule(ToolRegistry.RECIPES, "On enchaîne tout d'un coup.", "vente vendre vinted leboncoin annonce toujours_la_meme meme_chose enchainer plusieurs_choses", "photos fichiers faire etapes outils"),
        Rule(ToolRegistry.PREVIEW, "On regarde ce qu'il y a dedans.", "ouvrir ouvre voir dedans contient", "zip archive fichier"),
        Rule(ToolRegistry.CHESS, "Le mémo et la pendule sont là.", "echec blitz pendule cavalier", "jouer joue pieces placer regles partie blitz pendule comment temps bouge"),
        Rule(ToolRegistry.DARTS, "Je compte les points.", "flechette", "compter compte points score partie jouer"),
        Rule(ToolRegistry.WORDS, "On regarde dans la liste.", "scrabble anagramme mot= mots=", "existe valide lettres verifier verifie trouver scrabble"),
        Rule(ToolRegistry.SCORES, "Je tiens les scores.", "score scores des= de= points commence", "lancer lance compter partie cartes belote tarot jeu qui="),
    )

    internal val toolIds: Set<String> get() = rules.mapTo(HashSet()) { it.tool }

    /** What the search bar whispers before anything is typed. */
    val examples = listOf(
        tr("mon fichier est trop lourd"),
        tr("sonne dans 10 minutes"),
        tr("flouter une plaque"),
        tr("couper une vidéo"),
    )

    /** The wishes read in [text], best first ([MAX] at most); none for a mere tool name or an unknown sentence. */
    fun read(text: String): List<Wish> {
        val typed = wordsOf(text)
        if (typed.size < 2) return emptyList()
        // "1h30", "90s": a duration written in one piece still reads as minutes.
        val words = if (duration(typed) != null) typed + "minutes" else typed
        return rules
            .filter { ToolRegistry.find(it.tool) != null }
            .mapNotNull { rule -> score(rule, words)?.let { rule to it } }
            .sortedByDescending { it.second }
            .distinctBy { it.first.tool }
            .take(MAX)
            .map { (rule, _) -> Wish(rule.tool, rule.answer, setup(rule.tool, words)) }
    }

    /** The duration said in [text] ("sonne dans 10 minutes"), or null. */
    fun durationIn(text: String): Long? = duration(wordsOf(text))

    private fun wordsOf(text: String): List<String> = ToolCategories.fold(listOf(text)).split(' ').filter { it.isNotBlank() }

    /** Null when a group has no word in the sentence; otherwise the number of the sentence's words it explains. */
    private fun score(rule: Rule, words: List<String>): Int? {
        val explained = HashSet<Int>()
        for (need in rule.needs) {
            val hits = need.split(' ').flatMap { places(it, words) }
            if (hits.isEmpty()) return null
            explained += hits
        }
        // One word can't be the whole wish: "statut" alone is a search.
        return explained.size.takeIf { it >= 2 }
    }

    private fun places(stem: String, words: List<String>): List<Int> {
        val run = stem.split('_')
        if (run.size > 1) {
            val at = words.windowed(run.size).indexOfFirst { it.dropLast(1) == run.dropLast(1) && it.last().startsWith(run.last()) }
            return if (at < 0) emptyList() else (at until at + run.size).toList()
        }
        return words.indices.filter { i -> if (stem.endsWith('=')) words[i] == stem.dropLast(1) else words[i].startsWith(stem) }
    }

    private fun setup(tool: String, words: List<String>): WishSetup? = when (tool) {
        ToolRegistry.COMPRESSOR -> {
            val goal = when {
                "discord" in words -> SizeGoal.DISCORD
                "whatsapp" in words -> SizeGoal.WHATSAPP
                words.any { it in MAIL } -> SizeGoal.EMAIL
                else -> null
            }
            val strong = words.any { it in STRONG }
            if (goal == null && !strong) null else WishSetup.Compress(if (strong) Level.STRONG else Level.BALANCED, goal)
        }
        ToolRegistry.VIDEO_SPEED -> {
            val times = words.firstNotNullOfOrNull { w -> w.removePrefix("x").toIntOrNull()?.takeIf { it in 2..8 } }?.toDouble()
            when {
                words.any { w -> SLOW.any(w::startsWith) } -> WishSetup.Speed(if (times == null) 0.5 else 1 / times)
                words.any { w -> FAST.any(w::startsWith) } -> WishSetup.Speed(times ?: 2.0)
                else -> null
            }
        }
        ToolRegistry.TIMER -> duration(words)?.let(WishSetup::Timer)
        else -> null
    }

    /** "1 h 30", "10 minutes", "une demi heure", "90s"… or null; at most a day. */
    internal fun duration(words: List<String>): Long? {
        val parts = words.flatMap { w -> PIECES.findAll(w).map { it.value } }
        if (HALF_HOURS.any { half -> parts.windowed(half.size).any { it == half } }) return 30 * 60_000L
        var total = 0L
        var i = 0
        while (i < parts.size) {
            val n = parts[i].toLongOrNull()?.takeIf { it < 10_000 } ?: NUMBERS[parts[i]]
            val unit = parts.getOrNull(i + 1)?.let(::unitMs)
            if (n == null || unit == null) {
                i++
                continue
            }
            total += n * unit
            i += 2
            // "1 h 30": the number after the hours is minutes, "et demie" half an hour.
            if (unit == HOUR) {
                val next = parts.getOrNull(i)?.toLongOrNull()
                if (next != null && next < 60 && parts.getOrNull(i + 1)?.let(::unitMs) == null) total += next * MINUTE
                if (AND_A_HALF.any { half -> parts.drop(i).take(half.size) == half }) total += HOUR / 2
            }
        }
        return total.takeIf { it in 1_000..24 * HOUR }
    }

    private fun unitMs(word: String): Long? = when (word) {
        "h", "heure", "heures", "hour", "hours", "hora", "horas" -> HOUR
        "min", "mn", "m", "minute", "minutes", "minuto", "minutos" -> MINUTE
        "s", "sec", "seconde", "secondes", "second", "seconds", "segundo", "segundos" -> 1_000L
        else -> null
    }

    private const val MAX = 3
    private const val MINUTE = 60_000L
    private const val HOUR = 60 * MINUTE
    private val MAIL = setOf("mail", "email", "mails", "gmail", "courriel", "correo")
    private val STRONG = setOf("minimum", "maximum", "max", "maxi", "possible", "beaucoup", "tres", "smallest", "much", "very", "posible", "maximo", "minimo", "mucho", "muy")
    private val SLOW = listOf("ralenti", "lent", "slow")
    private val FAST = listOf("acceler", "vite", "rapid", "fast", "quick", "aceler")
    private val PIECES = Regex("[0-9]+|[a-z]+")
    private val HALF_HOURS = listOf(listOf("demi", "heure"), listOf("half", "an", "hour"), listOf("half", "hour"), listOf("media", "hora"))
    private val AND_A_HALF = listOf(listOf("et", "demi"), listOf("et", "demie"), listOf("and", "a", "half"), listOf("y", "media"))
    private val NUMBERS = mapOf("une" to 1L, "un" to 1L, "deux" to 2L, "trois" to 3L, "quatre" to 4L, "cinq" to 5L, "six" to 6L, "sept" to 7L, "huit" to 8L, "neuf" to 9L, "dix" to 10L, "douze" to 12L, "quinze" to 15L, "vingt" to 20L, "trente" to 30L, "quarante" to 40L, "cinquante" to 50L) +
        listOf(
            1L to "a an one una uno", 2L to "two dos", 3L to "three tres", 4L to "four cuatro", 5L to "five cinco", 6L to "six seis", 7L to "seven siete",
            8L to "eight ocho", 9L to "nine nueve", 10L to "ten diez", 12L to "twelve doce", 15L to "fifteen quince", 20L to "twenty veinte",
            30L to "thirty treinta", 40L to "forty cuarenta", 50L to "fifty cincuenta",
        ).flatMap { (value, words) -> words.split(' ').map { it to value } }
}
