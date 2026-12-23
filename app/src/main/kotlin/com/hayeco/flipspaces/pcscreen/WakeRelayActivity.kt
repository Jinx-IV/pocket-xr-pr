package com.hayeco.flipspaces.pcscreen

import android.content.Intent
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.hayeco.flipspaces.R
import com.hayeco.flipspaces.ui.CardText
import com.hayeco.flipspaces.ui.FlipSpacesTheme
import com.hayeco.flipspaces.ui.GlassButton
import com.hayeco.flipspaces.ui.GlassCard
import com.hayeco.flipspaces.ui.Group
import com.hayeco.flipspaces.ui.LitButton
import com.hayeco.flipspaces.ui.NavRow
import com.hayeco.flipspaces.ui.SettingsPage
import com.hayeco.flipspaces.ui.StatusLine

/**
 * The wake relay's screen ([WakeRelayService]), from the PC screens page and each PC screen's Set up: what it is for, one
 * button that turns it on or off, and the two things a relay phone needs (Tailscale on, and leave to run in the background).
 */
class WakeRelayActivity : ComponentActivity() {
    private data class State(val on: Boolean, val tailscale: String?, val battery: Boolean)

    private var state by mutableStateOf(State(false, null, false))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        refresh()
        setContent {
            FlipSpacesTheme {
                val s = state
                SettingsPage(stringResource(R.string.wake_relay_title)) {
                    item {
                        GlassCard {
                            StatusLine(stringResource(if (s.on) R.string.wake_relay_status_on else R.string.wake_relay_status_off), s.on)
                            CardText(null, stringResource(R.string.wake_relay_explain))
                            if (s.on) GlassButton(stringResource(R.string.wake_relay_turn_off), Modifier.fillMaxWidth(), onClick = ::switch)
                            else LitButton(stringResource(R.string.wake_relay_turn_on), Modifier.fillMaxWidth(), onClick = ::switch)
                        }
                    }
                    item {
                        Group(null) {
                            row {
                                NavRow(
                                    R.drawable.ic_set_monitor,
                                    stringResource(R.string.pc_screen_away_button),
                                    s.tailscale?.let { stringResource(R.string.wake_relay_tailscale_on, it) } ?: stringResource(R.string.wake_relay_tailscale_off),
                                ) { PcScreenRemote.openTailscale(this@WakeRelayActivity) }
                            }
                            row {
                                NavRow(
                                    R.drawable.ic_set_helper,
                                    stringResource(R.string.wake_relay_battery),
                                    stringResource(if (s.battery) R.string.wake_relay_battery_ok else R.string.wake_relay_battery_needed),
                                ) {
                                    // The battery settings list (asking directly needs a permission Google Play restricts).
                                    runCatching { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun switch() {
        WakeRelayService.set(this, !WakeRelayService.isOn(this))
        refresh()
    }

    private fun refresh() {
        state = State(
            on = WakeRelayService.isOn(this),
            tailscale = WakeRelay.ownTailscaleAddress(),
            battery = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName),
        )
    }
}
