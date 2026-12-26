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
        // The app's own libass.so (src/main/jniLibs, from scripts/build-libass.sh) wins over the one ass-media brings: that
        // has older versions of libass and FreeType, which write past their memory on crafted subtitles and fonts, and
        // both come with whatever is played. libass's C interface is the same, so ass-kt's libasskt.so works with either.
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
    testImplementation(libs.androidx.room.runtime) // the database, for repositories a test builds itself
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
