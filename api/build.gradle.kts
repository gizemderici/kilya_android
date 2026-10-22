import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.openapitools.generator.gradle.plugin.tasks.GenerateTask

/**
 * Backend istemcisi: `openapi.json`'dan üretilir, elle düzenlenmez.
 * Saf Kotlin (JVM) modülü; Android'e bağlı değil, AGP ile karışmaz.
 *
 * Backend API'si değişince: scripts/sync-openapi.ps1 → derle.
 */
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.openapi.generator)
}

java {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_11)
    }
}

/**
 * Üretimden önce spec'in bir kopyasını düzeltir; asıl dosyaya dokunulmaz.
 *
 * 1. NestJS operationId'leri `AuthController_register_v1` biçiminde; olduğu gibi
 *    üretilse metotlar `authControllerRegisterV1()` olurdu → `register`. Aynı ad
 *    birden çok denetleyicide varsa (ör. `getToday`) sonuna denetleyici adı
 *    eklenir: `getTodayStats`, `getTodayRecommendations`.
 * 2. Varsayılanı tam sayı olan `number` sorgu parametreleri (ör. `weeks=8`)
 *    `integer` yapılır; üretici `Double` varsayılanı için derlenmeyen kod yazıyor.
 * 3. İçeriği tanımsız `object` alanlar `Any` olarak üretilir ve kotlinx
 *    bunları çözemez (çalışma anında hata). Bilinenler burada tiplenir
 *    (`regionLoads`: bölge → 0–1 yük, null olabilir); bilinmeyen yeni bir
 *    tanesi gelirse derleme durur, fark edilmeden geçmez.
 */
abstract class PrepareSpec : DefaultTask() {
    @get:InputFile
    abstract val source: RegularFileProperty

    @get:OutputFile
    abstract val target: RegularFileProperty

    @Suppress("UNCHECKED_CAST")
    @TaskAction
    fun prepare() {
        val spec = groovy.json.JsonSlurper().parse(source.get().asFile) as MutableMap<String, Any?>
        val paths = spec["paths"] as Map<String, Map<String, MutableMap<String, Any?>>>
        val operations = paths.values.flatMap { it.values }

        val idPattern = Regex("""([A-Za-z]+)Controller_([A-Za-z0-9]+)_v\d+""")
        val parsed = operations.mapNotNull { op ->
            (op["operationId"] as? String)?.let(idPattern::matchEntire)?.let { op to it.destructured }
        }
        val counts = parsed.groupingBy { (_, parts) -> parts.component2() }.eachCount()
        parsed.forEach { (op, parts) ->
            val (controller, method) = parts
            op["operationId"] = if (counts.getValue(method) > 1) method + controller else method
        }

        operations
            .flatMap { (it["parameters"] as? List<Map<String, Any?>>).orEmpty() }
            .mapNotNull { it["schema"] as? MutableMap<String, Any?> }
            .filter { it["type"] == "number" && (it["default"] as? Number)?.let { d -> d.toDouble() % 1.0 == 0.0 } == true }
            .forEach { it["type"] = "integer" }

        val schemas = (spec["components"] as Map<String, Any?>)["schemas"] as Map<String, Map<String, Any?>>
        val untyped = mutableListOf<String>()
        schemas.forEach { (schemaName, schema) ->
            (schema["properties"] as? Map<String, MutableMap<String, Any?>>)?.forEach { (prop, def) ->
                val typed = listOf("properties", "additionalProperties", "allOf", "oneOf", "anyOf", "\$ref").any { it in def }
                if (def["type"] == "object" && !typed) {
                    when (prop) {
                        "regionLoads" -> {
                            def["additionalProperties"] = mapOf("type" to "number")
                            def["nullable"] = true
                        }
                        else -> untyped += "$schemaName.$prop"
                    }
                }
            }
        }
        check(untyped.isEmpty()) {
            "openapi.json'da içeriği tanımsız object alan(lar): $untyped. Kotlin'de Any olur ve " +
                "çözülemez; backend DTO'suna tip ekle ya da api/build.gradle.kts PrepareSpec'te tiple."
        }

        target.get().asFile.apply {
            parentFile.mkdirs()
            writeText(groovy.json.JsonOutput.prettyPrint(groovy.json.JsonOutput.toJson(spec)))
        }
    }
}

val prepareSpec = tasks.register<PrepareSpec>("prepareOpenApiSpec") {
    source.set(layout.projectDirectory.file("openapi.json"))
    target.set(layout.buildDirectory.file("openapi/openapi.json"))
}

val generatedDir = layout.buildDirectory.dir("generated/openapi")

tasks.named<GenerateTask>("openApiGenerate") {
    dependsOn(prepareSpec)
    generatorName.set("kotlin")
    library.set("jvm-retrofit2")
    inputSpec.set(prepareSpec.flatMap { it.target })
    outputDir.set(generatedDir)
    packageName.set("app.kilya.api")
    apiPackage.set("app.kilya.api.endpoint")
    modelPackage.set("app.kilya.api.model")
    configOptions.set(
        mapOf(
            "serializationLibrary" to "kotlinx_serialization",
            "dateLibrary" to "java8",
            "useCoroutines" to "true",
            "enumPropertyNaming" to "UPPERCASE",
            "omitGradleWrapper" to "true",
            "omitGradlePluginVersions" to "true",
        ),
    )
    // Spec'teki `number` alanları (saniye, skor, açı, yük) BigDecimal yerine Double:
    // BigDecimal haritası (regionLoads) kotlinx-serialization ile derlenmiyor.
    typeMappings.set(mapOf("number" to "kotlin.Double"))
    generateApiTests.set(false)
    generateModelTests.set(false)
    generateApiDocumentation.set(false)
    generateModelDocumentation.set(false)
    // Retrofit/OkHttp kurulumu uygulamada yapılır (İş 2.2); üreticinin hazır
    // ApiClient'ı ve kimlik doğrulama sınıfları kullanılmaz.
    ignoreFileOverride.set(layout.projectDirectory.file(".openapi-generator-ignore"))
}

sourceSets {
    main {
        kotlin.srcDir(generatedDir.map { it.dir("src/main/kotlin") })
    }
}

tasks.named("compileKotlin") {
    dependsOn("openApiGenerate")
}

dependencies {
    api(libs.retrofit)
    api(libs.okhttp)
    api(libs.kotlinx.serialization.json)
    implementation(libs.retrofit.kotlinx.serialization)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
}
