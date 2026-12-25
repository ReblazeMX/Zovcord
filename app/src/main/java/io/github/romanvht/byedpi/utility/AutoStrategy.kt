package io.github.romanvht.byedpi.utility

import android.content.Context
import android.widget.Toast
import androidx.core.content.edit
import dev.vendicated.vencord.R
import io.github.romanvht.byedpi.services.TestService

object AutoStrategy {
    private const val COOLDOWN_MS = 5 * 60 * 1000L
    private const val SLOW_FETCH_MS = 10_000L

    fun onFetchFinished(context: Context, elapsedMs: Long, failed: Boolean) {
        val prefs = context.getPreferences()
        if (!prefs.getBoolean("bypass_enabled", false)) return
        if (!prefs.getBoolean("bypass_auto_strategy", true)) return
        if (!failed && elapsedMs < SLOW_FETCH_MS) return
        if (TestService.isRunning) return
        val now = System.currentTimeMillis()
        if (now - prefs.getLong("bypass_auto_last_run", 0L) < COOLDOWN_MS) return
        prefs.edit { putLong("bypass_auto_last_run", now) }
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            Toast.makeText(context, R.string.auto_strategy_started, Toast.LENGTH_SHORT).show()
        }
        TestService.startAuto(context)
    }
}
