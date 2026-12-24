package com.powermaxv2.ytdownloader.core.quiz

import com.powermaxv2.ytdownloader.core.chat.ChatMessage
import com.powermaxv2.ytdownloader.core.chat.ChatStats
import com.powermaxv2.ytdownloader.core.chat.Kind
import com.powermaxv2.ytdownloader.core.chat.ReplyOptions
import com.powermaxv2.ytdownloader.core.chat.duration
import com.powermaxv2.ytdownloader.core.i18n.Lang
import com.powermaxv2.ytdownloader.core.i18n.tr
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.random.Random

// The questions of "Qui a écrit ça ?". Two steps: once per discussion, [QuizEngine.pool] keeps only what can be
// asked (the messages themselves are then dropped); for each game, [QuizEngine.deck] draws questions from the pool
// with a seed. Same pool and same seed = same questions. Pure Kotlin: tested on the JVM.

enum class QuizKind(val label: String) {
    QUOTE(tr("Qui a écrit ça ?")),
    MIDNIGHT(tr("Avant ou après minuit ?")),
    FASTEST(tr("Chrono")),
    MEDIA(tr("Champion")),
    EMOJI(tr("Emoji préféré")),
}

/**
 * One question. [id] names what it is about (the same message gives the same id whatever the question), [answer] is
 * the index of the only right entry of [choices], [detail] is told with the answer, [about] is the person it is about.
 */
data class QuizQuestion(
    val id: String,
    val kind: QuizKind,
    val prompt: String,
    val quote: String?,
    val choices: List<String>,
    val answer: Int,
    val detail: String,
    val about: String?,
)

/** A message that can be quoted. */
data class QuizQuote(val id: String, val author: String, val text: String, val clock: Long)

/** A question on the numbers of the discussion: [right] is the only good answer, [wrong] has at least one entry. */
data class QuizFact(
    val id: String,
    val kind: QuizKind,
    val prompt: String,
    val right: String,
    val wrong: List<String>,
    val detail: String,
    val about: String?,
)

/** What can be asked about a discussion; [left] messages were kept out for privacy or taste. */
class QuizPool(val people: List<String>, val quotes: List<QuizQuote>, val facts: List<QuizFact>, val left: Int) {
    /** Distinct questions available. */
    val size: Int get() = quotes.size + facts.size

    fun available(skipped: Set<String>): Int = size - quotes.count { it.id in skipped } - facts.count { it.id in skipped }
}

sealed interface QuizPoolResult {
    class Ready(val pool: QuizPool) : QuizPoolResult
    data class TooFew(val message: String) : QuizPoolResult
}

object QuizEngine {
    /** A discussion that gives fewer questions is refused. */
    const val MIN_QUESTIONS = 5
    const val MAX_CHOICES = 4

    /** Quotes kept per person: far more than a game needs, whatever the size of the discussion. */
    private const val QUOTES_PER_PERSON = 200

    /** Among how many people (the most talkative) the wrong answers are taken. */
    private const val DECOYS = 12
    private const val MIN_EMOJI = 5
    private const val MIN_MEDIA = 3
    private const val FACTS_SHARE = 0.3
    private const val MIDNIGHT_SHARE = 0.15

    /** Quotes needed on each side of midnight; also the most asked in a game. */
    private const val MIN_CLOCKED = 3

    val TWO_PEOPLE = tr("Il faut au moins deux personnes avec un nom dans la discussion. Un numéro sans nom n'est jamais montré.")

    fun tooFew(found: Int): String = when (found) {
        0 -> tr("Aucun message utilisable pour jouer.")
        1 -> tr("Un seul message utilisable pour jouer.")
        else -> tr("Seulement {0} questions possibles.", found)
    } + tr(" Il en faut au moins {0}. Gulp écarte les messages courts, les liens, les numéros et les sujets délicats : " +
        "choisis une discussion plus longue.", MIN_QUESTIONS)

    // MARK: - Pool

    /** What can be asked about [stats]. [check] is called now and then: it may throw to stop a long run. */
    fun pool(stats: ChatStats, check: () -> Unit = {}): QuizPoolResult {
        val people = stats.people.filter { !QuizFilter.isNameless(it.name) && it.messages > 0 }.map { it.name }
        if (people.size < 2) return QuizPoolResult.TooFew(TWO_PEOPLE)
        val named = people.toHashSet()

        // Who wrote each sentence, over the whole discussion: one said by two people has no right answer.
        val writers = HashMap<String, String>()
        val shared = HashSet<String>()
        stats.messages.forEachIndexed { i, m ->
            if (i % 2_000 == 0) check()
            if (m.kind != Kind.TEXT || m.text.length > QuizFilter.MAX_LENGTH * 2) return@forEachIndexed
            val key = QuizFilter.key(m.text)
            if (writers.getOrPut(key) { m.author } != m.author) shared.add(key)
        }
        val taken = HashSet<String>()
        val quotes = LinkedHashMap<String, ArrayList<QuizQuote>>()
        var left = 0
        stats.messages.forEachIndexed { i, m ->
            if (i % 2_000 == 0) check()
            if (m.author !in named) return@forEachIndexed
            when (QuizFilter.reject(m)) {
                null -> {
                    val key = QuizFilter.key(m.text)
                    if (key !in shared && taken.add(key)) {
                        quotes.getOrPut(m.author) { ArrayList() }.add(QuizQuote("m$i", m.author, QuizFilter.tidy(m.text), m.clock))
                    }
                }
                QuizFilter.Reason.PRIVATE, QuizFilter.Reason.SENSITIVE -> left++
                else -> Unit
            }
        }
        // One person's quotes only: the answer would always be the same.
        val kept = if (quotes.size < 2) {
            emptyList()
        } else {
            quotes.values.flatMap { list -> if (list.size <= QUOTES_PER_PERSON) list else list.shuffled(Random(list.size)).take(QUOTES_PER_PERSON) }
        }
        val pool = QuizPool(people, kept, facts(stats, people), left)
        return if (pool.size < MIN_QUESTIONS) QuizPoolResult.TooFew(tooFew(pool.size)) else QuizPoolResult.Ready(pool)
    }

    /** The questions on numbers. Each needs a winner well ahead: no tie, and a gap one can read. */
    private fun facts(stats: ChatStats, people: List<String>): List<QuizFact> = buildList {
        val replies = stats.replies(ReplyOptions())
        val named = people.toHashSet()

        fun fastest(id: String, prompt: String, times: List<Pair<String, Double>>, detail: (String, String) -> String) {
            val sorted = times.filter { it.first in named }.sortedBy { it.second }
            if (sorted.size < 2 || duration(sorted[0].second) == duration(sorted[1].second)) return
            val (name, time) = sorted[0]
            add(QuizFact(id, QuizKind.FASTEST, prompt, name, sorted.drop(1).map { it.first }, detail(name, duration(time)), null))
        }
        fastest(
            "fastest",
            tr("Qui répond le plus vite ?"),
            replies.rows.filter { it.count >= ChatStats.PODIUM_MIN }.mapNotNull { r -> r.average?.let { r.person.name to it } },
        ) { name, time -> tr("{0} répond en {1} en moyenne.", name, time) }
        if (people.size > 2) {
            replies.fastestPairs.groupBy { it.from.name }.filterKeys { it in named }.forEach { (from, rows) ->
                fastest(
                    "fastest:$from",
                    tr("Qui répond le plus vite à {0} ?", from),
                    rows.mapNotNull { r -> r.average?.let { r.to.name to it } },
                ) { name, time -> tr("{0} lui répond en {1} en moyenne.", name, time) }
            }
        }

        fun champion(id: String, prompt: String, kind: Kind) {
            val totals = stats.people.filter { it.name in named }.map { it.name to it.count(kind) }.sortedByDescending { it.second }
            if (totals.size < 2 || totals[0].second < MIN_MEDIA || totals[0].second == totals[1].second) return
            val (name, n) = totals[0]
            add(QuizFact(id, QuizKind.MEDIA, prompt, name, totals.drop(1).map { it.first }, tr("{0} en a envoyé {1}.", name, n), null))
        }
        champion("voices", tr("Qui a envoyé le plus de vocaux ?"), Kind.VOICE)
        champion("photos", tr("Qui a envoyé le plus de photos ?"), Kind.PHOTO)
        champion("stickers", tr("Qui a envoyé le plus de stickers ?"), Kind.STICKER)
        // "<Médias omis>": the export does not say which kind.
        champion("media", tr("Qui a envoyé le plus de photos, vocaux et stickers ?"), Kind.MEDIA)

        addAll(emojis(stats.messages, people))
    }

    private fun emojis(messages: List<ChatMessage>, people: List<String>): List<QuizFact> {
        val perPerson = people.associateWith { HashMap<String, Int>() }
        for (m in messages) {
            if (m.kind != Kind.TEXT) continue
            val counts = perPerson[m.author] ?: continue
            ChatStats.emojisOf(m.text).forEach { e -> if (!QuizFilter.isSensitiveEmoji(e)) counts.merge(e, 1, Int::plus) }
        }
        val everyone = HashMap<String, Int>()
        perPerson.values.forEach { counts -> counts.forEach { (e, n) -> everyone.merge(e, n, Int::plus) } }
        val popular = everyone.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).map { it.key }
        return perPerson.mapNotNull { (name, counts) ->
            val sorted = counts.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            val best = sorted.firstOrNull() ?: return@mapNotNull null
            if (best.value < MIN_EMOJI || best.value == sorted.getOrNull(1)?.value) return@mapNotNull null
            val wrong = (popular + DEFAULT_EMOJIS).distinct().filter { it != best.key }.take(8)
            QuizFact(
                "emoji:$name", QuizKind.EMOJI, tr("Quel emoji préfère {0} ?", name), shown(best.key), wrong.map(::shown),
                tr("{0} : {1} fois.", shown(best.key), best.value), name,
            )
        }
    }

    private val DEFAULT_EMOJIS = listOf("😂", "❤", "🙏", "🔥", "😭")

    /** Old symbols (❤, ☀) are drawn as black glyphs without this mark. */
    private fun shown(emoji: String): String = if (emoji.length == 1) emoji + "\uFE0F" else emoji

    // MARK: - Deck

    /**
     * Questions for one game: the [total] first make a good mix, the rest replaces the skipped ones. [skipped] ids never
     * come back; [seen] ones (previous games) come last. The right answer is in the choices exactly once.
     */
    fun deck(pool: QuizPool, total: Int, seed: Long, skipped: Set<String> = emptySet(), seen: Set<String> = emptySet()): List<QuizQuestion> {
        val random = Random(seed)
        fun <T> fresh(list: List<T>, id: (T) -> String): List<T> {
            val usable = list.filter { id(it) !in skipped }.shuffled(random)
            return usable.filter { id(it) !in seen } + usable.filter { id(it) in seen }
        }

        val quotes = balanced(fresh(pool.quotes) { it.id })
        val facts = spread(fresh(pool.facts) { it.id })
        val unseenFacts = facts.count { it.id !in seen }
        val factCount = minOf((total * FACTS_SHARE).toInt(), if (unseenFacts > 0) unseenFacts else facts.size)
        val main = facts.take(factCount).map { ask(it, random) }.toMutableList()

        // "Avant ou après minuit ?": the side is drawn first, so that neither answer is the safe one.
        val evening = quotes.filter { hour(it.clock) >= 20 }
        val night = quotes.filter { hour(it.clock) < 5 }
        val midnight = if (minOf(evening.size, night.size) < MIN_CLOCKED) {
            emptyList()
        } else {
            val count = (total * MIDNIGHT_SHARE).toInt().coerceIn(1, MIN_CLOCKED)
            val late = (0 until count).count { random.nextBoolean() }
            night.take(late) + evening.take(count - late)
        }
        val used = midnight.mapTo(HashSet()) { it.id }
        midnight.mapTo(main, ::askMidnight)

        val rest = quotes.filter { it.id !in used }.map { ask(it, pool.people, random) }
        val room = (total - main.size).coerceAtLeast(0)
        main += rest.take(room)
        val spare = rest.drop(room) + facts.drop(factCount).map { ask(it, random) }
        val mixed = main.shuffled(random).toMutableList()
        // The game opens on a quote: it is what the title promises.
        val first = mixed.indexOfFirst { it.kind == QuizKind.QUOTE }
        if (first > 0) mixed.add(0, mixed.removeAt(first))
        return mixed + spare
    }

    /** Everyone in turn: the most talkative person is not the answer every time. The order within a person is kept. */
    private fun balanced(quotes: List<QuizQuote>): List<QuizQuote> = inTurn(quotes) { it.author }

    /** One fact of each kind in turn. */
    private fun spread(facts: List<QuizFact>): List<QuizFact> = inTurn(facts) { it.kind.name }

    private fun <T> inTurn(list: List<T>, key: (T) -> String): List<T> {
        val queues = list.groupBy(key).values.toList()
        val longest = queues.maxOfOrNull { it.size } ?: 0
        return (0 until longest).flatMap { i -> queues.mapNotNull { it.getOrNull(i) } }
    }

    private fun ask(quote: QuizQuote, people: List<String>, random: Random): QuizQuestion {
        val wrong = people.take(DECOYS).filter { it != quote.author }.shuffled(random).take(MAX_CHOICES - 1)
        val choices = (wrong + quote.author).shuffled(random)
        return QuizQuestion(
            quote.id, QuizKind.QUOTE, tr("Qui a écrit ça ?"), quote.text, choices, choices.indexOf(quote.author),
            "${quote.author}, ${longDate(quote.clock)}.", quote.author,
        )
    }

    private fun askMidnight(quote: QuizQuote): QuizQuestion {
        val choices = listOf(BEFORE, AFTER)
        return QuizQuestion(
            quote.id, QuizKind.MIDNIGHT, tr("Écrit avant ou après minuit ?"), quote.text, choices, if (hour(quote.clock) < 5) 1 else 0,
            "${quote.author}, ${longDate(quote.clock)}.", quote.author,
        )
    }

    private fun ask(fact: QuizFact, random: Random): QuizQuestion {
        val choices = (fact.wrong.take(DECOYS).shuffled(random).take(MAX_CHOICES - 1) + fact.right).shuffled(random)
        return QuizQuestion(fact.id, fact.kind, fact.prompt, null, choices, choices.indexOf(fact.right), fact.detail, fact.about)
    }

    val BEFORE = tr("Avant minuit")
    val AFTER = tr("Après minuit")

    private fun hour(clock: Long): Int = (Math.floorMod(clock, 86_400L) / 3_600L).toInt()

    private val DATE = DateTimeFormatter.ofPattern(
        Lang.pattern("EEEE d MMMM yyyy 'à' HH:mm", "EEEE d MMMM yyyy 'at' HH:mm", "EEEE d 'de' MMMM 'de' yyyy 'a las' HH:mm"),
        Lang.locale,
    )

    /** "le samedi 3 octobre 2026 à 21:04". */
    fun longDate(clock: Long): String = tr("le ") + LocalDateTime.ofEpochSecond(clock, 0, ZoneOffset.UTC).format(DATE)
}
