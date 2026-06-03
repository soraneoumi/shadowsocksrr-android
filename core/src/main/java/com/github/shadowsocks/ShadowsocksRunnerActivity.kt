package com.github.shadowsocks

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.Bundle

class ShadowsocksRunnerActivity : Activity() {
    companion object {
        private const val REQUEST_PREPARE_VPN = 1

        fun intent(context: Context): Intent = Intent(context, ShadowsocksRunnerActivity::class.java)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestVpnPermissionOrStart()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_PREPARE_VPN && resultCode == RESULT_OK) {
            AppServices.tunnelController.startPreparedTunnel(this)
        }
        finish()
    }

    private fun requestVpnPermissionOrStart() {
        val prepareIntent = VpnService.prepare(this)
        if (prepareIntent == null) {
            AppServices.tunnelController.startPreparedTunnel(this)
            finish()
            return
        }
        startActivityForResult(prepareIntent, REQUEST_PREPARE_VPN)
    }
}
