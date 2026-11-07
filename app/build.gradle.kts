import groovy.json.JsonSlurper
import java.io.DataOutputStream
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Release signing comes from CI secrets. Without them the release build is still
// non-debuggable, but signed with the debug key (fine for a first sideload only).
val releaseKeystore = System.getenv("AKS_KEYSTORE_FILE")?.let(::file)?.takeIf { it.isFile }

android {
    namespace = "app.aks.journal"
    compileSdk = 36

    defaultConfig {
        applicationId = "app.aks.journal"
        minSdk = 31
        targetSdk = 35
        versionCode = 3
        versionName = "1.1.0"
    }

    signingConfigs {
        if (releaseKeystore != null) create("release") {
            storeFile = releaseKeystore
            storePassword = System.getenv("AKS_KEYSTORE_PASSWORD")
            keyAlias = System.getenv("AKS_KEY_ALIAS")?.takeIf { it.isNotBlank() } ?: "aks"
            keyPassword = System.getenv("AKS_KEYSTORE_PASSWORD")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            isDebuggable = false
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    // Models are read straight out of the APK, so they must not be compressed.
    androidResources { noCompress += listOf("cact", "aksv") }
    sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("generated/aksModels").get().asFile)
    testOptions { unitTests.isReturnDefaultValues = true }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.06.00")
    implementation(composeBom)
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.1")
    implementation("androidx.fragment:fragment-ktx:1.8.8")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.biometric:biometric:1.1.0")
    implementation("androidx.webkit:webkit:1.17.1")
    implementation("net.zetetic:sqlcipher-android:4.19.1@aar")
    implementation("androidx.sqlite:sqlite:2.4.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}

// Everything AKS needs to understand speech and meaning ships inside the APK, pinned to exact
// commits and verified by checksum here, at build time. The app itself has no internet permission.
val runtimeDir = layout.projectDirectory.dir("src/main/assets/engine/needle")
val runtimeFiles = mapOf(
    "needle.js" to "12f403cf1f2aff48ad5ba0bda9672dac2303247d",
    "needle.wasm" to "87e72182e9e0573618b872664b6b76640e4494aa",
    "LICENSE.txt" to "d645695673349e3947e8e5ae42332d0ac3164cd7",
    "NOTICE.txt" to "f584b19ed527de081869802276c050238ee53fa0"
)
val shrutiCommit = "1f20074fd30820b13567c1d1e74d6fc62a6448d4"
val downloadSpeechRuntime by tasks.registering {
    outputs.files(runtimeFiles.keys.map { runtimeDir.file(it) })
    doLast {
        val dir = runtimeDir.asFile.apply { mkdirs() }
        runtimeFiles.forEach { (name, expected) ->
            val target = dir.resolve(name)
            if (target.exists() && gitBlobSha(target.readBytes()) == expected) return@forEach
            val url = "https://raw.githubusercontent.com/udgamlabs/shruti/$shrutiCommit/examples/browser/needle/$name"
            val bytes = URL(url).openStream().use { it.readBytes() }
            check(gitBlobSha(bytes) == expected) { "$name checksum mismatch" }
            target.writeBytes(bytes)
        }
    }
}

val modelsDir = layout.buildDirectory.dir("generated/aksModels")
// Hugging Face base URL; overridable only so the conversion can be tested against local files.
val hfBase = (findProperty("aks.hfBase") as String?) ?: "https://huggingface.co"

/** Shruti speech model (Apache-2.0, udgamlabs/Shruti), bundled instead of downloaded in-app. */
val bundleSpeechModel by tasks.registering {
    val out = modelsDir.map { it.file("model/shruti.cact") }
    outputs.file(out)
    doLast {
        val target = out.get().asFile
        if (target.isFile && target.length() == 29_546_527L && sha256Hex(target.readBytes()) == SHRUTI_SHA256) return@doLast
        val bytes = fetch("$hfBase/udgamlabs/Shruti/resolve/ebf52e614065ce20e56affdab641f749a04511a5/shruti.cact")
        check(bytes.size == 29_546_527 && sha256Hex(bytes) == SHRUTI_SHA256) { "Shruti model checksum mismatch" }
        target.parentFile.mkdirs(); target.writeBytes(bytes)
    }
}

/**
 * potion-base-8M (MIT, minishlab), a static embedding model: one 256-number row per word piece.
 * Converted here to int8 rows with a per-row scale (about 7.7 MB), plus its WordPiece vocabulary.
 * Format "aksv" v1, little-endian: magic "AKSV", version, rows, dims, rows x float32 scale, rows x dims int8.
 */
val bundleEmbeddingModel by tasks.registering {
    val bin = modelsDir.map { it.file("embed/potion-base-8m.aksv") }
    val vocab = modelsDir.map { it.file("embed/potion-base-8m.vocab") }
    outputs.files(bin, vocab)
    doLast {
        if (bin.get().asFile.isFile && vocab.get().asFile.isFile) return@doLast
        val base = "$hfBase/minishlab/potion-base-8M/resolve/bf8b056651a2c21b8d2565580b8569da283cab23"
        val weights = fetch("$base/model.safetensors")
        check(weights.size == 30_236_760 && sha256Hex(weights) == POTION_SHA256) { "potion-base-8M weights checksum mismatch" }
        val tokenizerBytes = fetch("$base/tokenizer.json")
        check(gitBlobSha(tokenizerBytes) == "3e511f68ccf95c33b9ffd214a94c6d25bdb3034f") { "potion-base-8M tokenizer checksum mismatch" }
        convertEmbeddings(weights, tokenizerBytes, bin.get().asFile, vocab.get().asFile)
    }
}

tasks.named("preBuild").configure { dependsOn(downloadSpeechRuntime, bundleSpeechModel, bundleEmbeddingModel) }

val SHRUTI_SHA256 = "b189e954aaed4a9fd41acbad3ac05e486381e96325b22a4c695b9ea5153d7065"
val POTION_SHA256 = "f65d0f325faadc1e121c319e2faa41170d3fa07d8c89abd48ca5358d9a223de2"

fun fetch(url: String): ByteArray = URL(url).openStream().use { it.readBytes() }

fun sha256Hex(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

fun gitBlobSha(bytes: ByteArray): String {
    val digest = MessageDigest.getInstance("SHA-1")
    digest.update("blob ${bytes.size}\u0000".toByteArray(Charsets.UTF_8))
    digest.update(bytes)
    return digest.digest().joinToString("") { "%02x".format(it) }
}

fun convertEmbeddings(safetensors: ByteArray, tokenizerJson: ByteArray, binOut: File, vocabOut: File) {
    val buf = ByteBuffer.wrap(safetensors).order(ByteOrder.LITTLE_ENDIAN)
    val headerLen = buf.getLong(0).toInt()
    @Suppress("UNCHECKED_CAST")
    val header = JsonSlurper().parseText(String(safetensors, 8, headerLen, Charsets.UTF_8)) as Map<String, Any>
    @Suppress("UNCHECKED_CAST")
    val tensor = header["embeddings"] as Map<String, Any>
    check(tensor["dtype"] == "F32") { "Unexpected dtype" }
    val shape = (tensor["shape"] as List<*>).map { (it as Number).toInt() }
    val (rows, dims) = shape[0] to shape[1]
    val start = 8 + headerLen + ((tensor["data_offsets"] as List<*>)[0] as Number).toInt()

    @Suppress("UNCHECKED_CAST")
    val tok = JsonSlurper().parseText(String(tokenizerJson, Charsets.UTF_8)) as Map<String, Any>
    @Suppress("UNCHECKED_CAST")
    val model = tok["model"] as Map<String, Any>
    check(model["type"] == "WordPiece" && model["continuing_subword_prefix"] == "##") { "Unexpected tokenizer" }
    @Suppress("UNCHECKED_CAST")
    val ids = (model["vocab"] as Map<String, Number>)
    val byId = arrayOfNulls<String>(rows)
    ids.forEach { (word, id) -> byId[id.toInt()] = word }
    check(ids.size == rows && byId.all { it != null && !it.contains('\n') }) { "Vocabulary does not match the weights" }

    binOut.parentFile.mkdirs()
    DataOutputStream(binOut.outputStream().buffered()).use { out ->
        val head = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN)
        head.put("AKSV".toByteArray(Charsets.US_ASCII)).putInt(1).putInt(rows).putInt(dims)
        out.write(head.array())
        val scales = ByteBuffer.allocate(rows * 4).order(ByteOrder.LITTLE_ENDIAN)
        val q = ByteArray(rows * dims)
        for (r in 0 until rows) {
            var max = 0f
            for (d in 0 until dims) max = maxOf(max, kotlin.math.abs(buf.getFloat(start + (r * dims + d) * 4)))
            val scale = if (max == 0f) 1f else max / 127f
            scales.putFloat(scale)
            for (d in 0 until dims) q[r * dims + d] = Math.round(buf.getFloat(start + (r * dims + d) * 4) / scale).coerceIn(-127, 127).toByte()
        }
        out.write(scales.array()); out.write(q)
    }
    vocabOut.writeText(byId.joinToString("\n"), Charsets.UTF_8)
}
