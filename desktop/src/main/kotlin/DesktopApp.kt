package com.phoneuse.desktop

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import com.phoneuse.app.ModelSettings
import com.phoneuse.app.ReasoningEffort
import com.phoneuse.ui.chat.ModelChoices
import com.phoneuse.ui.chat.ModelSheet
import com.phoneuse.ui.theme.DarkPu
import com.phoneuse.ui.theme.LightPu
import com.phoneuse.ui.theme.LocalPu
import com.phoneuse.ui.theme.toScheme
import org.jetbrains.skia.EncodedImageFormat
import java.io.File

/** The window's whole screen: the model sheet over the app's own header, the state kept here. */
@Composable
private fun PhoneUseScreen(onDismiss: () -> Unit) {
    val dark = isSystemInDarkTheme()
    val c = if (dark) DarkPu else LightPu
    MaterialTheme(colorScheme = toScheme(dark, c)) {
        CompositionLocalProvider(LocalPu provides c) {
            Surface(Modifier.fillMaxSize(), color = c.bg) {
                var model by remember { mutableStateOf(ModelSettings.DEFAULT_MODEL) }
                var fast by remember { mutableStateOf(true) }
                var effort by remember { mutableStateOf(ReasoningEffort.MEDIUM) }
                Column(
                    Modifier.fillMaxSize().padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("PhoneUse", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = c.text)
                    Text(model, fontSize = 13.sp, color = c.textSub)
                }
                ModelSheet(
                    model = model,
                    fast = fast,
                    effort = effort,
                    onModel = { model = it },
                    onFast = { fast = it },
                    onEffort = { effort = it },
                    onDismiss = onDismiss,
                    choices = ModelChoices(),
                    onManageUsage = {},
                )
            }
        }
    }
}

/** [args] carrying "shot" renders the screen offscreen to a PNG instead of opening the window. */
fun main(args: Array<String>) {
    if (args.contains("shot")) {
        val scene = ImageComposeScene(960, 1800, Density(2f)) { PhoneUseScreen(onDismiss = {}) }
        // Past the sheet's enter animation, so the shot shows it settled.
        val image = scene.render(System.nanoTime() + 10_000_000_000L)
        val file = File("desktop-shot.png")
        file.writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
        println("wrote ${file.absolutePath} (${file.length()} bytes)")
        scene.close()
        return
    }
    println("PhoneUse desktop: opening the window")
    application {
        Window(onCloseRequest = ::exitApplication, title = "PhoneUse") { PhoneUseScreen(onDismiss = { exitApplication() }) }
    }
}