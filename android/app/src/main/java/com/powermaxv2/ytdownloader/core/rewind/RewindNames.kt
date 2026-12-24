package com.powermaxv2.ytdownloader.core.rewind

import com.powermaxv2.ytdownloader.core.i18n.tr
import java.text.Normalizer
import java.util.Locale

/** How people are called in the story. */
enum class NameMode(val label: String) {
    REAL(tr("Prénoms")),
    NUMBERS("Personne 1, 2…"),
    INITIALS(tr("Initiales")),
}

/**
 * The names shown for [authors] (most talkative first, over the whole file so that a label does not change with the
 * period). When they are hidden, nothing that looks like one of them, or like a common first name, may come out of a
 * quote or of the group's name: a doubtful quote is dropped, not patched.
 */
class RewindNames(private val authors: List<String>, private val mode: NameMode) {
    val hidden: Boolean get() = mode != NameMode.REAL

    private val labels: Map<String, String> = when (mode) {
        NameMode.REAL -> authors.associateWith(::shown)
        NameMode.NUMBERS -> authors.withIndex().associate { (i, a) -> a to tr("Personne {0}", i + 1) }
        NameMode.INITIALS -> initials()
    }

    private val tokens: List<String> = authors.flatMap { author ->
        val words = words(author)
        words.filter { words.size == 1 || it !in PARTICLES }
    }.distinct()

    fun of(author: String): String = labels[author] ?: tr("Quelqu'un")

    /** The group's name, or a neutral one when it is unknown or would tell who is in it. */
    fun group(name: String): String {
        val neutral = if (authors.size <= 2) DUO else GROUP
        val nice = name.replace(COPY, "").trim()
        if (nice.isEmpty() || nice.lowercase(Locale.ROOT) in UNNAMED || manyDigits(nice)) return neutral
        if (!hidden) return nice
        // A discussion between two people is exported under the other one's name.
        if (authors.size <= 2 || givesAway(nice)) return neutral
        return nice
    }

    /**
     * Whether [text] may be quoted. [seenLowercase] tells if a word is written without a capital somewhere in the
     * discussion: a word that never is could be the name of someone who is not in the group.
     */
    fun canQuote(text: String, seenLowercase: (String) -> Boolean = { true }): Boolean {
        if (!hidden) return !manyDigits(text)
        if (manyDigits(text) || '@' in text || givesAway(text)) return false
        val shouting = text.none { it.isLowerCase() }
        return WORD.findAll(text).map { it.value }.withIndex().none { (i, word) ->
            val capital = word.first().isUpperCase()
            val usual = normalized(word) in USUAL
            capital && !usual && (if (i > 0 && !shouting) true else !seenLowercase(word.lowercase(Locale.FRENCH)))
        }
    }

    private fun givesAway(text: String): Boolean {
        // A name made of emojis or digits only has no word to look for.
        if (authors.any { a -> words(a).isEmpty() && a.isNotBlank() && a.trim() in text }) return true
        return words(text).any { word -> word in FIRST_NAMES || tokens.any { alike(word, it) } }
    }

    /** "cam", "camiiille" and "camille" are the same person. */
    private fun alike(word: String, name: String): Boolean = word == name ||
        (word.length >= 3 && name.length >= 3 && (name.startsWith(word) || (word.startsWith(name) && word.length <= name.length + 3)))

    private fun initials(): Map<String, String> {
        val used = HashMap<String, Int>()
        return authors.withIndex().associate { (i, a) ->
            val letters = WORD.findAll(a).map { it.value.first().uppercaseChar() }.take(2).toList()
            val base = if (letters.isEmpty()) tr("Personne {0}", i + 1) else letters.joinToString("") { "$it." }
            val n = (used[base] ?: 0) + 1
            used[base] = n
            a to if (n == 1) base else "$base ($n)"
        }
    }

    companion object {
        val GROUP = tr("Notre groupe")
        val DUO = tr("Notre duo")

        /** Phone numbers of people who are not in the contacts are never shown whole. */
        private fun shown(author: String): String {
            val digits = author.filter { it.isDigit() }
            return if (manyDigits(author) && author.none { it.isLetter() }) "N° …${digits.takeLast(2)}" else author.trim().ifEmpty { tr("Quelqu'un") }
        }

        private fun manyDigits(text: String): Boolean = text.count { it.isDigit() } >= 6

        private val WORD = Regex("\\p{L}+")
        private val MARKS = Regex("\\p{M}+")
        private val REPEATED = Regex("(\\p{L})\\1+")
        private val COPY = Regex("\\s*\\(\\d+\\)$")
        private val UNNAMED = setOf("chat", tr("discussion"), "document", "whatsapp")
        private val PARTICLES = setOf("de", "du", "des", "la", "le", "les", "el", "al", "van", "von", "da", "di")

        /** Without accents, capitals or stretched letters: "Inèèès" → "ines". */
        internal fun normalized(word: String): String =
            Normalizer.normalize(word, Normalizer.Form.NFD).replace(MARKS, "").lowercase(Locale.ROOT).replace(REPEATED, "$1")

        /** Composed first, so that an accent typed apart does not split a word. */
        private fun words(text: String): List<String> =
            WORD.findAll(Normalizer.normalize(text, Normalizer.Form.NFC)).map { normalized(it.value) }.filter { it.length >= 2 }.toList()

        private fun set(words: String): Set<String> = words.split(' ').mapTo(HashSet()) { normalized(it) }

        /** Words that open a message with a capital and are nobody's name. */
        private val USUAL = set(
            "mdr mdrr lol ptdr ok okay oui ouais non nan merci salut coucou hello bonjour bonsoir bonne bon bien trop grave ça ca c j on je tu il " +
                "elle vous nous qui que quoi quand où comment pourquoi allez vas viens vite bravo super génial top cool ah oh haha hahaha hein carrément " +
                "parfait exact pareil moi toi désolé pardon joyeux joyeuse à la le les un une ce cette mais et",
        )

        /** Common first names, for people quoted without being in the group. Those that are also everyday words are left out. */
        private val FIRST_NAMES = set(
            "adam adèle adrien agathe alain albane alex alexandra alexandre alexis alice alicia aline alix amandine amélie amine anaïs andré andréa ange " +
                "angèle anna anne annie anthony antoine antonin arnaud arthur astrid aubin audrey aurélie aurélien axel aya aymeric baptiste barbara bastien " +
                "benjamin benoît bernard bertrand boris brigitte bruno camille capucine carine carla carole caroline catherine cécile cédric céline chantal " +
                "charles charlie charlotte chloé christelle christian christine christophe claire clara claude clément clémence cléo coline corentin " +
                "corinne cyril damien daniel danielle david déborah delphine denis diane dominique dorian dylan édouard elena élia élias éline élisa élise " +
                "élodie éloïse elsa emma emmanuel enzo éric erwan estelle esteban étienne éva evan fabien fabrice fanny fatima fatou félix fiona florence " +
                "florent florian franck françois françoise frédéric gabin gabriel gaël gaëlle gaétan gaspard gauthier geoffrey georges gérard ginette " +
                "grégoire grégory guillaume gustave guy hélène henri hervé hugo ibrahim inès ingrid irène isabelle ismaël jacques jade jason jean jeanne " +
                "jennifer jérémy jérôme jessica joël johan jonathan jordan joseph joséphine jules julia julie julien juliette justine karim karine katia " +
                "kelly kévin khadija laetitia lambert laura laure laurence laurent léa léna léo léon léonie leïla liam lila lilou lina lisa lise loïc " +
                "lola lou louane louis louise luc luca lucas lucie lucien lucile ludovic mael maëlle maëlys malik manon marc marcel margaux margot maria " +
                "marie marine marion marius martin martine mathéo mathieu mathilde mathis matthieu maurice max maxence maxime mehdi mélanie mélissa " +
                "michel michèle milo mohamed mohammed monique morgane mounir myriam nadia nadine naël nathalie nathan nicolas nicole nina noah noé noémie " +
                "nora océane olivia olivier oscar pascal patrice patricia patrick paul pauline philippe pierre quentin rachid raphaël raymond rayan rémi " +
                "rémy renaud richard robert robin romain romane roger roxane sabrina sacha salomé samantha sami samir samuel samy sandra sandrine sarah " +
                "sébastien serge séverine simon sofia solène sonia sophie stéphane stéphanie suzanne sylvain sylvie tania théo théodore thibault thierry " +
                "thomas tiago timothée tom tristan valentin valentine valérie vanessa véronique victor victoire victoria vincent virginie wassim william " +
                "xavier yacine yann yannick yanis yasmine youssef yvan yves yvonne zoé",
        )
    }
}
