import java.net.URL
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
        versionCode = 2
        versionName = "1.0.0"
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

// The Shruti WebAssembly runtime (Apache-2.0) is pinned to a reviewed commit and
// checksum-verified at build time. The 29.5 MB model is downloaded in-app on request.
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
fun gitBlobSha(bytes: ByteArray): String {
    val digest = MessageDigest.getInstance("SHA-1")
    digest.update("blob ${bytes.size}\u0000".toByteArray(Charsets.UTF_8))
    digest.update(bytes)
    return digest.digest().joinToString("") { "%02x".format(it) }
}
tasks.named("preBuild").configure { dependsOn(downloadSpeechRuntime) }
