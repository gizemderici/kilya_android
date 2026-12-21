import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.room)
}

// --- Geliştirme sunucusu adresi -------------------------------------------
// Öncelik: -Pkilya.devHost=... > local.properties içindeki kilya.devHost > 10.0.2.2
//   10.0.2.2   : emülatörden bilgisayarın localhost'u (varsayılan)
//   localhost  : USB'li telefon + `adb reverse tcp:3000 tcp:3000`
//   192.168.x.y: aynı Wi-Fi'daki telefon (bilgisayarın yerel IP'si)
// local.properties git'e girmediği için yerel IP depoya yazılmaz.
val localProps = Properties().apply {
    providers.fileContents(rootProject.layout.projectDirectory.file("local.properties"))
        .asText.orNull?.let { load(it.reader()) }
}
fun devSetting(key: String, default: String): String =
    providers.gradleProperty(key).orNull?.takeIf { it.isNotBlank() }
        ?: localProps.getProperty(key)?.trim()?.takeIf { it.isNotEmpty() }
        ?: default

// --- Sürüm (İş 15.3) ------------------------------------------------------
val appVersionName = providers.gradleProperty("kilya.versionName").get()
val appVersionCode = appVersionName.split(".").map(String::toInt).let { (major, minor, patch) ->
    require(minor < 100 && patch < 100) { "kilya.versionName küçük ve yama 0-99 olmalı: $appVersionName" }
    major * 10_000 + minor * 100 + patch
}

// --- Yayın imzası (İş 15.3) -------------------------------------------------
// keystore.properties depoya girmez (.gitignore); yoksa release imzasız üretilir.
// İçerik: storeFile=..., storePassword=..., keyAlias=..., keyPassword=...
val keystoreProps = Properties().apply {
    providers.fileContents(rootProject.layout.projectDirectory.file("keystore.properties"))
        .asText.orNull?.let { load(it.reader()) }
}

val devHost = devSetting("kilya.devHost", "10.0.2.2")
val devPort = devSetting("kilya.devPort", "3000")
// İnternetteki sunucu (ör. https://31-57-156-132.sslip.io/): verilirse debug ve
// staging yerel sunucu yerine buna bağlanır; telefonun kabloya ihtiyacı kalmaz.
// -Pkilya.apiUrl=... ya da local.properties içinde kilya.apiUrl=...
val apiUrl = devSetting("kilya.apiUrl", "").let { if (it.isEmpty() || it.endsWith("/")) it else "$it/" }
val devBaseUrl = apiUrl.ifEmpty { "http://$devHost:$devPort/" }

android {
    namespace = "app.kilya"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "app.kilya"
        minSdk = 29
        targetSdk = 37
        versionCode = appVersionCode
        versionName = appVersionName

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    if (!keystoreProps.isEmpty) {
        signingConfigs {
            create("release") {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        // Sunucu kökü: üretilen API yolları zaten /api/v1/ ile başlıyor (:api modülü)
        debug {
            buildConfigField("String", "BASE_URL", "\"$devBaseUrl\"")
        }
        release {
            // Aşama 15.4: üretim sunucusu yayına alınınca gerçek adres yazılacak
            buildConfigField("String", "BASE_URL", "\"https://api.kilya.invalid/\"")
            signingConfig = signingConfigs.findByName("release")
            // R8 tüm uygulamada (küçültme + karartma). Şablondaki `packageScope`
            // (yalnızca bazı paketlerde deneysel kısmi optimizasyon) Room'un açılışında
            // IllegalAccessError'la çöktürüyordu (staging'de bulundu, Ek C #32).
            optimization {
                enable = true
            }
        }
        // Yayınla aynı küçültme (R8) ama yerel sunucuya bağlanır: R8'in
        // serileştirme/Retrofit/Room sınıflarını bozmadığını emülatörde denemek için
        // (İş 15.1). Debug anahtarıyla imzalı; dağıtılmaz.
        create("staging") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            buildConfigField("String", "BASE_URL", "\"$devBaseUrl\"")
            matchingFallbacks += "release"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

/**
 * Debug ağ ayarını üretir: Android 9'dan beri düz HTTP kapalı; geliştirme
 * sunucusuyla konuşabilmek için yalnızca bu adreslere izin verilir. Yayın
 * sürümüne girmez, üretimde yalnızca HTTPS kullanılır. IP aralığı yazılamadığı
 * için dev host'un tam adresi eklenir.
 */
abstract class GenerateDevNetworkConfig : DefaultTask() {
    @get:Input
    abstract val hosts: ListProperty<String>

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun generate() {
        val domains = hosts.get().distinct().joinToString("\n") {
            "        <domain includeSubdomains=\"false\">$it</domain>"
        }
        val file = outputDir.file("xml/network_security_config.xml").get().asFile
        file.parentFile.mkdirs()
        file.writeText(
            """
            |<?xml version="1.0" encoding="utf-8"?>
            |<!-- Üretilmiş dosya (app/build.gradle.kts), elle düzenleme. Yalnızca debug. -->
            |<network-security-config>
            |    <domain-config cleartextTrafficPermitted="true">
            |$domains
            |    </domain-config>
            |</network-security-config>
            |""".trimMargin(),
        )
    }
}

val generateDevNetworkConfig = tasks.register<GenerateDevNetworkConfig>("generateDevNetworkConfig") {
    hosts.set(listOf("10.0.2.2", "localhost", "127.0.0.1", devHost))
}

androidComponents {
    onVariants(selector().all()) { variant ->
        if (variant.buildType !in setOf("debug", "staging")) return@onVariants
        variant.sources.res?.addGeneratedSourceDirectory(generateDevNetworkConfig, GenerateDevNetworkConfig::outputDir)
    }
}

// Room şeması her sürümde depoya yazılır; migration testleri bu dosyalara bakar
room {
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    implementation(libs.retrofit)
    implementation(libs.retrofit.kotlinx.serialization)
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.datastore.preferences)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.androidx.hilt.navigation.compose)
    implementation(libs.androidx.hilt.work)
    ksp(libs.androidx.hilt.compiler)

    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play.services)
    implementation(libs.googleid)

    implementation(libs.timber)
    implementation(libs.tink.android)
    implementation(project(":api"))

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.mockk)
    testImplementation(libs.turbine)
    testImplementation(libs.okhttp.mockwebserver)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.work.testing)
    androidTestImplementation(libs.kotlinx.coroutines.test)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}