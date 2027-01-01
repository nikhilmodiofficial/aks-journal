import groovy.json.JsonSlurper
import java.io.ByteArrayInputStream
import java.io.DataOutputStream
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

buildscript {
    repositories { mavenCentral() }
    dependencies { classpath("org.tukaani:xz:1.10") }
}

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
        versionCode = 4
        versionName = "1.2.0"
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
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
        debug {
            ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
        }
        release {
            ndk { abiFilters += listOf("arm64-v8a") }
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
    androidResources { noCompress += listOf("tpack", "aksv") }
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
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.biometric:biometric:1.1.0")
    implementation("net.zetetic:sqlcipher-android:4.19.1@aar")
    implementation("androidx.sqlite:sqlite:2.4.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("org.tukaani:xz:1.10")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}

// Everything AKS needs to understand speech and meaning ships inside the APK, pinned to exact
// commits and verified by checksum here, at build time. The app itself has no internet permission.
val modelsDir = layout.buildDirectory.dir("generated/aksModels")
// Hugging Face base URL; overridable only so the conversion can be tested against local files.
val hfBase = (findProperty("aks.hfBase") as String?) ?: "https://huggingface.co"

val tinyAsrCommit = "c2e03f26442ab2e4b9e14c3919a85eede2f86d84"
val tinyAsrFiles = mapOf(
    "en-ru-uk.tzf.gz" to ("b3c9fc7d8f0270eaeae847dfb85d43e81450308f" to 33_400_935),
    "hi-mr-ur.tzf.gz" to ("27176a4e7ca0cb5f1b4fe709a5c60c257c372aeb" to 31_845_599),
    "silero_vad.onnx.gz" to ("a7c248644718ed29544de783889463a292995045" to 1_936_861),
    "tinypar.tpar.gz" to ("32979b5bb15f2d83da7d5de3a78cd2c402d41011" to 714_848),
    "tinylid.bin.gz" to ("80dfd7679551ab9c2e8e4319e77810aeadea3dd8" to 3_878_012),
)

/** TinyASR speech models (Apache-2.0, Telegram / dkaraush) + Silero VAD (MIT), bundled at build time.
 * Re-compressed with LZMA2 (XZ preset 6) and stored with a .tpack suffix (aapt2 strips/ignores .gz). */
val bundleTinyAsrModels by tasks.registering {
    outputs.files(tinyAsrFiles.keys.map { modelsDir.map { d -> d.file("tinyasr/${it.removeSuffix(".gz")}.tpack") } })
    doLast {
        val dir = modelsDir.get().dir("tinyasr").asFile.apply { mkdirs() }
        tinyAsrFiles.forEach { (name, expected) ->
            val (blobSha, size) = expected
            val baseName = name.removeSuffix(".gz")
            val target = dir.resolve("$baseName.tpack")
            val stamp = layout.buildDirectory.file("generated/aksModels-stamps/$baseName.stamp").get().asFile
            if (target.isFile && stamp.isFile && stamp.readText() == "$blobSha:xz6") return@forEach
            val gzBytes = fetch("https://raw.githubusercontent.com/dkaraush/tinyasr/$tinyAsrCommit/models/$name")
            check(gzBytes.size == size && gitBlobSha(gzBytes) == blobSha) { "TinyASR $name checksum mismatch" }
            val opts = org.tukaani.xz.LZMA2Options(6)
            org.tukaani.xz.XZOutputStream(target.outputStream().buffered(), opts).use { xz ->
                GZIPInputStream(ByteArrayInputStream(gzBytes)).use { gz -> gz.copyTo(xz) }
            }
            stamp.parentFile.mkdirs()
            stamp.writeText("$blobSha:xz6")
        }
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
        val binFile = bin.get().asFile
        val isXz = binFile.isFile && binFile.length() > 6 && binFile.inputStream().use { it.read() == 0xFD && it.read() == 0x37 }
        if (isXz && vocab.get().asFile.isFile) return@doLast
        val base = "$hfBase/minishlab/potion-base-8M/resolve/bf8b056651a2c21b8d2565580b8569da283cab23"
        val weights = fetch("$base/model.safetensors")
        check(weights.size == 30_236_760 && sha256Hex(weights) == POTION_SHA256) { "potion-base-8M weights checksum mismatch" }
        val tokenizerBytes = fetch("$base/tokenizer.json")
        check(gitBlobSha(tokenizerBytes) == "3e511f68ccf95c33b9ffd214a94c6d25bdb3034f") { "potion-base-8M tokenizer checksum mismatch" }
        convertEmbeddings(weights, tokenizerBytes, bin.get().asFile, vocab.get().asFile)
    }
}

tasks.named("preBuild").configure { dependsOn(bundleTinyAsrModels, bundleEmbeddingModel) }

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
    val opts = org.tukaani.xz.LZMA2Options(6)
    DataOutputStream(org.tukaani.xz.XZOutputStream(binOut.outputStream().buffered(), opts)).use { out ->
        val head = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN)
        head.put("AKSV".toByteArray(Charsets.US_ASCII)).putInt(1).putInt(rows).putInt(dims)
        out.write(head.array())
        val scales = ByteBuffer.allocate(rows * 4).order(ByteOrder.LITTLE_ENDIAN)
        val q = ByteArray(rows * dims)
        for (r in 0 until rows) {
            var max = 0f
            for (d in 0 until dims) max = maxOf(max, Math.abs(buf.getFloat(start + (r * dims + d) * 4)))
            val scale = if (max == 0f) 1f else max / 127f
            scales.putFloat(scale)
            for (d in 0 until dims) q[r * dims + d] = Math.round(buf.getFloat(start + (r * dims + d) * 4) / scale).coerceIn(-127, 127).toByte()
        }
        out.write(scales.array()); out.write(q)
    }
    vocabOut.writeText(byId.joinToString("\n"), Charsets.UTF_8)
}
