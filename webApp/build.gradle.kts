import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.gradle.language.jvm.tasks.ProcessResources
import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

val filamentVersion = libs.versions.filament.get()
val filamentArchiveName = "filament-v$filamentVersion-web.tgz"
val filamentArchive = rootProject.file(".gradle/filament/downloads/$filamentArchiveName")
val filamentDownload = "https://github.com/google/filament/releases/download/v$filamentVersion/$filamentArchiveName"
val filamentChecksum = "ae4707bd5f1985097ebad923857b4331daf709d7415361cb154709bdd1767fc1"
val prepareFilamentWeb by tasks.registering {
    inputs.property("version", filamentVersion)
    inputs.property("sha256", filamentChecksum)
    outputs.file(filamentArchive)
    doLast {
        fun checksum(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().buffered().use { input ->
                val buffer = ByteArray(32768)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
        if (filamentArchive.isFile && checksum(filamentArchive) == filamentChecksum) return@doLast
        filamentArchive.parentFile.mkdirs()
        val staging = File.createTempFile(filamentArchive.name, ".part", filamentArchive.parentFile)
        try {
            URI(filamentDownload).toURL().openConnection().apply {
                connectTimeout = 20000
                readTimeout = 120000
            }.getInputStream().use { input -> staging.outputStream().use { input.copyTo(it) } }
            check(checksum(staging) == filamentChecksum) { "Somme de contrôle Filament Web incorrecte." }
            Files.move(staging.toPath(), filamentArchive.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } finally {
            staging.delete()
        }
    }
}

tasks.withType<ProcessResources>().configureEach {
    if (name == "jsProcessResources" || name == "wasmJsProcessResources") {
        dependsOn(prepareFilamentWeb)
        from(tarTree(resources.gzip(filamentArchive))) {
            include("filament.js", "filament.wasm")
            into("filament")
        }
        from(rootProject.file("androidApp/src/main/assets/shadow")) {
            include("characters/**", "tracks/**", "menu/**", "licenses/**", "*-CREDITS.txt", "audio/*.wav")
            into("shadow")
        }
        from(rootProject.file("shared/media/runner-aac")) {
            into("shadow/audio")
        }
        from(rootProject.file("shared/media/Filament-LICENSE.txt")) {
            into("shadow")
        }
    }
}

kotlin {
    js {
        browser()
        binaries.executable()
    }

    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        browser()
        binaries.executable()
    }

    sourceSets {
        commonMain.dependencies {
            implementation(project(":shared"))

            implementation(libs.compose.ui)
        }
    }
}
