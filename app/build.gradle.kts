import java.io.File
import java.util.Properties
import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations
import javax.inject.Inject

plugins {
    id("com.android.application")
}

android {
    namespace = "com.fskeyboard.ime"
    compileSdk = 36

    val commitCount = providers.exec {
        commandLine("git", "rev-list", "--count", "HEAD")
        workingDir = rootProject.layout.projectDirectory.asFile
        isIgnoreExitValue = true
    }.standardOutput.asText.map { text ->
        text.trim().toIntOrNull()?.takeIf { it > 0 } ?: 1
    }.get()

    defaultConfig {
        applicationId = "com.fskeyboard.ime"
        minSdk = 26
        targetSdk = 36
        // -PversionCode overrides the commit count. A shallow clone reports too small a number.
        versionCode = (findProperty("versionCode") as? String)?.toIntOrNull() ?: commitCount
        versionName = (findProperty("versionName") as? String) ?: "0.1.$commitCount"
        ndk {
            abiFilters += "arm64-v8a"
        }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    val releaseKeystore = loadReleaseKeystore()

    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        if (releaseKeystore != null) {
            create("release") {
                storeFile = releaseKeystore.store
                storePassword = releaseKeystore.storePassword
                keyAlias = releaseKeystore.alias
                keyPassword = releaseKeystore.keyPassword
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            signingConfig = signingConfigs.getByName("debug")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            if (releaseKeystore != null) {
                signingConfig = signingConfigs.getByName("release")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        buildConfig = false
    }

    androidResources {
        noCompress += listOf("bin", "onnx")
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation("androidx.core:core:1.17.0")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.31.0")
    // On-device handwriting. Models download on first use through RemoteModelManager.
    implementation("com.google.mlkit:digital-ink-recognition:18.1.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.16")
    testImplementation("com.microsoft.onnxruntime:onnxruntime:1.31.0")
    // android.jar has only empty org.json classes outside Robolectric, and the engine reads its models' JSON.
    testImplementation("org.json:json:20250517")
    androidTestImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:core:1.6.1")
}

configurations.configureEach {
    if (name.contains("UnitTest", ignoreCase = true) && name.endsWith("RuntimeClasspath")) {
        exclude(group = "com.microsoft.onnxruntime", module = "onnxruntime-android")
    }
}

tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
    maxHeapSize = "3g"
    testLogging {
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        showStandardStreams = true
    }
}

// The public 靈犀 pack is local. -PbundleLingxi=false skips the copy so CI can build without it.
val bundleLingxiFlag = (
    findProperty("bundleLingxi") ?: rootProject.findProperty("bundleLingxi")
)?.toString()
val bundleLingxi = !bundleLingxiFlag.orEmpty().equals("false", ignoreCase = true)

// -PbundleFsModel=true packages the old build of 飛雪 (fs_model) for the 靈犀 engine: its pack mixed with
// BopoMola's language model and supplement words (fetched by tools/fetch-bopomola.sh into
// data/bopomola). Goes away with that engine. See docs/fs-model.md.
val bundleFsModelFlag = (
    findProperty("bundleFsModel") ?: rootProject.findProperty("bundleFsModel")
)?.toString()
val bundleFsModel = bundleLingxi && bundleFsModelFlag.orEmpty().equals("true", ignoreCase = true)

val lingxiLexiconFile = rootProject.layout.projectDirectory.file("data/lingxi/data/lexicon.bin")

// Writes 飛雪's lm.bin, lexicon.bin and supplement marker into build/generated/fs_model.
// The classpath is the debug Kotlin output of this AGP version; an AGP upgrade may move it.
// FsModel.kt and LingxiFormat.kt use no Android API.
val buildFsModel = if (bundleFsModel) {
    tasks.register<BuildFsModelTask>("buildFsModel") {
        val bopomola = rootProject.layout.projectDirectory.dir("data/bopomola")
        lexicon.set(lingxiLexiconFile)
        lm.set(rootProject.layout.projectDirectory.file("data/lingxi/data/lm.bin"))
        bopomolaFiles.from(
            bopomola.file("bigram.sjlm"),
            bopomola.file("overlay-add.tsv"),
            bopomola.file("sandhi-add.tsv"),
            bopomola.file("names-add.tsv"),
        )
        bopomolaDirectory.set(bopomola)
        mergedLexicon.set(layout.buildDirectory.file("generated/fs_model/lexicon.bin"))
        mixedLm.set(layout.buildDirectory.file("generated/fs_model/lm.bin"))
        marker.set(layout.buildDirectory.file("generated/fs_model/lexicon.merged"))
        classpath.from(layout.buildDirectory.dir("intermediates/built_in_kotlinc/debug/compileDebugKotlin/classes"))
        classpath.from(configurations.named("debugCompileClasspath"))
        algorithmFiles.from(
            layout.projectDirectory.file("src/main/java/com/fskeyboard/ime/lingxi/FsModel.kt"),
            layout.projectDirectory.file("src/main/java/com/fskeyboard/ime/lingxi/LingxiLexiconMerge.kt"),
            layout.projectDirectory.file("src/main/java/com/fskeyboard/ime/lingxi/LingxiFormat.kt"),
        )
        dependsOn("compileDebugKotlin")
    }
} else {
    null
}

if (bundleLingxi) {
    val copyLingxiPack = tasks.register<CopyLingxiPackTask>("copyLingxiPack") {
        val root = rootProject.layout.projectDirectory.dir("data/lingxi")
        sourceDirectory.set(root)
        outputDirectory.set(layout.buildDirectory.dir("generated/lingxiAssets"))
        val lexicon = root.file("data/lexicon.bin").asFile
        sourcePresent.set(lexicon.isFile)
        if (lexicon.isFile) sourceStamp.set("${lexicon.length()}:${lexicon.lastModified()}")
        if (buildFsModel != null) {
            mergedLexicon.set(buildFsModel.flatMap { it.mergedLexicon })
            mergedMarker.set(buildFsModel.flatMap { it.marker })
            mixedLm.set(buildFsModel.flatMap { it.mixedLm })
        }
    }
    androidComponents.onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(
            copyLingxiPack,
            CopyLingxiPackTask::outputDirectory,
        )
    }
}

// 飛雪's word tables, fetched by tools/fetch-feixue.sh, become the word pack that the engine reads. Without
// them there is no pack, and the test that measures the engine is skipped.
val feixue = rootProject.layout.projectDirectory.dir("data/feixue")
val wordTables = listOf("words", "unigrams", "bigrams").map { feixue.file("$it.tsv.gz") }
if (wordTables.all { it.asFile.isFile }) {
    val packWords = tasks.register<PackWordsTask>("packWords") {
        tables.from(wordTables)
        folder.set(feixue)
        pack.set(feixue.file("words.pack"))
        writer.from(layout.projectDirectory.dir("src/main/java/com/fskeyboard/ime/decoder"))
        // As for buildFsModel above. The tool uses no Android API.
        classpath.from(layout.buildDirectory.dir("intermediates/built_in_kotlinc/debug/compileDebugKotlin/classes"))
        classpath.from(configurations.named("debugCompileClasspath"))
        dependsOn("compileDebugKotlin")
    }
    tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach { dependsOn(packWords) }
}

/** Compiles the word tables with the engine's own PackTool. */
abstract class PackWordsTask : DefaultTask() {
    @get:InputFiles
    abstract val tables: ConfigurableFileCollection

    @get:Internal
    abstract val folder: DirectoryProperty

    @get:OutputFile
    abstract val pack: RegularFileProperty

    /** The sources that decide what the pack looks like. */
    @get:InputFiles
    abstract val writer: ConfigurableFileCollection

    @get:Internal
    abstract val classpath: ConfigurableFileCollection

    @get:Inject
    abstract val execOperations: ExecOperations

    @TaskAction
    fun write() {
        execOperations.javaexec {
            classpath = this@PackWordsTask.classpath
            mainClass.set("com.fskeyboard.ime.decoder.tool.PackToolKt")
            args(folder.get().asFile.absolutePath, pack.get().asFile.absolutePath)
            jvmArgs("-Xmx3g")
        }
    }
}

/** Copies the local 靈犀 dictionary and select weights into build/generated assets. */
abstract class CopyLingxiPackTask : DefaultTask() {
    @get:Internal
    abstract val sourceDirectory: DirectoryProperty

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @get:Input
    abstract val sourcePresent: Property<Boolean>

    @get:Optional
    @get:Input
    abstract val sourceStamp: Property<String>

    @get:Optional
    @get:InputFile
    abstract val mergedLexicon: RegularFileProperty

    @get:Optional
    @get:InputFile
    abstract val mergedMarker: RegularFileProperty

    /** The personal build's mixed language model, in place of data/lm.bin. */
    @get:Optional
    @get:InputFile
    abstract val mixedLm: RegularFileProperty

    @TaskAction
    fun copyPack() {
        val root = sourceDirectory.get().asFile
        val merged = mergedLexicon.orNull?.asFile?.takeIf { it.isFile }
        val mixed = mixedLm.orNull?.asFile?.takeIf { it.isFile }
        val files = listOf(
            "data/lexicon.bin" to "lingxi/lexicon.bin",
            "data/lm.bin" to "lingxi/lm.bin",
            "data/english/words.bin" to "lingxi/english/words.bin",
            "select/model.onnx" to "lingxi/select/model.onnx",
            "select/vocab.json" to "lingxi/select/vocab.json",
            "select/manifest.json" to "lingxi/select/manifest.json",
        )
        for ((relative, destRelative) in files) {
            val source = when {
                relative == "data/lexicon.bin" && merged != null -> merged
                relative == "data/lm.bin" && mixed != null -> mixed
                else -> File(root, relative)
            }
            if (!source.isFile) error("Missing data/lingxi/$relative")
            val dest = outputDirectory.get().asFile.resolve(destRelative)
            copyAtomically(source, dest)
        }
        val markerDest = outputDirectory.get().asFile.resolve("lingxi/lexicon.merged")
        val marker = mergedMarker.orNull?.asFile?.takeIf { it.isFile }
        if (merged != null && marker != null) {
            copyAtomically(marker, markerDest)
        } else {
            markerDest.delete()
        }
    }

    private fun copyAtomically(source: File, dest: File) {
        dest.parentFile?.mkdirs()
        val partial = File(dest.parentFile, "${dest.name}.partial")
        source.copyTo(partial, overwrite = true)
        if (!partial.renameTo(dest)) {
            partial.copyTo(dest, overwrite = true)
            partial.delete()
        }
    }
}

/**
 * Writes 飛雪 (fs_model) to build/generated/fs_model: lexicon.bin, lm.bin and lexicon.merged,
 * from the 靈犀 pack and the BopoMola files in data/bopomola. Personal builds only; the inputs
 * stay where they are.
 */
abstract class BuildFsModelTask : DefaultTask() {
    @get:InputFile
    abstract val lexicon: RegularFileProperty

    @get:InputFile
    abstract val lm: RegularFileProperty

    @get:InputFiles
    abstract val bopomolaFiles: ConfigurableFileCollection

    @get:Internal
    abstract val bopomolaDirectory: DirectoryProperty

    @get:OutputFile
    abstract val mergedLexicon: RegularFileProperty

    @get:OutputFile
    abstract val mixedLm: RegularFileProperty

    @get:OutputFile
    abstract val marker: RegularFileProperty

    @get:Internal
    abstract val classpath: ConfigurableFileCollection

    @get:InputFiles
    abstract val algorithmFiles: ConfigurableFileCollection

    @get:Inject
    abstract val execOperations: ExecOperations

    @TaskAction
    fun merge() {
        val missing = bopomolaFiles.files.filterNot { it.isFile }
        if (missing.isNotEmpty()) {
            error("Missing ${missing.joinToString { it.name }} in data/bopomola. Run tools/fetch-bopomola.sh first.")
        }
        execOperations.javaexec {
            classpath = this@BuildFsModelTask.classpath
            mainClass.set("com.fskeyboard.ime.lingxi.FsModelKt")
            args(
                lexicon.get().asFile.absolutePath,
                lm.get().asFile.absolutePath,
                bopomolaDirectory.get().file("bigram.sjlm").asFile.absolutePath,
                bopomolaDirectory.get().asFile.absolutePath,
                mergedLexicon.get().asFile.absolutePath,
                mixedLm.get().asFile.absolutePath,
                marker.get().asFile.absolutePath,
            )
            jvmArgs("-Xmx4g")
        }
    }
}

/** Release key material from the environment or keystore.properties. Absent means the release APK stays unsigned. */
private fun loadReleaseKeystore(): ReleaseKeystore? {
    val properties = Properties()
    val propFile = rootProject.file("keystore.properties")
    if (propFile.isFile) {
        propFile.inputStream().use { properties.load(it) }
    }
    fun setting(env: String, property: String): String? {
        return System.getenv(env)?.takeIf { it.isNotEmpty() } ?: properties.getProperty(property)?.takeIf { it.isNotEmpty() }
    }
    val storePath = setting("KEYSTORE_FILE", "storeFile") ?: return null
    val store = rootProject.file(storePath)
    if (!store.isFile) return null
    return ReleaseKeystore(
        store = store,
        storePassword = setting("KEYSTORE_PASSWORD", "storePassword"),
        alias = setting("KEY_ALIAS", "keyAlias"),
        keyPassword = setting("KEY_PASSWORD", "keyPassword"),
    )
}

private data class ReleaseKeystore(
    val store: File,
    val storePassword: String?,
    val alias: String?,
    val keyPassword: String?,
)
