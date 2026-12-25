package com.powermaxv2.ytdownloader.ui.hub

import com.powermaxv2.ytdownloader.core.compress.Level
import com.powermaxv2.ytdownloader.core.compress.SizeGoal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WishesTest {
    private fun first(text: String) = Wishes.read(text).firstOrNull()?.toolId

    @Test fun sentencesFindTheirTool() {
        mapOf(
            "mon fichier est trop lourd" to ToolRegistry.COMPRESSOR,
            "c'est trop gros" to ToolRegistry.COMPRESSOR,
            "ma vidéo ne passe pas sur Discord" to ToolRegistry.COMPRESSOR,
            "Préviens-moi dans 10 minutes" to ToolRegistry.TIMER,
            "cache la plaque sur ma photo" to ToolRegistry.PHOTO_BLUR,
            "écrire à un numéro sans l'enregistrer" to ToolRegistry.DIRECT_CHAT,
            "ma photo de profil est coupée" to ToolRegistry.PROFILE_FIT,
            "je veux lire un vocal sans l'écouter" to ToolRegistry.VOICE_TEXT,
            "signer un contrat sans imprimer" to ToolRegistry.SIGN_PDF,
            "mettre une vidéo au ralenti" to ToolRegistry.VIDEO_SPEED,
            "enlever le GPS de mes photos" to ToolRegistry.WIPER,
            "transformer une vidéo en mp3" to ToolRegistry.CONVERTER,
            "télécharger une vidéo TikTok" to ToolRegistry.DOWNLOADER,
            "mon téléphone est plein" to ToolRegistry.PHOTO_DUPLICATES,
            "whatsapp prend trop de place" to ToolRegistry.CLEANER,
            "partager l'addition entre amis" to ToolRegistry.BILL_SPLIT,
            "ma vidéo est trop longue pour un statut" to ToolRegistry.STATUS_SPLIT,
            "mon cadre est-il droit" to ToolRegistry.LEVEL,
            "couper une vidéo" to ToolRegistry.TRIMMER,
            "monter un dossier pour un appart" to ToolRegistry.DOSSIER,
            "ouvrir une photo heic" to ToolRegistry.CONVERTER,
            "jouer aux échecs" to ToolRegistry.CHESS,
            "compter les points aux fléchettes" to ToolRegistry.DARTS,
            "est-ce que ce mot existe" to ToolRegistry.WORDS,
            "lancer les dés" to ToolRegistry.SCORES,
        ).forEach { (text, tool) -> assertEquals(text, tool, first(text)) }
    }

    @Test fun everyExampleIsUnderstood() = Wishes.examples.forEach { assertTrue(it, Wishes.read(it).isNotEmpty()) }

    @Test fun aPlainSearchIsNotAWish() {
        listOf("", "pdf", "statut", "whatsapp", "karaoké", "bonjour ça va").forEach { assertEquals(it, emptyList<Wish>(), Wishes.read(it)) }
    }

    @Test fun theSentenceSetsTheTool() {
        fun setup(text: String) = Wishes.read(text).first().setup
        assertEquals(WishSetup.Compress(Level.BALANCED, SizeGoal.DISCORD), setup("ma vidéo est trop lourde pour Discord"))
        assertEquals(WishSetup.Compress(Level.STRONG, null), setup("réduire ma vidéo au maximum"))
        assertEquals(null, setup("mon fichier est trop lourd"))
        assertEquals(WishSetup.Speed(0.5), setup("ma vidéo au ralenti"))
        assertEquals(WishSetup.Speed(4.0), setup("accélère ma vidéo x4"))
        assertEquals(WishSetup.Timer(90 * 60_000L), setup("préviens-moi dans 1h30"))
    }

    @Test fun durations() {
        fun ms(text: String) = Wishes.duration(ToolCategories.fold(listOf(text)).split(' '))
        assertEquals(600_000L, ms("dans dix minutes"))
        assertEquals(90_000L, ms("90s"))
        assertEquals(1_800_000L, ms("une demi-heure"))
        assertEquals(5_400_000L, ms("une heure et demie"))
        assertEquals(null, ms("bientôt"))
    }

    @Test fun everyRuleNamesAToolThatIsOut() {
        Wishes.toolIds.forEach { assertTrue(it, ToolRegistry.find(it)?.available == true) }
    }
}
