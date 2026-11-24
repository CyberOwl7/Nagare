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

// libtorrent's desktop native library, so unit tests can run the engine against a real local seeder.
val desktopNative: Configuration = configurations.create("desktopNative")
dependencies { desktopNative(libs.libtorrent4j.linux) }

abstract class ExtractNativeLibs @Inject constructor(
    private val archives: ArchiveOperations,
    private val fs: FileSystemOperations,
) : DefaultTask() {
    @get:InputFiles abstract val jars: ConfigurableFileCollection

    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @TaskAction
    fun extract() {
        fs.sync {
            jars.forEach { jar ->
                from(archives.zipTree(jar)) {
                    include("lib/x86_64/*.so")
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
    outputDir.set(layout.buildDirectory.dir("desktop-native"))
}

tasks.withType<Test>().configureEach {
    dependsOn(extractDesktopNative)
    systemProperty("libtorrent4j.jni.path", layout.buildDirectory.file("desktop-native/libtorrent4j.so").get().asFile.absolutePath)
    testLogging {
        events("skipped", "failed")
        showStandardStreams = true
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
