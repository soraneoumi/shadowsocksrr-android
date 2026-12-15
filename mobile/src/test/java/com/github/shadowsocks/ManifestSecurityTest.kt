package com.github.shadowsocks

import android.Manifest
import android.content.ComponentName
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ManifestSecurityTest {
    @Test
    fun taskerReceiverIsNotExported() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val info = context.packageManager.getReceiverInfo(
            ComponentName(context, TaskerReceiver::class.java),
            0,
        )

        assertFalse(info.exported)
    }

    @Test
    fun vpnServiceDeclaresForegroundServiceRequirements() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val serviceInfo = context.packageManager.getServiceInfo(
            ComponentName(context, ShadowsocksVpnService::class.java),
            0,
        )
        val packageInfo = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_PERMISSIONS,
        )

        assertEquals(
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED,
            serviceInfo.foregroundServiceType and ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED,
        )
        assertTrue(packageInfo.requestedPermissions.orEmpty().contains(Manifest.permission.FOREGROUND_SERVICE))
        assertTrue(packageInfo.requestedPermissions.orEmpty().contains(Manifest.permission.FOREGROUND_SERVICE_SYSTEM_EXEMPTED))
    }

    @Test
    fun bootCompletedPermissionIsRequestedForAutoConnect() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val packageInfo = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_PERMISSIONS,
        )

        assertTrue(packageInfo.requestedPermissions.orEmpty().contains(Manifest.permission.RECEIVE_BOOT_COMPLETED))
    }

    @Test
    fun bootReceiverIsDeclaredButNotExported() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val info = context.packageManager.getReceiverInfo(
            ComponentName(context, BootReceiver::class.java),
            0,
        )

        assertFalse(info.exported)
    }

    @Test
    fun networkAutoSwitchReceiverIsDeclaredButNotExported() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val info = context.packageManager.getReceiverInfo(
            ComponentName(context, NetworkAutoSwitchReceiver::class.java),
            0,
        )

        assertFalse(info.exported)
    }

    @Test
    fun changeNetworkStatePermissionIsRequestedForUnderlyingNetworkRequest() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val packageInfo = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_PERMISSIONS,
        )

        assertTrue(packageInfo.requestedPermissions.orEmpty().contains(Manifest.permission.CHANGE_NETWORK_STATE))
    }

    @Test
    fun packageVisibilityAndBackupPolicyAreExplicit() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val packageInfo = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_PERMISSIONS,
        )
        val applicationInfo = context.packageManager.getApplicationInfo(context.packageName, 0)

        assertTrue(packageInfo.requestedPermissions.orEmpty().contains(Manifest.permission.QUERY_ALL_PACKAGES))
        assertEquals(0, applicationInfo.flags and ApplicationInfo.FLAG_ALLOW_BACKUP)
    }
}
