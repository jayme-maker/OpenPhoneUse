package com.phoneuse.i18n

import android.os.LocaleList
import java.util.Locale

/** Follows [locales]' first language; called at startup and when the configuration changes. */
fun Lang.update(locales: LocaleList) {
    val locale = locales.takeIf { !it.isEmpty }?.get(0) ?: Locale.getDefault()
    korean = isKorean(locale)
}