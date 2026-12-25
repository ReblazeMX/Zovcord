package io.github.romanvht.byedpi.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.core.content.edit
import dev.vendicated.vencord.R
import io.github.romanvht.byedpi.data.Mode
import io.github.romanvht.byedpi.services.ServiceManager
import io.github.romanvht.byedpi.services.TestService
import io.github.romanvht.byedpi.utility.getPreferences

class AutoStrategyReceiver : BroadcastReceiver() {

    companion object {
        const val RELOAD_ACTION = "dev.vendicated.vencord.BYPASS_RELOAD"
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != TestService.AUTO_RESULT_ACTION) return
        val command = intent.getStringExtra(TestService.EXTRA_AUTO_COMMAND) ?: return
        val args = if (command.contains("-b ")) command else "$command -b 262144"

        context.getPreferences().edit {
            putBoolean("byedpi_enable_cmd_settings", true)
            putString("byedpi_cmd_args", args)
        }
        ServiceManager.start(context, Mode.VPN)
        Toast.makeText(context, context.getString(R.string.auto_strategy_applied, command), Toast.LENGTH_LONG).show()
        context.sendBroadcast(Intent(RELOAD_ACTION).setPackage(context.packageName))
    }
}
