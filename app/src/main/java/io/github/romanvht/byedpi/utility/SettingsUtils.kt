package io.github.romanvht.byedpi.utility

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import androidx.core.content.edit

object SettingsUtils {
    private const val TAG = "SettingsUtils"

    fun resetSettings(context: Context, onRestart: () -> Unit) {
        try {
            val prefs = context.getPreferences()

            prefs.edit(commit = true) {
                clear()
            }

            HistoryUtils(context).saveHistory(emptyList())
            DomainListUtils.resetLists(context)

            Handler(Looper.getMainLooper()).post {
                onRestart()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to reset settings", e)
            Handler(Looper.getMainLooper()).post {
                Toast.makeText(context, "Failed to reset settings", Toast.LENGTH_SHORT).show()
            }
        }
    }
}
