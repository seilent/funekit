import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    id("org.jetbrains.kotlin.jvm")
    id("funekit.fence")
    id("funekit.noscrape")
}

group = "net.seilent.funekit"

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions.jvmTarget.set(JvmTarget.JVM_17)
    sourceSets.named("main") { kotlin.srcDir("src/common/kotlin") }
}

tasks.named<KotlinCompile>("compileKotlin") { compilerOptions.moduleName.set("funekit-artist") }

dependencies {
    api("org.jetbrains.kotlinx:atomicfu:0.33.0")
    api(project(":core"))
}
