
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(ktorLibs.plugins.ktor)
    alias(libs.plugins.kotlin.serialization)
}

group = "com.ecosuma"
version = "1.0.0-SNAPSHOT"

application {
    mainClass = "io.ktor.server.netty.EngineMain"
}

kotlin {
    jvmToolchain(21)
}

dependencies {

    // Dependencias principales de Ktor
    implementation(ktorLibs.serialization.kotlinx.json)
    implementation(ktorLibs.server.callLogging)
    implementation(ktorLibs.server.config.yaml)
    implementation(ktorLibs.server.contentNegotiation)
    implementation(ktorLibs.server.core)
    implementation(ktorLibs.server.cors)
    implementation(ktorLibs.server.netty)
    implementation(ktorLibs.server.statusPages)
    implementation(libs.logback.classic)

    // Base de datos PostgreSQL
    implementation("org.postgresql:postgresql:42.7.8")
    implementation("com.zaxxer:HikariCP:6.3.0")

    // Autenticacion y seguridad JWT
    implementation("io.ktor:ktor-server-auth:3.6.0")
    implementation("io.ktor:ktor-server-auth-jwt:3.6.0")

    // Proteccion contra solicitudes excesivas
    implementation("io.ktor:ktor-server-rate-limit:3.6.0")

    // Notificaciones Push
    implementation("com.google.firebase:firebase-admin:9.4.3")

    // Proteccion y verificacion de contrasenas
    implementation("at.favre.lib:bcrypt:0.10.2")

    // Pruebas del backend
    testImplementation(kotlin("test"))
    testImplementation(ktorLibs.server.testHost)
}

// Configuracion exclusiva para pruebas automatizadas
tasks.withType<Test>().configureEach {

    environment(
        "ECOSUMA_JWT_SECRET",
        "ecosuma-clave-exclusiva-para-pruebas-locales-2026"
    )

    environment("ECOSUMA_RECOVERY_SECRET", "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=")
}
