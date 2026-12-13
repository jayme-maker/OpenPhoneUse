package com.phoneuse.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application

// Proof, not product: Compose drawing in a window on the PC. The app's real screens move here later.
fun main() = application {
    Window(onCloseRequest = ::exitApplication, title = "PhoneUse desktop") {
        MaterialTheme {
            Surface(Modifier.fillMaxSize()) {
                var taps by remember { mutableStateOf(0) }
                Column(
                    Modifier.fillMaxSize().padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("PhoneUse — desktop", style = MaterialTheme.typography.headlineSmall)
                    Button(onClick = { taps++ }) { Text("tapped $taps times") }
                }
            }
        }
    }
}