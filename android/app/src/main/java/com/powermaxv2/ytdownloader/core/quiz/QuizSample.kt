package com.powermaxv2.ytdownloader.core.quiz

import com.powermaxv2.ytdownloader.core.chat.ChatPhase
import com.powermaxv2.ytdownloader.core.chat.ChatSample
import com.powermaxv2.ytdownloader.core.chat.ChatStats
import com.powermaxv2.ytdownloader.core.chat.WhatsAppChat

/**
 * The example of the quiz: [ChatSample]'s made-up flat-share, whose messages ("Ok", "Mdr") everybody writes, followed
 * by a few evenings with more personality.
 */
object QuizSample {
    private val EVENINGS = listOf(
        "20/10/2026" to """
            19:12 Hugo: Je propose qu'on élise un président du frigo
            19:13 Inès: Je me présente avec un programme basé sur le fromage
            19:20 Camille: Il y a une chaussette dans le grille-pain et j'aimerais comprendre
            19:31 Théo: Ma plante a poussé de deux centimètres, je suis très fier
            20:15 Inès: On part à la mer dimanche et personne ne dit non
            20:22 Hugo: Moi je conduis si quelqu'un d'autre choisit la musique
            20:23 Camille: Surtout pas la playlist accordéon, par pitié
            20:41 Théo: L'accordéon est un instrument noble et incompris
            21:05 Camille: J'ai repeint la porte en bleu, enfin presque bleu
            21:18 Hugo: Le voisin joue encore du trombone, il progresse
            21:40 Inès: Dernière arrivée fait la vaisselle, je cours déjà
            21:52 Théo: J'ai fait des crêpes pour douze, on est quatre
        """,
        "21/10/2026" to """
            00:14 Hugo: Est-ce qu'un taco est un sandwich, je n'arrive pas à dormir
            00:21 Théo: Un taco est une crêpe qui a voyagé
            00:35 Camille: Je vous lis et je juge en silence
            01:02 Inès: J'ai commandé un trampoline, on en parle demain
            01:10 Hugo: Pourquoi le chat dort dans mon casque de vélo
            08:03 Camille: Qui a mangé mon yaourt à la rhubarbe avec mon prénom dessus
            08:20 Théo: Je plaide coupable, il était délicieux
            12:30 Inès: Pause déjeuner officielle, je répète, pause déjeuner
            20:05 Camille: Le trampoline ne rentre pas dans l'ascenseur
            20:16 Inès: On a monté le trampoline par la fenêtre, tout va bien
            20:44 Théo: J'organise un tournoi de belote ce soir, tenue correcte exigée
            21:30 Hugo: Je viens en pyjama de gala
            22:12 Camille: J'ai gagné à la belote sans connaître les règles
            22:30 Inès: Elle a gagné et elle danse sur la table basse
        """,
        "24/10/2026" to """
            00:08 Théo: Je crois que la lune est plus grosse que d'habitude
            00:19 Camille: C'est un lampadaire, tu as regardé un lampadaire
            00:40 Inès: Première règle de la maison : on ne réveille pas la reine
            01:25 Hugo: Je suis bloqué dehors avec une pizza froide
            10:02 Hugo: J'ai appris trois accords de guitare, préparez-vous
            10:15 Camille: Je vends des bouchons d'oreilles à prix d'ami
            14:45 Théo: Le gâteau est tombé mais du bon côté
            18:00 Inès: Réunion au salon pour choisir le nom du robot aspirateur
            18:09 Hugo: Je vote pour Jean-Michel Poussière
            18:12 Théo: Moi je pensais plutôt à Aspirator le Magnifique
            18:20 Camille: Le robot est tombé dans l'escalier, paix à ses piles
            20:33 Hugo: J'ai mis du piment partout, bonne chance
            20:50 Inès: Je pleure mais c'est très bon
            21:07 Théo: Quelqu'un a du lait, c'est une question urgente
            21:45 Camille: Soirée diapos de mes vacances, cent quarante photos de cailloux
        """,
    )

    fun text(): String = buildString {
        append(ChatSample.text())
        for ((day, lines) in EVENINGS) {
            lines.trimIndent().lines().filter { it.isNotBlank() }.forEach { line ->
                append('\n').append(day).append(' ').append(line.take(5)).append(" - ").append(line.drop(6))
            }
        }
    }

    /** Quotable lines written above. */
    val written: Int get() = EVENINGS.sumOf { (_, lines) -> lines.trimIndent().lines().count { it.isNotBlank() } }

    fun load(): ChatPhase = ChatPhase.Ready(ChatStats.of(WhatsAppChat.parse(text()).orEmpty()), ChatSample.NAME, sample = true)
}
