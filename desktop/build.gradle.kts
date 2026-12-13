plugins {
    kotlin("jvm") // The version rides on the classpath :app already puts there (kotlin.compose / AGP's built-in).
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
}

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