import com.android.build.api.variant.ApplicationAndroidComponentsExtension

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    // JVM screenshot tests (Robolectric): ./gradlew recordRoborazziDebug writes build/outputs/roborazzi/*.png
    id("io.github.takahirom.roborazzi")
}

// Android has its own version number (android/VERSION), independent from the macOS app.
val appVersionName = rootProject.file("VERSION").readText().trim()
val appVersionCode = appVersionName.split(".").map { it.toInt() }.let { (major, minor, patch) ->
    major * 10_000 + minor * 100 + patch
}

// Release signing: set these environment variables (GitHub secrets in CI) for a stable signature,
// so that new versions install over old ones. Otherwise the debug key is used.
val keystorePath: String? = System.getenv("ANDROID_KEYSTORE_PATH")?.takeIf { it.isNotBlank() && file(it).exists() }

// The libraries whose engines are fetched on the phone (core/engine/EnginePack.kt), as published.
val engineLibraries: Configuration by configurations.creating { isTransitive = false }

// FFmpeg of the Google Play edition: an LGPL build, for 64-bit processors only (core/convert/StoreFfmpeg.kt).
val playFfmpeg: Configuration by configurations.creating { isTransitive = false }

// The same one for the computer running the tests: StoreFfmpegRunTest makes real files with it.
val playFfmpegForTests: Configuration by configurations.creating { isTransitive = false }

// "One APK per processor" and "only these processors" cannot live in the same build: ask for the tasks of the Google Play
// edition (bundlePlay, assemblePlay) on their own.
val buildsPlay = gradle.startParameter.taskNames.any { "play" in it.lowercase() }

android {
    namespace = "com.powermaxv2.ytdownloader"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.powermaxv2.ytdownloader"
        minSdk = 24
        targetSdk = 35
        versionCode = appVersionCode
        versionName = appVersionName
        // core/Edition.kt
        buildConfigField("boolean", "STORE", "false")
    }

    signingConfigs {
        if (keystorePath != null) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("ANDROID_KEY_ALIAS")
                keyPassword = System.getenv("ANDROID_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro", "proguard-full.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
        // The Google Play edition: PLAY_STORE.md. Its manifest, texts and licences are in src/play.
        create("play") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro", "proguard-play.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
            matchingFallbacks += "release"
            buildConfigField("boolean", "STORE", "true")
            if (buildsPlay) ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
        }
    }

    // One APK per processor type (smaller) plus a universal one that works everywhere.
    splits {
        abi {
            isEnable = !buildsPlay
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
            isUniversalApk = true
        }
    }

    compileOptions {
        // java.time (chat tools, memos, signature, quick replies) needs API 26; the app starts at 24.
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    lint {
        // False alarm: every producer here does assign its value, some of them after a withContext.
        disable += "ProduceStateDoesNotAssignValue"
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            // Robolectric downloads its Android jars itself, outside Gradle's cache, and Maven Central sometimes
            // refuses the CI runners: take them from Google's mirror of Maven Central.
            all {
                // The CI log is all that is left of a failed run: it must say why.
                it.testLogging { exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
                // EnginePackTest reads the libraries themselves.
                it.jvmArgumentProviders += CommandLineArgumentProvider { listOf("-Dgulp.engines=${engineLibraries.asPath}", "-Dgulp.ffmpeg=${playFfmpegForTests.asPath}") }
                // The tests read French texts; -PtestLang=ENGLISH or SPANISH shows the screens of another language.
                it.systemProperty("gulp.lang", providers.gradleProperty("testLang").getOrElse("FRENCH"))
                it.systemProperty("robolectric.dependency.repo.id", "google-maven-central-mirror")
                it.systemProperty(
                    "robolectric.dependency.repo.url",
                    "https://maven-central.storage-download.googleapis.com/maven2",
                )
            }
        }
    }

    packaging {
        // Python, FFmpeg and QuickJS are shipped as native libraries and must be extracted on install.
        jniLibs {
            useLegacyPackaging = true
            // The Java bridges of the Tesseract packages: Gulp calls Tesseract's C interface itself.
            excludes += listOf("**/libjnitesseract.so", "**/libjnileptonica.so")
            // Python's and FFmpeg's libraries, two thirds of the APK: installed by core/engine/EnginePacks.kt the first
            // time a tool needs them.
            excludes += listOf("**/libpython.zip.so", "**/libffmpeg.zip.so")
        }
        // Headers and build files that come with those packages.
        resources {
            // PdfBox brings Bouncy Castle; the tables of its post-quantum ciphers serve no PDF.
            excludes += listOf("org/bouncycastle/pqc/**")
            excludes += listOf("lib/arm64-v8a/**", "lib/x86_64/**", "META-INF/native-image/**", "META-INF/maven/org.bytedeco/**")
        }
    }
}

/** The programs of [ffmpeg], as Android installs them: FFmpeg's libraries, and its program under a library's name. */
abstract class PlayFfmpegTask : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val ffmpeg: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @get:Inject
    abstract val archives: ArchiveOperations

    @get:Inject
    abstract val files: FileSystemOperations

    @TaskAction
    fun run() {
        files.sync {
            ffmpeg.forEach { jar -> from(archives.zipTree(jar)) }
            include("lib/*/ffmpeg", "lib/*/lib*.so")
            // The Java bridges: Gulp runs the program.
            exclude("lib/*/libjni*.so")
            eachFile { path = path.removePrefix("lib/").replace(Regex("/ffmpeg$"), "/libgulpffmpeg.so") }
            includeEmptyDirs = false
            into(output)
        }
    }
}

/** The translations without the lines about the downloader and the YouTube player. */
abstract class PlayTextsTask : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val catalogs: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @TaskAction
    fun run() {
        val gone = Regex("yt-dlp|(vidéos? |lien |lecteur |moteur |recherche )(sur )?youtube|youtube(,| impossible| demande| illisible)|téléchargeur", RegexOption.IGNORE_CASE)
        val kept = Regex("Gulp Rewind|WhatsApp|vidéos sur YouTube|YouTube ne donne pas")
        catalogs.forEach { file ->
            val lines = file.readLines().filterNot { line -> line.substringBefore('¦').let { gone.containsMatchIn(it) && !kept.containsMatchIn(it) } }
            output.file("i18n/${file.name}").get().asFile.apply { parentFile.mkdirs() }.writeText(lines.joinToString("\n", postfix = "\n"))
        }
    }
}

extensions.configure<ApplicationAndroidComponentsExtension> {
    beforeVariants(selector().withBuildType("play")) { it.targetSdk = 36 }
    onVariants(selector().withBuildType("play")) { variant ->
        // Kept for ever once the first version is on Google Play.
        variant.applicationId.set("com.powermaxv2.gulp")
        val programs = tasks.register<PlayFfmpegTask>("extractPlayFfmpeg") { ffmpeg.from(playFfmpeg) }
        variant.sources.jniLibs?.addGeneratedSourceDirectory(programs, PlayFfmpegTask::output)
        val texts = tasks.register<PlayTextsTask>("filterPlayTexts") { catalogs.from(fileTree("src/main/assets/i18n")) }
        variant.sources.assets?.addGeneratedSourceDirectory(texts, PlayTextsTask::output)
    }
}

// Not one file of the downloader or of the YouTube player goes into the Google Play edition: R8 cuts the code that calls
// them (core/Edition.kt), and the libraries themselves are left out.
configurations.matching { it.name == "playRuntimeClasspath" }.configureEach {
    exclude(group = "io.github.junkfood02.youtubedl-android")
    exclude(group = "androidx.media3")
}

dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.4")
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    // Installs src/main/baseline-prof.txt (and the libraries' own profiles) for an APK that does not come from a store.
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
    // First frame of a video as a thumbnail (Statuts).
    implementation("io.coil-kt:coil-video:2.7.0")
    // Markdown → HTML in the Convertisseur (BSD-2-Clause).
    implementation("org.commonmark:commonmark:0.24.0")
    // QR code tool: reading and writing codes (ZXing, Apache-2.0) and the live camera (CameraX, Apache-2.0).
    implementation("com.google.zxing:core:3.5.3")
    val cameraX = "1.4.1"
    implementation("androidx.camera:camera-camera2:$cameraX")
    implementation("androidx.camera:camera-lifecycle:$cameraX")
    implementation("androidx.camera:camera-view:$cameraX")
    // Assembleur PDF: copies PDF pages as they are, text included (Apache-2.0).
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
    // Vocaux en texte: offline speech recognition (Vosk / Kaldi, Apache-2.0; pulls JNA 5.18.1, Apache-2.0).
    implementation("com.alphacephei:vosk-android:0.3.75")

    // Scanner: offline text recognition (Tesseract 5 and Leptonica, Apache-2.0 / BSD-2-Clause), only the native libraries,
    // called through JNA (already here for Vosk). Built for 64-bit processors only, 16 KB pages included: the function is
    // hidden on the others.
    val tesseract = "org.bytedeco:tesseract:5.5.3-1.5.14"
    val leptonica = "org.bytedeco:leptonica:1.87.0-1.5.14"
    listOf("android-arm64", "android-x86_64").forEach { abi ->
        implementation("$tesseract:$abi@jar")
        implementation("$leptonica:$abi@jar")
    }

    // yt-dlp + Python + FFmpeg + QuickJS packaged for Android. With another version, core/engine/EnginePack.kt changes
    // too (EnginePackTest says so).
    // Its unzipping, links included, and its notes of what is installed (core/engine/EnginePacks.kt).
    implementation("io.github.junkfood02.youtubedl-android:common:0.18.1")
    listOf("library", "ffmpeg").forEach { part ->
        implementation("io.github.junkfood02.youtubedl-android:$part:0.18.1")
        engineLibraries("io.github.junkfood02.youtubedl-android:$part:0.18.1@aar")
    }

    listOf("android-arm64", "android-x86_64").forEach { abi -> playFfmpeg("org.bytedeco:ffmpeg:8.0.1-1.5.13:$abi@jar") }
    playFfmpegForTests("org.bytedeco:ffmpeg:8.0.1-1.5.13:linux-x86_64@jar")

    // Lecteur YouTube: native video player with adaptive stream merging and HLS support (Apache-2.0).
    val media3 = "1.5.1"
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-exoplayer-hls:$media3")
    implementation("androidx.media3:media3-ui:$media3")

    // Screenshot tests of the three interfaces (src/test, Robolectric + Roborazzi).
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.32.2")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.32.2")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-junit-rule:1.32.2")
    testImplementation(composeBom)
    testImplementation("androidx.compose.ui:ui-test-junit4")
    // The same text recognition for the computer running the tests: TesseractReaderTest reads a real page.
    testImplementation("$tesseract:linux-x86_64@jar")
    testImplementation("$leptonica:linux-x86_64@jar")
    testImplementation("net.java.dev.jna:jna:5.18.1@jar")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
