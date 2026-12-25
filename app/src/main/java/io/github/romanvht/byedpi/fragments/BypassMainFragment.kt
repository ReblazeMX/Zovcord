package io.github.romanvht.byedpi.fragments

import android.app.Activity
import android.content.Intent
import android.content.SharedPreferences
import android.net.VpnService
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.preference.EditTextPreference
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.SwitchPreference
import dev.vendicated.vencord.R
import io.github.romanvht.byedpi.activities.TestActivity
import io.github.romanvht.byedpi.data.AppStatus
import io.github.romanvht.byedpi.data.Mode
import io.github.romanvht.byedpi.services.ServiceManager
import io.github.romanvht.byedpi.services.appStatus
import io.github.romanvht.byedpi.utility.checkIp
import io.github.romanvht.byedpi.utility.findPreferenceNotNull
import io.github.romanvht.byedpi.utility.setEditTestPreferenceListenerInt
import io.github.romanvht.byedpi.utility.setEditTextPreferenceListener
import io.github.romanvht.byedpi.utility.sharedPreferences

class BypassMainFragment : PreferenceFragmentCompat() {

    private val vpnRegister =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            if (it.resultCode == Activity.RESULT_OK) {
                ServiceManager.start(requireContext(), Mode.VPN)
            } else {
                Toast.makeText(requireContext(), R.string.vpn_permission_denied, Toast.LENGTH_SHORT).show()
                findPreferenceNotNull<SwitchPreference>("bypass_enabled").isChecked = false
            }
        }

    private val restartKeys = setOf(
        "dns_ip", "ipv6_enable", "byedpi_enable_cmd_settings", "byedpi_proxy_ip", "byedpi_proxy_port",
    )

    private val preferenceListener =
        SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key in restartKeys && appStatus.first == AppStatus.Running) {
                val ctx = context ?: return@OnSharedPreferenceChangeListener
                if (VpnService.prepare(ctx) == null) {
                    ServiceManager.restart(ctx, Mode.VPN)
                }
            }
        }

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.bypass_main_settings, rootKey)

        findPreferenceNotNull<SwitchPreference>("bypass_enabled").setOnPreferenceChangeListener { _, newValue ->
            if (newValue as Boolean) {
                val prepare = VpnService.prepare(requireContext())
                if (prepare != null) {
                    vpnRegister.launch(prepare)
                } else {
                    ServiceManager.start(requireContext(), Mode.VPN)
                }
            } else {
                ServiceManager.stop()
            }
            true
        }

        findPreferenceNotNull<Preference>("proxy_test").setOnPreferenceClickListener {
            startActivity(Intent(requireContext(), TestActivity::class.java))
            true
        }

        setEditTextPreferenceListener("dns_ip") { it.isEmpty() || checkIp(it) }
        setEditTextPreferenceListener("byedpi_proxy_ip") { checkIp(it) }
        setEditTestPreferenceListenerInt("byedpi_proxy_port", 1, 65535)
    }

    override fun onResume() {
        super.onResume()
        sharedPreferences?.registerOnSharedPreferenceChangeListener(preferenceListener)
    }

    override fun onPause() {
        super.onPause()
        sharedPreferences?.unregisterOnSharedPreferenceChangeListener(preferenceListener)
    }
}
