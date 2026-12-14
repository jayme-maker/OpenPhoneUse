package com.phoneuse.app

/** Model choices the sheet and the settings share: the presets offered first, the default model and the effort enum. */
val MODEL_PRESETS = listOf("gpt-6.2-sol", "gpt-6.1-terra", "gpt-6.1-sol", "gpt-6-astra", "gpt-6-luna", "gpt-5.6-terra")

enum class ReasoningEffort { LOW, MEDIUM, HIGH }

/** The default model, apart from the store so the shared sheet can name it; [SettingsStore.DEFAULT_MODEL] re-exports it. */
object ModelSettings {
    const val DEFAULT_MODEL = "gpt-6.2-sol"
}