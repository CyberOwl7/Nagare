import javax.inject.Inject

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

/** Reads a value from the environment first, then from Gradle properties (-P or ~/.gradle/gradle.properties). */
fun setting(env: String, prop: String): String? =
    System.getenv(env)?.takeIf { it.isNotBlank() } ?: (findProperty(prop) as String?)?.takeIf { it.isNotBlank() }

val releaseKeystore = setting("NAGARE_KEYSTORE", "nagare.keystore")

// Git short sha (+ -dirty.<hash>) shown next to the version; see buildSrc/src/main/kotlin/BuildId.kt.
val buildId: String = providers.of(BuildIdSource::class) {
    parameters.rootDir.set(rootProject.layout.projectDirectory)
    parameters.override.set(providers.environmentVariable(BuildId.ENV))
}.get()

android {
    namespace = "io.github.cyberowl7.nagare"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "io.github.cyberowl7.nagare"
        minSdk = 26
        targetSdk = 36
        versionCode = (setting("NAGARE_VERSION_CODE", "nagare.versionCode") ?: "1").toInt()
        versionName = setting("NAGARE_VERSION_NAME", "nagare.versionName") ?: "0.1.0"
        // AniList client ID for the OAuth login (not a secret: implicit grant). Users can also set one in Settings.
        buildConfigField("String", "ANILIST_CLIENT_ID", "\"${setting("ANILIST_CLIENT_ID", "nagare.anilistClientId") ?: ""}\"")
        buildConfigField("String", "BUILD_ID", "\"$buildId\"")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = file(releaseKeystore)
                storePassword = setting("NAGARE_KEYSTORE_PASSWORD", "nagare.keystorePassword")
                keyAlias = setting("NAGARE_KEY_ALIAS", "nagare.keyAlias")
                keyPassword = setting("NAGARE_KEY_PASSWORD", "nagare.keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
    }

    // arm64-v8a only (native torrent + libass + FFmpeg libraries are large; nearly every phone is arm64).
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a")
            isUniversalApk = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "/META-INF/LICENSE*", "/META-INF/NOTICE*")
        jniLibs.useLegacyPackaging = false
        // Nagare's own libtorrent4j build keeps its symbol table so native crash reports name the functions; AGP would
        // otherwise strip it, but only on machines with an NDK installed.
        jniLibs.keepDebugSymbols += "**/libtorrent4j.so"
    }

    testOptions.unitTests.isIncludeAndroidResources = true

    lint {
        abortOnError = true
        warningsAsErrors = false
        disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion")
    }
}

/** Takes one native library out of an AAR, for every ABI, laid out as a jniLibs folder. */
abstract class LibraryFromAar @Inject constructor(
    private val archives: ArchiveOperations,
    private val fs: FileSystemOperations,
) : DefaultTask() {
    @get:InputFiles abstract val aar: ConfigurableFileCollection

    @get:Input abstract val library: Property<String>

    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @TaskAction
    fun extract() {
        fs.sync {
            from(archives.zipTree(aar.singleFile)) {
                include("jni/*/${library.get()}")
                eachFile { path = path.removePrefix("jni/") }
                includeEmptyDirs = false
            }
            into(outputDir)
        }
    }
}

// libass 0.17.5, from ass-kt's next version. The 0.17.4 that ass-media 0.5.1 brings writes past its memory on a crafted
// subtitle file (CVE-2026-61627), and subtitles come with whatever is played. ass-media's own next version needs a
// newer Media3 than the FFmpeg decoder has a build for. libass's C interface is the same in both (its headers differ in
// the version number only), so ass-kt 0.5.1's libasskt.so works with either. The app's own native libraries win over a
// dependency's. Once ass-media brings libass 0.17.5 or newer, this goes.
val libassAar: Configuration = configurations.create("libassAar") {
    isCanBeConsumed = false
    isTransitive = false
    attributes {
        attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
        attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.LIBRARY))
    }
}
dependencies { libassAar(libs.ass.kt.libass) }

val extractLibass = tasks.register<LibraryFromAar>("extractLibass") {
    aar.from(libassAar)
    library.set("libass.so")
}

/** Puts the licence files from the repository's root into the APK, for Settings → About → Licences. */
abstract class FilesAsAssets @Inject constructor(private val fs: FileSystemOperations) : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val files: ConfigurableFileCollection

    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @TaskAction
    fun copy() {
        fs.sync {
            from(files)
            into(outputDir)
        }
    }
}

val licenceAssets = tasks.register<FilesAsAssets>("licenceAssets") {
    files.from(rootProject.file("LICENSE"), rootProject.file("THIRD-PARTY-NOTICES.txt"))
}

androidComponents {
    onVariants { variant ->
        variant.sources.jniLibs?.addGeneratedSourceDirectory(extractLibass, LibraryFromAar::outputDir)
        variant.sources.assets?.addGeneratedSourceDirectory(licenceAssets, FilesAsAssets::outputDir)
    }
}

composeCompiler {
    stabilityConfigurationFiles.add(layout.projectDirectory.file("compose-stability.conf"))
}

dependencies {
    implementation(project(":core:data"))
    implementation(project(":core:net"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.splashscreen)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.service)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.browser)
    implementation(libs.androidx.work.runtime)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)
    debugImplementation(libs.compose.ui.tooling)
    debugImplementation(libs.compose.ui.test.manifest)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.androidx.hilt.work)
    implementation(libs.androidx.hilt.viewmodel.compose)
    ksp(libs.androidx.hilt.compiler)

    implementation(libs.media3.exoplayer)
    implementation(libs.media3.ui)
    implementation(libs.media3.session)
    implementation(libs.ass.media)
    implementation(libs.jellyfin.ffmpeg)

    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)

    testImplementation(libs.junit)
    testImplementation(libs.truth)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    testImplementation(libs.hilt.android.testing)
    testImplementation(libs.coil.test)
    testImplementation(libs.androidx.work.testing)
    kspTest(libs.hilt.compiler)
}

tasks.withType<Test>().configureEach {
    // Screenshots from the Robolectric UI test land here (see AppSmokeTest).
    systemProperty("nagare.screenshotDir", layout.buildDirectory.dir("screenshots").get().asFile.absolutePath)
    // Extra JVM flags for diagnosing test-process crashes, e.g. -PnagareTestJvmArgs="-Xcheck:jni".
    providers.gradleProperty("nagareTestJvmArgs").orNull?.let { args -> jvmArgs(args.split(' ').filter { it.isNotBlank() }) }
    testLogging {
        events("skipped", "failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
