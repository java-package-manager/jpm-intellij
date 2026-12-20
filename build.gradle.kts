import org.jetbrains.intellij.platform.gradle.IntelliJPlatformType
import org.jetbrains.intellij.platform.gradle.TestFrameworkType
import org.jetbrains.intellij.platform.gradle.tasks.VerifyPluginTask

plugins {
    id("java")
    id("org.jetbrains.kotlin.jvm") version "2.4.21"
    id("org.jetbrains.intellij.platform") version "2.20.1"
}

group = "dev.jpm"
// The release tag must match this version (see .github/workflows/ci.yml).
version = providers.gradleProperty("pluginVersion").get()

repositories {
    mavenCentral()
    // dev.jpm:jpm-api, jpm's client
    maven("https://repo.thenextlvl.net/releases")
    // dev.faststats.metrics:core, which sends error reports
    maven("https://repo.faststats.dev/releases")
    intellijPlatform {
        defaultRepositories()
    }
}

dependencies {
    implementation("dev.jpm:jpm-api:0.33.1")
    implementation("dev.faststats.metrics:core:0.33.0") {
        exclude(group = "org.jetbrains", module = "annotations")
    }
    intellijPlatform {
        intellijIdea("2026.1.5.1")
        bundledPlugin("com.intellij.java")
        bundledPlugin("com.intellij.modules.json")
        testFramework(TestFrameworkType.Platform)
        testFramework(TestFrameworkType.Plugin.Java)
    }
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.opentest4j:opentest4j:1.3.0")
}

kotlin {
    jvmToolchain(21)
    compilerOptions {
        // Use the platform's interface default methods instead of copying them into every implementing class,
        // which would look like overriding the platform's internal methods.
        jvmDefault.set(org.jetbrains.kotlin.gradle.dsl.JvmDefaultMode.NO_COMPATIBILITY)
    }
}

intellijPlatform {
    // Instrumentation compiles GUI Designer forms and adds @NotNull checks to Java code; the plugin has neither
    // (Kotlin checks nullability itself), and the task uses Gradle's deprecated Ant builder.
    instrumentCode = false
    pluginVerification {
        // The oldest supported release (2026.1) and the newest one; every IDE in between shares their APIs.
        ides {
            create(IntelliJPlatformType.IntellijIdea, "2026.1.5.1")
            create(IntelliJPlatformType.IntellijIdea, "2026.3")
        }
        // FastStats marks the API its platforms are built with as internal (docs/adr/0004-error-reports.md), and the
        // verifier cannot ignore single internal usages; verifyPlugin checks internal usages itself, after the verifier.
        failureLevel = failureLevel.get() - VerifyPluginTask.FailureLevel.INTERNAL_API_USAGES
    }
    // Marketplace publishing and signing, used by the release job when these secrets are set.
    publishing {
        token = providers.environmentVariable("JETBRAINS_MARKETPLACE_TOKEN")
    }
    signing {
        certificateChain = providers.environmentVariable("PLUGIN_SIGNING_CERTIFICATE_CHAIN")
        privateKey = providers.environmentVariable("PLUGIN_SIGNING_PRIVATE_KEY")
        password = providers.environmentVariable("PLUGIN_SIGNING_PRIVATE_KEY_PASSWORD")
    }
    pluginConfiguration {
        ideaVersion {
            sinceBuild = "261"
            untilBuild = provider { null }
        }
    }
}

tasks.verifyPlugin {
    val reports = layout.buildDirectory.dir("reports/pluginVerifier")
    doLast {
        val allowed = Regex("""^Internal \w+ dev\.faststats\.""")
        val internal = reports.get().asFileTree.matching { include("**/internal-api-usages.txt") }.files
            .flatMap { it.readLines() }.filter { it.isNotBlank() && !allowed.containsMatchIn(it) }.distinct()
        if (internal.isNotEmpty()) throw GradleException("Internal API usages:\n" + internal.joinToString("\n"))
    }
}
