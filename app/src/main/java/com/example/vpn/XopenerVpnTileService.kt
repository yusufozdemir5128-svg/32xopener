package com.example.vpn

import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.example.MainActivity
import com.example.R

/**
 * Android Quick Settings (Control Center) tile to toggle the last-used WireGuard VPN profile.
 */
class XopenerVpnTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        syncTileVisual()
    }

    override fun onTileAdded() {
        super.onTileAdded()
        syncTileVisual()
    }

    override fun onClick() {
        super.onClick()
        val manager = WireGuardVpnManager.getInstance(applicationContext)
        val state = manager.uiState.value
        val activeProfile = state.activeProfile

        manager.markManualToggle()

        if (state.isActiveOrDesired) {
            manager.disconnect()
            updateTile(
                tileState = Tile.STATE_INACTIVE,
                subtitle = activeProfile?.name ?: getString(R.string.qs_vpn_off)
            )
            return
        }

        if (activeProfile == null) {
            openMainActivity(EXTRA_OPEN_VPN_SHEET)
            return
        }

        if (manager.prepareVpnIntent() != null) {
            openMainActivity(EXTRA_REQUEST_VPN_CONNECT)
            return
        }

        updateTile(
            tileState = Tile.STATE_ACTIVE,
            subtitle = activeProfile.name
        )
        manager.connect {
            updateTile(
                tileState = Tile.STATE_INACTIVE,
                subtitle = getString(R.string.qs_vpn_off)
            )
        }
    }

    private fun openMainActivity(extraKey: String) {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(extraKey, true)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pi = android.app.PendingIntent.getActivity(
                this,
                extraKey.hashCode(),
                intent,
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
            )
            startActivityAndCollapse(pi)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    private fun syncTileVisual() {
        val state = WireGuardVpnManager.getInstance(applicationContext).uiState.value
        val profile = state.activeProfile
        when {
            state.connectionState == VpnConnectionState.CONNECTED -> {
                updateTile(Tile.STATE_ACTIVE, profile?.name ?: getString(R.string.qs_vpn_on))
            }
            state.connectionState == VpnConnectionState.CONNECTING || state.desiredConnected -> {
                updateTile(Tile.STATE_ACTIVE, getString(R.string.qs_vpn_connecting))
            }
            profile == null -> {
                updateTile(Tile.STATE_INACTIVE, getString(R.string.qs_vpn_no_profile))
            }
            else -> {
                updateTile(Tile.STATE_INACTIVE, profile.name)
            }
        }
    }

    private fun updateTile(tileState: Int, subtitle: String) {
        val tile = qsTile ?: return
        tile.label = getString(R.string.qs_vpn_tile_label)
        tile.icon = android.graphics.drawable.Icon.createWithResource(this, R.drawable.ic_qs_smile)
        tile.state = tileState
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = subtitle
        }
        tile.updateTile()
    }

    companion object {
        const val EXTRA_OPEN_VPN_SHEET = "com.example.extra.OPEN_VPN_SHEET"
        const val EXTRA_REQUEST_VPN_CONNECT = "com.example.extra.REQUEST_VPN_CONNECT"
    }
}
