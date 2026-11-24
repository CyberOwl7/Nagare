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
    // Java bindings; the per-ABI artifacts carry libtorrent4j.so.
    api(libs.libtorrent4j)
    implementation(libs.libtorrent4j.arm64)
    implementation(libs.libtorrent4j.arm)
    implementation(libs.libtorrent4j.x86)
    implementation(libs.libtorrent4j.x8664)
    implementation(libs.javax.inject)

    testImplementation(libs.junit)
    testImplementation(libs.truth)
    testImplementation(libs.kotlinx.coroutines.test)
}

// libtorrent's desktop native library for the build machine's OS, so unit tests can run the engine against a real
// local seeder. On other platforms there is none and that test is skipped.
data class DesktopNative(val jar: Provider<MinimalExternalModuleDependency>, val entry: String)

val hostOs: String = System.getProperty("os.name").lowercase()
val hostArch: String = System.getProperty("os.arch").lowercase()
val desktopNativeLib: DesktopNative? = when {
    "windows" in hostOs && hostArch in setOf("amd64", "x86_64") -> DesktopNative(libs.libtorrent4j.windows, "lib/x86_64/libtorrent4j.dll")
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
    testLogging {
        events("skipped", "failed")
        showStandardStreams = true
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
