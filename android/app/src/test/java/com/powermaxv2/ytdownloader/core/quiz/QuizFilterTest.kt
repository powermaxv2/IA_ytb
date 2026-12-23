package com.powermaxv2.ytdownloader.core.quiz

import com.powermaxv2.ytdownloader.core.chat.ChatMessage
import com.powermaxv2.ytdownloader.core.chat.Kind
import com.powermaxv2.ytdownloader.core.quiz.QuizFilter.Reason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuizFilterTest {
    private fun reason(text: String, author: String = "Zoé", kind: Kind = Kind.TEXT) = QuizFilter.reject(ChatMessage(0, 12, author, text, kind))

    @Test fun `personal data never comes out`() {
        listOf(
            "Appelle-moi au 06 12 34 56 78 ce soir",
            "Mon numéro c'est +33 6.12.34.56.78",
            "Nouveau tel 0612345678 pour ceux qui veulent",
            "Écris à zoe.martin@example.org pour les billets",
            "Demande à @33612345678 elle saura",
            "Regardez ça https://exemple.fr/photo trop drôle",
            "Tout est sur le site exemple.com normalement",
            "L'IBAN c'est FR76 3000 4000 0312 3456 7890 143",
            "voici fr76 3000 4000 0312 pour le loyer",
            "Le code en bas c'est 45B12 les amis",
            "Le digicode a encore changé cette semaine",
            "Tape 4821 à la porte et monte",
            "Mon mot de passe c'est tournesol tout simplement",
            "le mdp est toujours le même qu'avant",
            "Essaie avec Soleil42! ça devrait marcher",
            "On est au 12 rue des Lilas, premier étage",
            "Rendez-vous 8 bis avenue Foch vers midi",
            "J'habite rue Oberkampf maintenant, venez",
            "Colis à livrer au 75011 avant ce soir",
            "Sonne à l'interphone au nom du voisin",
            "La plaque de la voiture est AB-123-CD je crois",
        ).forEach { assertEquals(it, Reason.PRIVATE, reason(it)) }
    }

    @Test fun `sensitive subjects are left out`() {
        listOf(
            "Je sors de l'hôpital, tout va bien",
            "Elle est enceinte mais chut, c'est secret",
            "On va à l'enterrement de tonton jeudi",
            "Il est décédé cette nuit, courage à vous",
            "T'es vraiment un connnnard des fois",
            "J'ai pris des préservatifs au cas où",
            "Franchement ta gueule un peu le matin",
            "Regarde ce que j'ai acheté au marché 🍆",
        ).forEach { assertEquals(it, Reason.SENSITIVE, reason(it)) }
    }

    @Test fun `ordinary messages stay`() {
        listOf(
            "Qui ramène le fromage pour la raclette ?",
            "Je suis en retard, commencez sans moi",
            "RDV 20h30 devant le ciné, soyez là",
            "Le violet te va super bien en vrai",
            "Mets du sucre dans la confiture, pas du sel",
            "J'ai couru 12 km et je le regrette",
            "Je trouve ton concert\nabsolument génial 🔥",
            "On a loupé la place au premier rang",
        ).forEach { assertNull(it, reason(it)) }
    }

    @Test fun `media, notices, short and long texts are not quotes`() {
        assertEquals(Reason.NOT_TEXT, reason("une photo de vacances", kind = Kind.PHOTO))
        assertEquals(Reason.NOT_TEXT, reason("ce message a été supprimé", kind = Kind.DELETED))
        assertEquals(Reason.NOT_TEXT, reason("En attente de ce message. Cela peut prendre du temps."))
        assertEquals(Reason.LENGTH, reason("Mdr"))
        assertEquals(Reason.LENGTH, reason("Anticonstitutionnellement"))
        assertEquals(Reason.LENGTH, reason("😂😂😂 😂😂😂 😂😂😂 😂😂😂"))
        assertEquals(Reason.LENGTH, reason("bla ".repeat(60)))
    }

    @Test fun `a quote never names its author`() {
        assertEquals(Reason.NAMES_AUTHOR, reason("Salut c'est Zoé, ouvrez-moi"))
        assertEquals(Reason.NAMES_AUTHOR, reason("La team zoeee a encore gagné"))
        assertEquals(Reason.NAMES_AUTHOR, reason("Allez #teamhugo on y croit tous", author = "Hugo Petit"))
        assertEquals(Reason.NAMES_AUTHOR, reason("Signé Petit, le plus grand", author = "Hugo Petit"))
        assertNull(reason("Hugo tu viens avec nous demain ?"))
    }

    @Test fun `names and keys`() {
        assertTrue(QuizFilter.isNameless("+33 6 12 34 56 78"))
        assertFalse(QuizFilter.isNameless("Léa 2"))
        assertEquals(QuizFilter.key("Où ça ?!"), QuizFilter.key("ou  caaa"))
        assertTrue(QuizFilter.isSamePerson("léa", "Léa Martin"))
        assertFalse(QuizFilter.isSamePerson("", "Léa"))
        assertFalse(QuizFilter.isSamePerson("Le", "Léa"))
    }
}
