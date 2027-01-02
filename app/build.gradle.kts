import java.io.File
import java.util.Properties
import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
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

/** The part after "values-" of every folder with a translation in it. */
val languageFolders: List<String> = file("src/main/res").listFiles().orEmpty()
    .filter { it.name.startsWith("values-") && File(it, "strings.xml").isFile }
    .map { it.name.removePrefix("values-") }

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
        // Read where they are in the APK, without unpacking.
        noCompress += listOf("pack", "net")
        // Only the languages the app has. The libraries bring dozens more for a few words of their own, and
        // the system would then pick one of those and show the rest in English. "zh" is made further down.
        localeFilters += languageFolders + listOf("en", "zh")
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
    // On-device handwriting. Models download on first use through RemoteModelManager.
    implementation("com.google.mlkit:digital-ink-recognition:18.1.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.16")
    // android.jar has only empty org.json classes outside Robolectric, and the engine reads its models' JSON.
    testImplementation("org.json:json:20250517")
    androidTestImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:core:1.6.1")
}

tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
    maxHeapSize = "3g"
    testLogging {
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        showStandardStreams = true
    }
}

// Phones in Simplified Chinese get the Traditional text, as they always have. Android does not match the two
// scripts by itself, so the same file goes in a second folder. A translation of its own replaces this.
val chineseForAll = tasks.register<ChineseForAllTask>("chineseForAll") {
    text.set(layout.projectDirectory.file("src/main/res/values-zh-rTW/strings.xml"))
    outputDirectory.set(layout.buildDirectory.dir("generated/chineseForAll"))
}
androidComponents.onVariants { variant ->
    variant.sources.res?.addGeneratedSourceDirectory(chineseForAll, ChineseForAllTask::outputDirectory)
}

// 飛雪, the word engine's tables and models. tools/fetch-feixue.sh puts them into data/feixue, and an APK
// with them can turn bopomofo into Hanzi. -PbundleFeixue=false builds one without. See docs/feixue.md.
val bundleFeixue = !(findProperty("bundleFeixue")?.toString()).equals("false", ignoreCase = true)

if (bundleFeixue) {
    val feixue = rootProject.layout.projectDirectory.dir("data/feixue")
    val packWords = tasks.register<PackWordsTask>("packWords") {
        tables.from(listOf("words", "unigrams", "bigrams").map { feixue.file("$it.tsv.gz") })
        folder.set(feixue)
        pack.set(feixue.file("words.pack"))
        writer.from(layout.projectDirectory.dir("src/main/java/com/fskeyboard/ime/decoder"))
        // The debug Kotlin output of this AGP version; an AGP upgrade may move it. The tool uses no Android API.
        classpath.from(layout.buildDirectory.dir("intermediates/built_in_kotlinc/debug/compileDebugKotlin/classes"))
        classpath.from(configurations.named("debugCompileClasspath"))
        dependsOn("compileDebugKotlin")
    }
    // The tests that measure the engine read the same files.
    tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach { dependsOn(packWords) }

    val feixueAssets = tasks.register<FeixueAssetsTask>("feixueAssets") {
        files.from(packWords.flatMap { it.pack })
        files.from(
            listOf("reading.net", "vocab.json", "text.net", "tinylm.json", "tinylm-chars.txt", "NOTICE.txt")
                .map { feixue.file(it) },
        )
        outputDirectory.set(layout.buildDirectory.dir("generated/feixueAssets"))
    }
    androidComponents.onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(feixueAssets, FeixueAssetsTask::outputDirectory)
    }

    // What works the networks out: once for phones, and once for this computer, where the tests run it.
    val netForPhones = tasks.register<NetTask>("feixueNet") {
        source(rootProject.layout.projectDirectory.dir("engine/feixue_net"))
        sdk.set(androidComponents.sdkComponents.sdkDirectory)
        apiLevel.set(android.defaultConfig.minSdk)
        outputDirectory.set(layout.buildDirectory.dir("generated/feixueNet"))
    }
    androidComponents.onVariants { variant ->
        variant.sources.jniLibs?.addGeneratedSourceDirectory(netForPhones, NetTask::outputDirectory)
    }
    val netForTests = tasks.register<NetTask>("feixueNetForTests") {
        source(rootProject.layout.projectDirectory.dir("engine/feixue_net"))
        outputDirectory.set(layout.buildDirectory.dir("generated/feixueNetForTests"))
    }
    // Offline voice typing, in a library of its own. Its model is downloaded on the phone, see docs/voice.md.
    val voiceForPhones = tasks.register<NetTask>("voiceNet") {
        source(rootProject.layout.projectDirectory.dir("engine/voice_net"))
        sdk.set(androidComponents.sdkComponents.sdkDirectory)
        apiLevel.set(android.defaultConfig.minSdk)
        outputDirectory.set(layout.buildDirectory.dir("generated/voiceNet"))
    }
    androidComponents.onVariants { variant ->
        variant.sources.jniLibs?.addGeneratedSourceDirectory(voiceForPhones, NetTask::outputDirectory)
    }
    val voiceForTests = tasks.register<NetTask>("voiceNetForTests") {
        source(rootProject.layout.projectDirectory.dir("engine/voice_net"))
        outputDirectory.set(layout.buildDirectory.dir("generated/voiceNetForTests"))
    }
    tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
        dependsOn(netForTests, voiceForTests)
        systemProperty(
            "java.library.path",
            listOf(netForTests, voiceForTests).joinToString(File.pathSeparator) { it.get().outputDirectory.get().asFile.absolutePath },
        )
    }
}

// Themes that draw the whole keyboard live in a folder outside this project. -PextraScenes=<folder> compiles
// them into the app; without it the app has none. See docs/scenes.md.
(findProperty("extraScenes") as? String)?.takeIf { it.isNotBlank() }?.let { path ->
    val scenes = rootProject.file(path)
    if (!scenes.resolve("kotlin").isDirectory) error("extraScenes: no folder kotlin in $scenes")
    // A folder with things to sell takes their numbers out of its sources first, and locks them. See docs/shop.md.
    val prepares = scenes.resolve("tools/Prepare.java").isFile
    if (prepares) {
        val keys = (findProperty("themeKeys") as? String)?.takeIf { it.isNotBlank() }?.let { rootProject.file(it) }
        androidComponents.onVariants { variant ->
            val prepared = tasks.register<PrepareScenesTask>("prepareScenes${variant.name.replaceFirstChar { it.uppercase() }}") {
                home.set(scenes)
                sources.from(listOf("kotlin", "kotlin-debug", "tools/Prepare.java").map { scenes.resolve(it) })
                buildType.set(variant.buildType)
                keysFile.set(keys?.path.orEmpty())
                if (keys != null) sources.from(keys)
                kotlinDirectory.set(layout.buildDirectory.dir("generated/scenes/${variant.name}/kotlin"))
                assetsDirectory.set(layout.buildDirectory.dir("generated/scenes/${variant.name}/assets"))
            }
            variant.sources.kotlin?.addGeneratedSourceDirectory(prepared, PrepareScenesTask::kotlinDirectory)
            variant.sources.assets?.addGeneratedSourceDirectory(prepared, PrepareScenesTask::assetsDirectory)
        }
    }
    android.sourceSets.named("main") {
        if (!prepares) kotlin.directories.add(scenes.resolve("kotlin").path)
        assets.directories.add(scenes.resolve("assets").path)
        res.directories.add(scenes.resolve("res").path)
    }
    android.sourceSets.named("test") {
        kotlin.directories.add(scenes.resolve("test").path)
    }
}

// The licence page of the settings shows this file, so it goes into the APK as it is here.
val licenceAssets = tasks.register<LicenceAssetsTask>("licenceAssets") {
    notice.set(rootProject.layout.projectDirectory.file("NOTICE.md"))
    outputDirectory.set(layout.buildDirectory.dir("generated/licenceAssets"))
}
androidComponents.onVariants { variant ->
    variant.sources.assets?.addGeneratedSourceDirectory(licenceAssets, LicenceAssetsTask::outputDirectory)
}

/** Runs the folder's own tools/Prepare.java, which writes the sources and assets that are built. */
abstract class PrepareScenesTask : DefaultTask() {
    @get:Internal
    abstract val home: DirectoryProperty

    @get:InputFiles
    abstract val sources: ConfigurableFileCollection

    @get:Input
    abstract val buildType: Property<String>

    /** Outside every repository. Empty for a debug build, which needs none. */
    @get:Input
    abstract val keysFile: Property<String>

    @get:OutputDirectory
    abstract val kotlinDirectory: DirectoryProperty

    @get:OutputDirectory
    abstract val assetsDirectory: DirectoryProperty

    @get:Inject
    abstract val execOperations: ExecOperations

    @TaskAction
    fun prepare() {
        // Nothing of an earlier build may stay, as it could be a theme that is no longer locked.
        for (folder in listOf(kotlinDirectory, assetsDirectory)) folder.get().asFile.let { it.deleteRecursively(); it.mkdirs() }
        execOperations.exec {
            executable = File(System.getProperty("java.home"), "bin/java").path
            args(
                "-Dprepare.home=${home.get().asFile}", home.get().file("tools/Prepare.java").asFile.path,
                buildType.get(), kotlinDirectory.get().asFile.path, assetsDirectory.get().asFile.path, keysFile.get(),
            )
        }
    }
}

/** Puts [notice] into the folder `licences` of the APK's assets. */
abstract class LicenceAssetsTask : DefaultTask() {
    @get:InputFile
    abstract val notice: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun copy() {
        val from = notice.get().asFile
        from.copyTo(outputDirectory.get().asFile.resolve("licences/${from.name}"), overwrite = true)
    }
}

/** Copies the Chinese text into the folder for every other kind of Chinese. */
abstract class ChineseForAllTask : DefaultTask() {
    @get:InputFile
    abstract val text: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun copy() {
        text.get().asFile.copyTo(outputDirectory.get().asFile.resolve("values-zh/strings.xml"), overwrite = true)
    }
}

/** A task on the files that tools/fetch-feixue.sh downloads. */
abstract class FeixueTask : DefaultTask() {
    protected fun requireFetched(files: Iterable<File>) {
        val missing = files.filterNot { it.isFile }
        if (missing.isNotEmpty()) {
            error("Missing ${missing.joinToString { it.name }} in data/feixue. Run tools/fetch-feixue.sh, or build with -PbundleFeixue=false.")
        }
    }
}

/** Compiles the word tables with the engine's own PackTool. */
abstract class PackWordsTask : FeixueTask() {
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
        requireFetched(tables)
        execOperations.javaexec {
            classpath = this@PackWordsTask.classpath
            mainClass.set("com.fskeyboard.ime.decoder.tool.PackToolKt")
            args(folder.get().asFile.absolutePath, pack.get().asFile.absolutePath)
            jvmArgs("-Xmx3g")
        }
    }
}

/** Builds the library of one folder of engine/, named like the folder, with cargo: for 64-bit ARM phones when there is an [sdk], otherwise for this computer. */
abstract class NetTask : DefaultTask() {
    @get:InputFiles
    abstract val sources: ConfigurableFileCollection

    @get:Internal
    abstract val crate: DirectoryProperty

    /** The Android SDK. Its NDK links the library; cargo needs the target aarch64-linux-android as well. */
    @get:Internal
    abstract val sdk: DirectoryProperty

    /** The oldest Android it has to run on. */
    @get:Input
    @get:Optional
    abstract val apiLevel: Property<Int>

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @get:Inject
    abstract val execOperations: ExecOperations

    fun source(folder: org.gradle.api.file.Directory) {
        crate.set(folder)
        sources.from(folder.dir("src"), folder.file("Cargo.toml"), folder.file("Cargo.lock"))
    }

    @TaskAction
    fun build() {
        val target = if (sdk.isPresent) "aarch64-linux-android" else null
        // A folder of its own, so that a build by hand and this one do not wait for each other.
        val built = temporaryDir.resolve("target")
        execOperations.exec {
            workingDir = crate.get().asFile
            commandLine(listOf("cargo", "build", "--release", "--lib", "--locked", "--target-dir", built.path) + listOfNotNull(target).flatMap { listOf("--target", it) })
            if (target != null) {
                environment("CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER", linker().path)
                // Phones with memory pages of 16 KB load only libraries laid out for them.
                environment("CARGO_TARGET_AARCH64_LINUX_ANDROID_RUSTFLAGS", "-Clink-arg=-Wl,-z,max-page-size=16384")
            }
        }
        val folder = outputDirectory.get().asFile
        folder.deleteRecursively()
        val library = crate.get().asFile.name
        val name = if (target != null) "lib$library.so" else System.mapLibraryName(library)
        built.resolve(listOfNotNull(target, "release", name).joinToString("/"))
            .copyTo(if (target != null) folder.resolve("arm64-v8a/$name") else folder.resolve(name))
    }

    /** The C compiler of the newest NDK, for [apiLevel]. */
    private fun linker(): File {
        val ndks = sdk.get().asFile.resolve("ndk").listFiles().orEmpty()
        val ndk = System.getenv("ANDROID_NDK_HOME")?.let(::File)?.takeIf { it.isDirectory }
            ?: ndks.maxByOrNull { folder -> folder.name.substringBefore('.').toIntOrNull() ?: 0 }
            ?: error("No Android NDK. Install one with sdkmanager, or build with -PbundleFeixue=false.")
        val name = "aarch64-linux-android${apiLevel.get()}-clang"
        return ndk.resolve("toolchains/llvm/prebuilt").listFiles().orEmpty()
            .firstNotNullOfOrNull { host -> listOf(name, "$name.cmd").map { host.resolve("bin/$it") }.firstOrNull { it.isFile } }
            ?: error("No $name in $ndk")
    }
}

/** Puts the files of 飛雪 into the folder `feixue` of the APK's assets. */
abstract class FeixueAssetsTask : FeixueTask() {
    @get:InputFiles
    abstract val files: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun copy() {
        requireFetched(files)
        val folder = outputDirectory.get().asFile.resolve("feixue")
        for (file in files) file.copyTo(folder.resolve(file.name), overwrite = true)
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
