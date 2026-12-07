import org.jetbrains.kotlin.gradle.dsl.JvmTarget

buildscript {
    val config = file("google-services.json")
    val hasFirebaseConfig = config.isFile && runCatching {
        val contents = groovy.json.JsonSlurper().parse(config) as Map<*, *>
        val info = contents["project_info"] as Map<*, *>
        val clients = contents["client"] as List<*>
        val client = clients.filterIsInstance<Map<*, *>>().firstOrNull {
            val clientInfo = it["client_info"] as? Map<*, *>
            val androidInfo = clientInfo?.get("android_client_info") as? Map<*, *>
            androidInfo?.get("package_name") == "com.example.myapplication1"
        } ?: return@runCatching false
        val clientInfo = client["client_info"] as Map<*, *>
        val keys = client["api_key"] as List<*>
        fun Any?.hasValue() = this is String && isNotBlank()
        info["project_id"].hasValue() && info["project_number"].hasValue() &&
            clientInfo["mobilesdk_app_id"].hasValue() &&
            keys.filterIsInstance<Map<*, *>>().any { it["current_key"].hasValue() }
    }.getOrDefault(false)
    project.extensions.extraProperties.set("ecoFirebaseConfig", hasFirebaseConfig)
    if (hasFirebaseConfig) {
        repositories { google(); mavenCentral() }
        dependencies { classpath("com.google.gms:google-services:4.4.4") }
    }
}

plugins {
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.composeCompiler)
}

val firebaseConfig = extra["ecoFirebaseConfig"] as Boolean
val compileFirebaseSdk = firebaseConfig || providers.gradleProperty("ecosuma.firebaseSdk").orNull == "true"

if (firebaseConfig) apply(plugin = "com.google.gms.google-services")

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_11
    }
}

dependencies {
    if (compileFirebaseSdk) {
        implementation(platform("com.google.firebase:firebase-bom:34.16.0"))
        implementation("com.google.firebase:firebase-auth")
        implementation("com.google.firebase:firebase-messaging")
        implementation("androidx.credentials:credentials:1.5.0")
        implementation("androidx.credentials:credentials-play-services-auth:1.5.0")
        implementation("com.google.android.libraries.identity.googleid:googleid:1.1.1")
    }

    // Módulo compartido de EcoSuma
    implementation(project(":shared"))

    // Android y Jetpack Compose
    implementation(libs.androidx.activity.compose)

    // Componentes de interfaz de Compose
    implementation("org.jetbrains.compose.foundation:foundation:1.9.0")

    // Herramientas de Compose
    implementation(libs.compose.uiToolingPreview)
    debugImplementation(libs.compose.uiTooling)

    // OpenStreetMap (dependencia anterior)
    implementation("org.osmdroid:osmdroid-android:6.1.20")
}

android {
    namespace = "com.example.myapplication1"
    sourceSets.getByName("main").kotlin.srcDir(if (compileFirebaseSdk) "src/firebase/kotlin" else "src/noFirebase/kotlin")

    compileSdk = libs.versions.android.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "com.example.myapplication1"
        manifestPlaceholders["ecoFirebaseMessaging"] = firebaseConfig.toString()

        minSdk = libs.versions.android.minSdk.get().toInt()
        targetSdk = libs.versions.android.targetSdk.get().toInt()

        versionCode = 1
        versionName = "1.0"
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false

            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    buildFeatures {
        compose = true
    }
}