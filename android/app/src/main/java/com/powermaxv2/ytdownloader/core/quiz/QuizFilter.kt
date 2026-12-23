package com.powermaxv2.ytdownloader.core.quiz

import com.powermaxv2.ytdownloader.core.chat.ChatMessage
import com.powermaxv2.ytdownloader.core.chat.Kind
import java.text.Normalizer
import java.util.Locale

/**
 * Which messages may be read aloud in front of friends. Prudent on purpose: a good quote wrongly left out costs
 * nothing, a phone number or a hospital appointment shown to the table does. Pure Kotlin, tested on the JVM.
 */
object QuizFilter {
    const val MIN_LENGTH = 12
    const val MAX_LENGTH = 160
    private const val MIN_WORDS = 3
    private const val MIN_LETTERS = 9

    /** Why a message is not shown; null = it can be. */
    enum class Reason { NOT_TEXT, LENGTH, PRIVATE, SENSITIVE, NAMES_AUTHOR }

    private val MARKS = Regex("\\p{Mn}+")
    private val NOT_WORD = Regex("[^\\p{L}\\p{N}]+")
    private val REPEATED = Regex("(\\p{L})\\1+")
    private val SPACES = Regex("\\s+")

    /** Lower case, no accents, no punctuation nor emojis, single spaces: "Où ça ?!" → "ou ca". */
    fun fold(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFKD)
            .replace(MARKS, "")
            .lowercase(Locale.ROOT)
            .replace("œ", "oe").replace("æ", "ae").replace("ß", "ss")
            .replace(NOT_WORD, " ")
            .trim()

    /** Same key = same sentence, whatever the accents, the punctuation and the "ouiiii". */
    fun key(text: String): String = fold(text).replace(REPEATED, "$1")

    /** The quote as shown: on one line. */
    fun tidy(text: String): String = text.trim().replace(SPACES, " ")

    fun reject(message: ChatMessage): Reason? {
        if (message.kind != Kind.TEXT) return Reason.NOT_TEXT
        val text = tidy(message.text)
        if (text.length !in MIN_LENGTH..MAX_LENGTH || text.count { it.isLetter() } < MIN_LETTERS) return Reason.LENGTH
        if (text.count { it == ' ' } < MIN_WORDS - 1) return Reason.LENGTH
        if (WAITING.containsMatchIn(text)) return Reason.NOT_TEXT
        if (isPrivate(text)) return Reason.PRIVATE
        if (isSensitive(text)) return Reason.SENSITIVE
        if (namesAuthor(text, message.author)) return Reason.NAMES_AUTHOR
        return null
    }

    /** Texts WhatsApp writes under someone's name. */
    private val WAITING = Regex(
        "en attente de ce message|waiting for this message|esperando este mensaje|(à )?vue unique|view once|ver una vez",
        RegexOption.IGNORE_CASE,
    )

    // MARK: - Personal data

    /** Links, e-mail addresses, @mentions (a phone number in an export). */
    private val LINK = Regex(
        "@|://|\\bwww\\.|\\b[\\w-]+\\.(com|fr|net|org|io|be|ch|ca|eu|es|co|uk|de|app|gg|tv|me|ly|info|dev|link|shop)\\b",
        RegexOption.IGNORE_CASE,
    )

    /** Six digits or more, however they are spaced: phone, card, account and file numbers. */
    private val DIGITS = Regex("(?:\\d[\\s.\\-/()+_]*){6,}")

    /** Four digits in a row: door and card codes, postal codes, one-time codes. */
    private val CODE = Regex("\\d{4,}|\\b\\d{2}[ab]\\d{2}\\b", RegexOption.IGNORE_CASE)
    private val IBAN = Regex("\\b[A-Z]{2}\\s?\\d{2}(?:\\s?[A-Z0-9]{2,4}){2,}", RegexOption.IGNORE_CASE)

    private val STREET = Regex(
        "\\b(rue|avenue|boulevard|bd|impasse|allee|chemin|ruelle|faubourg|lotissement|residence|street|road|calle|avenida)" +
            "\\s+(de|du|des|d|la|le|les|l|del)\\b|" +
            "\\b\\d{1,3}\\s*(bis|ter|quater)?\\s+(rue|av|avenue|bd|boulevard|impasse|allee|chemin|route|quai|cours|square|place|passage|" +
            "faubourg|residence|street|road|calle)\\b|" +
            "\\b(rue|avenue|boulevard|impasse|calle|avenida)\\s+\\p{L}{3,}|" +
            "\\b(interphone|sonnette|batiment|bat [a-z]\\b|appartement \\d+|appart \\d+|\\d+\\s?(er|e|eme) etage)",
    )

    private val SECRET = Regex(
        "\\b(mot de passe|mots de passe|mdp|password|passwd|contrasena|pwd|codes?|digicode|pin|identifiants?|login|iban|rib|bic|cvv|" +
            "carte bancaire|carte bleue|compte bancaire|numero de|numero|passeport|carte vitale|carte d identite|securite sociale|wifi|wi fi)\\b",
    )

    /** "Soleil42!", "AB-123-CD": letters and digits mixed in one long word. */
    private fun looksLikePassword(token: String): Boolean =
        token.length >= 6 && token.any { it.isDigit() } && token.any { it.isLetter() }

    fun isPrivate(text: String): Boolean {
        if (LINK.containsMatchIn(text) || DIGITS.containsMatchIn(text) || CODE.containsMatchIn(text) || IBAN.containsMatchIn(text)) return true
        if (text.split(' ').any(::looksLikePassword)) return true
        val folded = fold(text)
        return STREET.containsMatchIn(folded) || SECRET.containsMatchIn(folded)
    }

    // MARK: - Sensitive subjects

    /**
     * Short list of words that keep a message out of the game, without accents. A trailing * means "starts with".
     * It is a safety net, not a moderation tool: it misses hints and slang, hence "Passer cette question".
     */
    private val SENSITIVE: Map<String, String> = mapOf(
        "health" to "hopital* urgences medecin* docteur* malade* maladie* cancer* tumeur* chimio* depress* depression* anxie* anorex* boulim* " +
            "psychiatr* psycholog* psychothera* psy medicament* " +
            "ordonnance* enceinte* grossesse* avort* ivg vih sida hiv mst ist chirurg* " +
            "diagnosti* gyneco* contracept* pilule* scarif* irm biopsie* overdose* " +
            "handicap* cocaine drogue* hospital* pregnan* disease* infirm* enfermedad* enfermo enferma",
        "sex" to "sexe* sexo* sexue* sexu* sexy sextape* porn* nude nudes baise baiser baisent baisee bite bites zizi penis vagin* chatte* couille* " +
            "seins nichon* fesse* cul culs capote* preservatif* orgas* mastur* branle branler branlette suce sucer pipe pipes sodom* viol viole violee " +
            "violer violeur* viols rape raped libido erotique* harcele* harcelement*",
        "death" to "mort morte morts mortes deces decede* deced* enterre* enterrement* obseques funerail* cercueil* deuil condoleance* cimetiere* " +
            "meurt meurs mourir mourra tuer tue tues suicid* rip died death dead funeral muerte muerto muerta",
        "insults" to "connard* connass* con cons conne connes salop* salaud* pute putes putain* pd pds pede pedes encul* batard* fdp ntm tg " +
            "abruti* debile* cretin* idiot* gouine* negre* negro* bougnoul* youpin* bicot* tapette* grognasse* nique* niquer mongol mongole* " +
            "trisomique* attarde* bitch* fuck* asshole* whore* slut* retarded puta putas puto cabron* gilipollas",
    )
    private val PHRASES = listOf(
        "fausse couche", "coucher avec", "couche avec", "couche ensemble", "faire l amour", "trou du cul", "ta gueule", "vos gueules", "ta race",
        "arret maladie", "prise de sang", "arret cardiaque", "mettre fin a",
    )
    private val EMOJIS = listOf("🍆", "🍑", "💦", "🔞", "⚰", "🪦", "🖕", "💉", "🥀", "🕊")

    private val WORDS: Set<String>
    private val STEMS: List<String>

    init {
        val all = SENSITIVE.values.flatMap { it.split(' ') }
        WORDS = all.filterNot { it.endsWith('*') }.toHashSet()
        STEMS = all.filter { it.endsWith('*') }.map { it.dropLast(1) }
    }

    fun isSensitiveEmoji(emoji: String): Boolean = EMOJIS.any { emoji.startsWith(it) }

    fun isSensitive(text: String): Boolean {
        if (EMOJIS.any { it in text }) return true
        val folded = fold(text)
        // "connnard" and "connard" alike.
        val words = folded.split(' ').flatMap { w -> listOf(w, w.replace(TRIPLED, "$1$1"), w.replace(TRIPLED, "$1")) }
        if (words.any { w -> w in WORDS || STEMS.any { w.startsWith(it) } }) return true
        val padded = " $folded "
        return PHRASES.any { " $it " in padded }
    }

    private val TRIPLED = Regex("(\\p{L})\\1{2,}")

    // MARK: - Names

    /** A contact saved without a name shows as "+33 6 12 34 56 78": never an answer on screen. */
    fun isNameless(author: String): Boolean = author.count { it.isDigit() } >= 6 || author.none { it.isLetter() }

    /** The words of a name, as compared with a message. */
    private fun nameWords(author: String): List<String> {
        val words = key(author).split(' ').filter { it.isNotEmpty() }
        return if (words.size == 1) words else words.filter { it.length >= 3 }.ifEmpty { words }
    }

    /** "C'est Hugo", "team Hugooo", "#teamhugo" from Hugo himself: the quote would answer the question. */
    fun namesAuthor(text: String, author: String): Boolean {
        val said = key(text).split(' ')
        return nameWords(author).any { name -> said.any { it == name || (name.length >= 4 && name in it) } }
    }

    /** Whether a player ([player], as typed) is this person of the discussion. */
    fun isSamePerson(player: String, author: String): Boolean {
        val a = fold(player)
        val b = fold(author)
        return a.isNotEmpty() && (a == b || a == b.substringBefore(' '))
    }
}
