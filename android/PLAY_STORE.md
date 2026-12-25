# Gulp sur Google Play

Gulp existe en deux éditions, faites avec le même code :

| | Édition complète | Édition Google Play |
|---|---|---|
| Identifiant | `com.powermaxv2.ytdownloader` | `com.powermaxv2.gulp` (définitif après le premier envoi) |
| Commande | `./gradlew assembleRelease` | `./gradlew bundlePlay` (AAB) ou `assemblePlay` (APK d'essai) |
| Mises à jour | dépôt public `gulp-releases`, installées par Gulp | Google Play |
| En moins | | Téléchargeur vidéo, Lecteur YouTube, Doublons photos |
| FFmpeg | GPL (x264, x265), téléchargé au premier besoin | LGPL (OpenH264), livré avec l'app |
| Processeurs | tous | 64 bits (`arm64-v8a`, `x86_64`) |

Les deux peuvent être installées côte à côte ; elles ne partagent pas leurs données.

## Comment c'est fait

- `core/Edition.kt` : `Edition.STORE` est une constante. R8 retire du paquet tout ce qui est derrière.
- `src/play` : manifeste (permissions et composants retirés), textes, licences affichées dans les Réglages.
- `core/convert/StoreFfmpeg.kt` : traduit les commandes FFmpeg pour les encodeurs disponibles. À qualité proche, une
  vidéo pèse plus lourd qu'avec x264 (de 2 à 4 fois dans nos essais) ; le Compresseur vise donc un débit, pas une qualité. Le MKV est en H.264 au lieu de H.265, l'OGG en Opus.
- `ci/check-play-edition.sh` : échoue s'il reste une permission, un composant, une bibliothèque ou une adresse interdits,
  ou une bibliothèque native qui n'accepte pas les pages de 16 Ko.
- `src/testPlay` : ouvre les écrans et tous les outils de cette édition.
- Un nouvel outil est dans les deux éditions, sauf s'il est mis derrière `Edition.STORE`. S'il demande une permission,
  vérifier les règles de Google Play et la liste attendue par `StoreEditionTest`.
- Lancer les tâches `play` seules : elles changent le découpage par processeur.

## Première mise en ligne (à la main, une seule fois)

1. Créer un compte développeur sur <https://play.google.com/console>, puis l'app « Gulp ».
2. Envoyer l'AAB (`app/build/outputs/bundle/play/app-play.aab`, ou l'artefact du build GitHub d'une version, signé avec
   la clé de publication) dans « Tests internes », et accepter la signature par Google Play.
3. Remplir la fiche : textes, captures, icône, classification du contenu, public visé.
4. Donner l'adresse d'une page publique de confidentialité. Un dépôt privé ne peut pas la servir.
5. Remplir « Sécurité des données » : l'app n'envoie aucune donnée à son auteur.
6. Un compte personnel récent doit passer par un test fermé (12 testeurs pendant 14 jours) avant la production.

## Mises à jour suivantes

Pousser le tag `android-vX.Y.Z`. GitHub envoie alors l'AAB dans la piste « Tests internes » si ce secret existe :

- `PLAY_SERVICE_ACCOUNT_JSON` : la clé d'un compte de service Google Cloud invité dans la Play Console, limité à cette app.

Il reste à promouvoir la version vers la production dans la Play Console.

## Passer le dépôt du code en privé

1. Créer le dépôt public `powermaxv2/gulp-releases`, avec un README (un dépôt vide ne peut pas avoir de release).
2. Ajouter ici le secret `RELEASES_TOKEN` : un jeton limité à `gulp-releases`, « Contents : read and write ».
3. Publier la version de transition, tant que le dépôt du code est public : Gulp 1.19 et avant ne lisent que celui-ci.
4. Attendre que les téléphones l'aient installée, puis passer `IA_ytb` en privé.

Un téléphone resté en 1.19 devra installer la version suivante à la main depuis `gulp-releases`. L'app macOS et
`install.sh` lisent encore `IA_ytb` et ne trouveront plus rien une fois le dépôt privé.
