# Composants tiers

Gulp (Android) et YT Downloader (macOS) s'appuient sur les logiciels libres ci-dessous. Ce fichier liste leurs
auteurs et leurs licences, comme ces licences le demandent. Les textes complets sont dans les liens indiqués
(et dans [`LICENSE`](LICENSE) pour la GPL-3.0, [`LICENSES/OFL-1.1.txt`](LICENSES/OFL-1.1.txt) pour les polices).

## Intégrés à l'APK Android

| Composant | Version | Licence | Source |
|---|---|---|---|
| youtubedl-android (`library`, `ffmpeg`) | 0.18.1 | GPL-3.0 | https://github.com/JunkFood02/youtubedl-android |
| yt-dlp | inclus dans youtubedl-android, mis à jour depuis GitHub | Unlicense | https://github.com/yt-dlp/yt-dlp |
| Python | 3.8 (inclus dans youtubedl-android) | Python Software Foundation License | https://www.python.org/downloads/source/ |
| FFmpeg | build Termux (inclus dans youtubedl-android), compilé avec `--enable-gpl --enable-version3` | GPL-3.0 | https://ffmpeg.org/download.html · recette : https://github.com/termux/termux-packages/tree/master/packages/ffmpeg |
| x264, x265 (via FFmpeg) | build Termux | GPL-2.0-or-later | https://code.videolan.org/videolan/x264 · https://bitbucket.org/multicoreware/x265_git |
| QuickJS | inclus dans youtubedl-android | MIT | https://bellard.org/quickjs/ |
| Jetpack Compose (BOM 2024.12.01), AndroidX Core, Activity, Lifecycle | voir `android/app/build.gradle.kts` | Apache-2.0 | https://developer.android.com/jetpack/androidx |
| Kotlin standard library, kotlinx.coroutines 1.9.0 | | Apache-2.0 | https://github.com/JetBrains/kotlin · https://github.com/Kotlin/kotlinx.coroutines |
| Coil (`coil-compose`, `coil-video`) | 2.7.0 | Apache-2.0 | https://github.com/coil-kt/coil |
| commonmark-java | 0.24.0 | BSD-2-Clause, texte : [`LICENSES/commonmark-java-BSD-2-Clause.txt`](LICENSES/commonmark-java-BSD-2-Clause.txt) | Copyright (c) 2015, Atlassian Pty Ltd · https://github.com/commonmark/commonmark-java |
| Listes de mots `an-array-of-french-words`, `an-array-of-english-words`, `an-array-of-spanish-words` (accents retirés, liste française complétée, voir `android/scripts/build_words.py`) | 2.0.0 | MIT, texte : [`LICENSES/an-array-of-words-MIT.txt`](LICENSES/an-array-of-words-MIT.txt) | Copyright (c) 2014, 2016 Zeke Sikelianos · https://github.com/words · d'après https://github.com/lorenbrichter/Words |
| ZXing (`core`) | 3.5.3 | Apache-2.0 | Copyright ZXing authors · https://github.com/zxing/zxing |
| AndroidX CameraX (`camera-camera2`, `camera-lifecycle`, `camera-view`) | 1.4.1 | Apache-2.0 | https://developer.android.com/jetpack/androidx/releases/camera |
| AndroidX Media3 (`media3-exoplayer`, `media3-exoplayer-hls`, `media3-ui`), Lecteur YouTube | 1.5.1 | Apache-2.0 | https://developer.android.com/jetpack/androidx/releases/media3 |
| PdfBox-Android (portage Android d'Apache PDFBox et FontBox), Assembleur PDF | 2.0.27.0 | Apache-2.0. Avis d'Apache PDFBox : « Apache PDFBox, Copyright 2014 The Apache Software Foundation. This product includes software developed at The Apache Software Foundation (http://www.apache.org/). » | https://github.com/TomRoush/PdfBox-Android · https://pdfbox.apache.org |
| Fichiers inclus dans PdfBox-Android : police Liberation Sans, métriques AFM des 14 polices standard d'Adobe, CMaps d'Adobe | | SIL OFL 1.1 (Liberation Sans) · licence Adobe des fichiers AFM (redistribution libre) · BSD-3-Clause (CMaps Adobe) | https://github.com/liberationfonts · https://github.com/adobe-type-tools/cmap-resources |
| Bouncy Castle (`bcprov`, `bcpkix`, `bcutil`, dépendances de PdfBox-Android) | 1.72 | Licence Bouncy Castle (type MIT) | https://www.bouncycastle.org/licence.html |
| Vosk (`vosk-android`, bibliothèque de reconnaissance vocale basée sur Kaldi), Vocaux en texte | 0.3.75 | Apache-2.0. Copyright Alpha Cephei Inc. Inclut Kaldi (Apache-2.0) et OpenFST (Apache-2.0) | https://github.com/alphacep/vosk-api · https://github.com/kaldi-asr/kaldi |
| JNA (Java Native Access, dépendance de Vosk) | 5.18.1 | Apache-2.0 (double licence Apache-2.0 / LGPL-2.1, utilisée ici sous Apache-2.0) | https://github.com/java-native-access/jna |
| Tesseract OCR (bibliothèque native, paquet Bytedeco), Scanner | 5.5.3 | Apache-2.0 | https://github.com/tesseract-ocr/tesseract · https://github.com/bytedeco/javacpp-presets |
| Leptonica (bibliothèque native, paquet Bytedeco, dépendance de Tesseract) | 1.87.0 | BSD-2-Clause | Copyright (C) 2001-2020 Leptonica · http://www.leptonica.org |
| Modèle français de Tesseract (`tessdata_fast`, `fra.traineddata`) | | Apache-2.0 | https://github.com/tesseract-ocr/tessdata_fast |
| Bricolage Grotesque | | SIL OFL 1.1 | Copyright 2022 The Bricolage Grotesque Project Authors (https://github.com/ateliertriay/bricolage) |
| JetBrains Mono | | SIL OFL 1.1 | Copyright 2020 The JetBrains Mono Project Authors (https://github.com/JetBrains/JetBrainsMono) |
| Archivo Black | | SIL OFL 1.1 | Copyright 2017 The Archivo Black Project Authors (https://github.com/Omnibus-Type/ArchivoBlack) |
| Pixelify Sans (graisse 700, jeu latin) | | SIL OFL 1.1 | Copyright 2021 The Pixelify Sans Project Authors (https://github.com/eifetx/Pixelify-Sans) |
| VT323 (jeu latin, agrandie) | | SIL OFL 1.1 | Copyright 2011, The VT323 Project Authors (peter.hull@oikoi.com) |
| Patrick Hand (jeu latin) | | SIL OFL 1.1 | Copyright (c) 2010-2012 Patrick Wagesreiter (mail@patrickwagesreiter.at) |
| Righteous | | SIL OFL 1.1 | Copyright (c) 2011 by Brian J. Bonislawsky DBA Astigmatic (AOETI), with Reserved Font Names "Righteous" |
| Atkinson Hyperlegible (jeu latin) | | SIL OFL 1.1 | Copyright 2020 Braille Institute of America, Inc. |

L'édition Google Play ne contient ni youtubedl-android, ni yt-dlp, ni Python, ni QuickJS, ni Media3, ni le FFmpeg sous GPL.
Elle contient FFmpeg 8.0.1 sous LGPL-3.0 (paquet Bytedeco) ; sa liste complète et les textes des licences sont dans
[`android/app/src/play/assets/licences`](android/app/src/play/assets/licences), et dans les Réglages de cette édition.

### Code source des binaires embarqués

L'APK contient des binaires compilés (QuickJS, lanceurs de Python et de FFmpeg) fournis par youtubedl-android. Les
bibliothèques de Python, FFmpeg, x264 et x265 sont téléchargées par l'app depuis le même paquet, publié sur Maven Central.
Leur code source correspondant est disponible auprès de leurs projets d'origine, aux adresses ci-dessus, et les
instructions de compilation sont dans le dépôt youtubedl-android (`BUILD_PYTHON.md`, `BUILD_FFMPEG.md`).
Si vous ne parvenez pas à obtenir le code source correspondant à une version publiée de Gulp, ouvrez une issue
sur ce dépôt : il vous sera fourni, pendant au moins trois ans après la dernière publication de cette version.

## Téléchargé par l'app Android sur le téléphone

Vocaux en texte télécharge une seule fois, à la première transcription, le modèle de reconnaissance vocale français.
Il n'est pas inclus dans l'APK. L'app vérifie sa taille et son empreinte SHA-256 avant de l'installer dans ses
fichiers privés ; il peut être supprimé depuis l'outil.

| Composant | Licence | Source |
|---|---|---|
| Modèle Vosk `vosk-model-small-fr-0.22` (42 Mo, français) | Apache-2.0, Copyright Alpha Cephei Inc. | https://alphacephei.com/vosk/models |

## Téléchargés par l'app macOS sur votre Mac

L'app macOS n'embarque aucun de ces outils : elle les télécharge au premier lancement depuis leurs sources
officielles et vérifie leur empreinte SHA-256.

| Composant | Licence | Source |
|---|---|---|
| yt-dlp (`yt-dlp_macos`) | Unlicense (les composants qu'il inclut gardent leurs licences) | https://github.com/yt-dlp/yt-dlp |
| FFmpeg / ffprobe 6.1.1 (builds evermeet.cx et osxexperts.net, miroir `eugeneware/ffmpeg-static`) | GPL | https://ffmpeg.org · https://github.com/eugeneware/ffmpeg-static |
| Deno | MIT | https://github.com/denoland/deno |

## Outils de compilation présents dans le dépôt

| Composant | Licence |
|---|---|
| Gradle Wrapper (`android/gradle/wrapper/`) | Apache-2.0 |

## Marques

YouTube est une marque de Google LLC. Instagram et Facebook sont des marques de Meta Platforms, Inc.
X est une marque de X Corp. TikTok est une marque de ByteDance Ltd. Snapchat est une marque de Snap Inc.
BeReal est une marque de BeReal SAS. Ce projet n'est ni affilié à ces sociétés, ni approuvé ou soutenu par elles.
