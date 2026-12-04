plugins {
    id("common")
    id("com.github.davidmc24.gradle.plugin.avro") version "1.9.1"
}

repositories {
    maven {
        url = uri("https://packages.confluent.io/maven")
    }
}

avro {
    fieldVisibility.set("PRIVATE")
    stringType.set("String")
    outputCharacterEncoding.set("UTF-8")
}

val kafkaVersion = "8.4.1-ce"
val confluentVersion = "8.4.1"

dependencies {
    api("org.apache.kafka:kafka-streams:$kafkaVersion")
    implementation("io.confluent:kafka-streams-avro-serde:$confluentVersion")
    implementation("org.apache.avro:avro:1.12.2")
    implementation(libs.konfig)
    implementation(libs.kotlin.logging)
    implementation(libs.ktor.server.cio)
    implementation("io.prometheus:prometheus-metrics-core:1.10.0")

    testImplementation("org.apache.kafka:kafka-streams-test-utils:$kafkaVersion")
    testImplementation(libs.bundles.kotest.assertions)
}

tasks.named("runKtlintFormatOverTestSourceSet") {
    dependsOn(tasks.named("generateTestAvroJava"))
}

tasks.named("runKtlintCheckOverTestSourceSet") {
    dependsOn(tasks.named("generateTestAvroJava"))
}
