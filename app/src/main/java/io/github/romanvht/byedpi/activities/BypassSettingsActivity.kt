package io.github.romanvht.byedpi.activities

import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import dev.vendicated.vencord.R
import io.github.romanvht.byedpi.fragments.BypassMainFragment
import io.github.romanvht.byedpi.fragments.ByeDpiCMDSettingsFragment
import io.github.romanvht.byedpi.fragments.ByeDpiUISettingsFragment
import io.github.romanvht.byedpi.services.ServiceManager
import io.github.romanvht.byedpi.utility.SettingsUtils

class BypassSettingsActivity : BaseActivity(), PreferenceFragmentCompat.OnPreferenceStartFragmentCallback {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        setupToolbar()

        if (savedInstanceState == null) {
            val fragment = when (intent.getStringExtra("open_fragment")) {
                "cmd" -> ByeDpiCMDSettingsFragment()
                "ui" -> ByeDpiUISettingsFragment()
                else -> BypassMainFragment()
            }
            supportFragmentManager
                .beginTransaction()
                .replace(R.id.settings, fragment)
                .commit()
        }

        supportActionBar?.setDisplayHomeAsUpEnabled(true)
    }

    override fun onCreateOptionsMenu(menu: Menu?): Boolean {
        menuInflater.inflate(R.menu.menu_bypass_settings, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean = when (item.itemId) {
        android.R.id.home -> {
            onBackPressedDispatcher.onBackPressed()
            true
        }
        R.id.action_reset_settings -> {
            ServiceManager.stop()
            SettingsUtils.resetSettings(this) {
                recreate()
            }
            true
        }
        else -> super.onOptionsItemSelected(item)
    }

    override fun onPreferenceStartFragment(caller: PreferenceFragmentCompat, pref: Preference): Boolean {
        val fragment = when (pref.key) {
            "byedpi_cmd_settings" -> ByeDpiCMDSettingsFragment()
            "byedpi_ui_settings" -> ByeDpiUISettingsFragment()
            else -> return false
        }
        supportFragmentManager
            .beginTransaction()
            .replace(R.id.settings, fragment)
            .addToBackStack(null)
            .commit()
        return true
    }
}
