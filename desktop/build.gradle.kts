plugins {
    kotlin("jvm") // The version rides on the classpath :app already puts there (kotlin.compose / AGP's built-in).
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
}

// The shared sources ride in from :app's directory; packages stay put, so no import changes.
kotlin.sourceSets.configureEach { if (name == "main") kotlin.srcDir("../shared") }

// Skiko's D3D12 adapter fails on this PC; software rendering keeps the window and the shot alive.
tasks.withType<org.gradle.api.tasks.JavaExec>().configureEach { environment("SKIKO_RENDER_API", "SOFTWARE") }

// Desktop: the app's Compose UI in a window on the PC, no phone attached. :app's screens move here later.
val composeVersion = libs.versions.composeMultiplatform.get()

compose.desktop {
    application {
        mainClass = "com.phoneuse.desktop.DesktopAppKt"
    }
}

dependencies {
    implementation("org.jetbrains.compose.desktop:desktop:$composeVersion")
    implementation("org.jetbrains.compose.ui:ui:$composeVersion")
    implementation("org.jetbrains.compose.foundation:foundation:$composeVersion")
    implementation("org.jetbrains.compose.material3:material3:$composeVersion")
}