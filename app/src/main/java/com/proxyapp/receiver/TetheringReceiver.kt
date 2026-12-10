package com.proxyapp.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.wifi.WifiManager
import com.proxyapp.data.ProxyConfig
import com.proxyapp.service.ProxyService
import com.proxyapp.util.Logger
import com.proxyapp.util.Prefs

/**
 * Listens for tethering state changes (hotspot enabled, USB tethering plugged
 * in, boot completed) and auto-starts the proxy when [ProxyConfig.autoStartOnTether]
 * is true.
 *
 * Registered in the manifest for:
 *   - android.net.conn.TETHER_STATE_CHANGED
 *   - android.net.wifi.WIFI_AP_STATE_CHANGED
 *   - android.intent.action.BOOT_COMPLETED
 *
 * Note: TETHER_STATE_CHANGED is a protected broadcast but still delivered
 * to apps that register for it (it just won't be sent by 3rd-party apps).
 */
class TetheringReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        Logger.i(TAG, "received: $action")

        val config = Prefs.loadConfig(context.applicationContext)
        if (!config.autoStartOnTether) {
            Logger.d(TAG, "autoStartOnTether is off; ignoring")
            return
        }

        when (action) {
            Intent.ACTION_BOOT_COMPLETED -> {
                // On boot we don't know yet whether tethering is on; just let
                // the user toggle the proxy manually.  Skip auto-start.
                Logger.i(TAG, "boot completed; waiting for user action")
            }
            "android.net.conn.TETHER_STATE_CHANGED" -> {
                val active = intent.getStringArrayListExtra("tetherArray") ?: emptyList()
                val available = intent.getStringArrayListExtra("availableArray") ?: emptyList()
                Logger.d(TAG, "tether active=$active available=$available")
                if (active.isNotEmpty()) {
                    ProxyService.start(context, ProxyService.Action.AUTOSTART)
                }
            }
            "android.net.wifi.WIFI_AP_STATE_CHANGED" -> {
                val state = intent.getIntExtra(WifiManager.EXTRA_WIFI_STATE, -1)
                // 13 = AP_STATE_ENABLED (constants vary, but 10/12/13 are typical)
                Logger.d(TAG, "wifi ap state=$state")
                if (state == 13 || state == 12 || state == 10) {
                    ProxyService.start(context, ProxyService.Action.AUTOSTART)
                }
            }
        }
    }

    companion object {
        private const val TAG = "TetheringReceiver"
    }
}
