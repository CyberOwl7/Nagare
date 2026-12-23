import javax.inject.Inject

plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "io.github.cyberowl7.nagare.core.torrent"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    defaultConfig {
        minSdk = 26
        consumerProguardFiles("consumer-rules.pro")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions.unitTests.isReturnDefaultValues = true
}

dependencies {
    api(project(":core:model"))
    implementation(libs.kotlinx.coroutines.android)
    // Java bindings. The Android native libraries are Nagare's own build of the same version, with thread-safe
    // OpenSSL (src/main/jniLibs, from scripts/build-libtorrent4j.sh); upstream's crashed the threaded disk engine.
    api(libs.libtorrent4j)
    implementation(libs.javax.inject)

    testImplementation(libs.junit)
    testImplementation(libs.truth)
    testImplementation(libs.kotlinx.coroutines.test)
}

// The JNI glue in src/main/jniLibs comes from one libtorrent4j tag, and the Java bindings must be the same version.
val nativeTag = rootProject.file("scripts/build-libtorrent4j.sh").readLines()
    .first { it.startsWith("LT4J_TAG=") }.substringAfter("LT4J_TAG=v")
check(nativeTag == libs.versions.libtorrent4j.get()) {
    "libtorrent4j ${libs.versions.libtorrent4j.get()}, but src/main/jniLibs is built from $nativeTag: set LT4J_TAG in " +
        "scripts/build-libtorrent4j.sh and run it (Linux), or keep the versions equal"
}

// libtorrent's desktop native library for the build machine's OS, so unit tests can run the engine against a real
// local seeder. On other platforms there is none and that test is skipped. Not on Windows: Nagare runs only on
// Android, and upstream's Windows build behaves differently there (a v1 seeder unreachable, the threaded disk engine
// reporting pieces as in the file before they are), which blocked releases built on Windows.
data class DesktopNative(val jar: Provider<MinimalExternalModuleDependency>, val entry: String)

val hostOs: String = System.getProperty("os.name").lowercase()
val hostArch: String = System.getProperty("os.arch").lowercase()
val desktopNativeLib: DesktopNative? = when {
    "linux" in hostOs && hostArch in setOf("amd64", "x86_64") -> DesktopNative(libs.libtorrent4j.linux, "lib/x86_64/libtorrent4j.so")
    ("mac" in hostOs || "darwin" in hostOs) && hostArch == "aarch64" -> DesktopNative(libs.libtorrent4j.macos, "lib/arm64/libtorrent4j.dylib")
    else -> null
}

val desktopNative: Configuration = configurations.create("desktopNative")
desktopNativeLib?.let { dependencies { desktopNative(it.jar) } }

abstract class ExtractNativeLibs @Inject constructor(
    private val archives: ArchiveOperations,
    private val fs: FileSystemOperations,
) : DefaultTask() {
    @get:InputFiles abstract val jars: ConfigurableFileCollection

    @get:Input abstract val entry: Property<String>

    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @TaskAction
    fun extract() {
        fs.sync {
            jars.forEach { jar ->
                from(archives.zipTree(jar)) {
                    include(entry.get())
                    eachFile { path = name }
                    includeEmptyDirs = false
                }
            }
            into(outputDir)
        }
    }
}

val extractDesktopNative = tasks.register<ExtractNativeLibs>("extractDesktopNative") {
    jars.from(desktopNative)
    entry.set(desktopNativeLib?.entry ?: "none")
    outputDir.set(layout.buildDirectory.dir("desktop-native"))
}

tasks.withType<Test>().configureEach {
    dependsOn(extractDesktopNative)
    desktopNativeLib?.let { native ->
        val file = layout.buildDirectory.file("desktop-native/" + native.entry.substringAfterLast('/')).get().asFile
        systemProperty("libtorrent4j.jni.path", file.absolutePath)
    }
    // libtorrent replaces the JVM's SIGSEGV handler, and the JVM needs that signal for its null checks: every few runs a
    // test JVM died of one. The JDK's libjsig keeps both handlers. (Android chains them by itself.)
    if ("linux" in hostOs) {
        val signalChaining = File(System.getProperty("java.home"), "lib/libjsig.so")
        if (signalChaining.isFile) environment("LD_PRELOAD", signalChaining.path)
    }
    testLogging {
        events("skipped", "failed")
        showStandardStreams = true
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
