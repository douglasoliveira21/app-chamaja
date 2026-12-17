import java.util.Properties

plugins {
    alias(libs.plugins.android)
    alias(libs.plugins.kotlin)
    alias(libs.plugins.compose)
    alias(libs.plugins.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

fun props(name: String) = Properties().apply {
    rootProject.file(name).takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
val local = props("local.properties")
val signing = props("keystore.properties")

/** Lê de local.properties ou de variável de ambiente (CI). */
fun setting(key: String, default: String = "") =
    (local.getProperty(key) ?: System.getenv(key) ?: default).trim()

android {
    namespace = "br.com.chamaja.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "br.com.chamaja.app"
        minSdk = 28
        targetSdk = 36
        versionCode = 1
        versionName = "1.0.0"
        manifestPlaceholders["MAPS_API_KEY"] = setting("MAPS_API_KEY")
        buildConfigField("boolean", "HAS_MAPS", setting("MAPS_API_KEY").isNotEmpty().toString())
        for (key in listOf("GOOGLE_WEB_CLIENT_ID", "FIREBASE_PROJECT_ID", "FIREBASE_APP_ID", "FIREBASE_API_KEY", "FIREBASE_SENDER_ID")) {
            buildConfigField("String", key, "\"${setting(key)}\"")
        }
    }

    signingConfigs {
        if (signing.containsKey("storeFile")) create("release") {
            storeFile = rootProject.file(signing.getProperty("storeFile"))
            storePassword = signing.getProperty("storePassword")
            keyAlias = signing.getProperty("keyAlias")
            keyPassword = signing.getProperty("keyPassword")
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            // 10.0.2.2 é o computador visto de dentro do emulador. Pode ser trocado na tela inicial do app.
            buildConfigField("String", "API_URL", "\"${setting("API_URL_DEBUG", "http://10.0.2.2:3000/")}\"")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
            // ".invalid" nunca resolve: sem API_URL o app release não envia dados a ninguém.
            val url = setting("API_URL", "https://api.chamaja.invalid/")
            require(url.startsWith("https://") && url.endsWith("/")) { "API_URL precisa começar com https:// e terminar com /" }
            buildConfigField("String", "API_URL", "\"$url\"")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // O idioma é fixo em português, então o AAB não deve separar os textos por idioma.
    bundle { language { enableSplit = false } }
    buildFeatures { compose = true; buildConfig = true }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    @Suppress("UnstableApiUsage")
    androidResources { localeFilters += "pt-rBR" }
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
ksp { arg("room.schemaLocation", "$projectDir/schemas") }

dependencies {
    implementation(libs.core); implementation(libs.splash); implementation(libs.activity)
    implementation(libs.lifecycle.runtime); implementation(libs.lifecycle.viewmodel); implementation(libs.navigation)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui); implementation(libs.compose.material3); implementation(libs.compose.icons)
    debugImplementation(libs.compose.tooling)
    implementation(libs.hilt); ksp(libs.hilt.compiler); implementation(libs.hilt.navigation)
    implementation(libs.room.runtime); implementation(libs.room.ktx); ksp(libs.room.compiler)
    implementation(libs.datastore)
    implementation(libs.retrofit); implementation(libs.retrofit.serialization); implementation(libs.okhttp)
    implementation(libs.serialization); implementation(libs.coroutines.play)
    implementation(libs.coil); implementation(libs.coil.okhttp)
    implementation(libs.maps.compose); implementation(libs.maps); implementation(libs.location)
    implementation(libs.firebase.messaging)
    implementation(libs.credentials); implementation(libs.credentials.play); implementation(libs.googleid)
    testImplementation(libs.junit)
}
