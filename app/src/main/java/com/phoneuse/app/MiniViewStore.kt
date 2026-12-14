package com.phoneuse.app

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The work view's remembered spot: where it was dragged to and how wide it last was (display pixels). */
data class MiniPlacement(val x: Int, val y: Int, val width: Int)

/**
 * Settings "작동 중 작업 뷰 보여주기" and the mini view's remembered placement, in their own store
 * (the app's settings store belongs to the permission work). Both read as state right away: the view
 * needs them before its first frame, and the writes come from a drag ending or a switch flipping.
 */
class MiniViewStore internal constructor(private val store: DataStore<Preferences>) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** On by default: the work view shows itself at every run until it is turned off. */
    val autoShow: StateFlow<Boolean> = store.data
        .map { it[AUTO_SHOW] ?: true }
        .stateIn(scope, SharingStarted.Eagerly, true)

    /** Where and how wide the view was last left; null until a drag has saved one. */
    val placement: StateFlow<MiniPlacement?> = store.data
        .map { prefs ->
            val x = prefs[MINI_X]
            val width = prefs[MINI_W] ?: 0
            if (x == null || width <= 0) null else MiniPlacement(x, prefs[MINI_Y] ?: 0, width)
        }
        .stateIn(scope, SharingStarted.Eagerly, null)

    fun setAutoShow(value: Boolean) {
        scope.launch { store.edit { it[AUTO_SHOW] = value } }
    }

    fun savePlacement(x: Int, y: Int, width: Int) {
        scope.launch {
            store.edit { prefs ->
                prefs[MINI_X] = x
                prefs[MINI_Y] = y
                prefs[MINI_W] = width
            }
        }
    }

    companion object {
        private val Context.miniDataStore by preferencesDataStore(name = "miniview")

        @Volatile
        private var instance: MiniViewStore? = null

        /** The process-wide store, built on first use from any context. */
        fun get(context: Context): MiniViewStore =
            instance ?: synchronized(this) {
                instance ?: MiniViewStore(context.applicationContext.miniDataStore).also { instance = it }
            }

        val AUTO_SHOW = booleanPreferencesKey("workview_auto_show")
        val MINI_X = intPreferencesKey("workview_x")
        val MINI_Y = intPreferencesKey("workview_y")
        val MINI_W = intPreferencesKey("workview_width")
    }
}