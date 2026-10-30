import java.net.URL
import java.security.MessageDigest
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "app.aks.journal"
    compileSdk = 36

    defaultConfig {
        applicationId = "app.aks.journal"
        minSdk = 31
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
    }


    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlin {
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
}

dependencies {
    implementation("androidx.webkit:webkit:1.17.1")
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.biometric:biometric:1.1.0")
}

// The browser speech runtime is Apache-2.0 and pinned to a reviewed Shruti
// commit. Only the small engine JS/WASM is fetched at build time; the 29.5 MB
// Shruti model is downloaded by the user inside the app and cached locally.
val runtimeDir = layout.projectDirectory.dir("src/main/assets/www/needle")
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
        val dir = runtimeDir.asFile
        dir.mkdirs()
        runtimeFiles.forEach { (fileName, expectedGitBlobSha) ->
            val destination = dir.resolve(fileName)
            if (destination.exists() && gitBlobSha(destination.readBytes()) == expectedGitBlobSha) return@forEach
            val url = "https://raw.githubusercontent.com/udgamlabs/shruti/$shrutiCommit/examples/browser/needle/$fileName"
            logger.lifecycle("Fetching pinned local speech runtime asset: $fileName")
            val bytes = URL(url).openStream().use { it.readBytes() }
            val actualSha = gitBlobSha(bytes)
            check(actualSha == expectedGitBlobSha) { "$fileName checksum mismatch: $actualSha" }
            destination.writeBytes(bytes)
        }
    }
}
fun gitBlobSha(bytes: ByteArray): String {
    val prefix = "blob ${bytes.size}\u0000".toByteArray(Charsets.UTF_8)
    val digest = MessageDigest.getInstance("SHA-1")
    digest.update(prefix); digest.update(bytes)
    return digest.digest().joinToString("") { "%02x".format(it) }
}
tasks.named("preBuild").configure { dependsOn(downloadSpeechRuntime) }
