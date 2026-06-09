package com.github.shadowsocks.nativebridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Tun2SocksRunnerTest {
    @Test
    fun singTunCommandUsesSocketFdDeviceAndSystemStack() {
        val executable = File("/data/app/libsing-tun2socks.so")
        val command = buildSingTun2SocksCommand(
            executable = executable,
            config = Tun2SocksConfig(
                socksServerAddress = "127.0.0.1:1080",
                mtu = 1500,
                enableUdpRelay = true,
                socketPath = "/data/user/0/app/no_backup/sock_path",
                inet6Address = "fdfe:dcba:9876::1/126",
            ),
        )

        assertEquals(executable.absolutePath, command.first())
        assertArgumentValue(command, "--device", "socketfd:///data/user/0/app/no_backup/sock_path")
        assertArgumentValue(command, "--proxy", "socks5://127.0.0.1:1080")
        assertArgumentValue(command, "--mtu", "1500")
        assertArgumentValue(command, "--stack", "system")
        assertArgumentValue(command, "--inet4-address", "172.19.0.1/30")
        assertArgumentValue(command, "--inet6-address", "fdfe:dcba:9876::1/126")
        assertArgumentValue(command, "--udp-timeout", "30s")
        assertFalse(command.contains("--sock-path"))
        assertFalse(command.contains("--dnsgw"))
        assertFalse(command.contains("--netif-ipaddr"))
        assertFalse(command.contains("--socks5-udp"))
    }

    @Test
    fun singTunCommandSupportsConfiguredStacks() {
        listOf("system", "gvisor", "mixed").forEach { stack ->
            val command = buildSingTun2SocksCommand(
                executable = File("/data/app/libsing-tun2socks.so"),
                config = Tun2SocksConfig(
                    socksServerAddress = "127.0.0.1:1080",
                    socketPath = "/data/user/0/app/no_backup/sock_path",
                    stack = stack,
                ),
            )

            assertArgumentValue(command, "--stack", stack)
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun singTunCommandRejectsUnsupportedStack() {
        buildSingTun2SocksCommand(
            executable = File("/data/app/libsing-tun2socks.so"),
            config = Tun2SocksConfig(
                socksServerAddress = "127.0.0.1:1080",
                socketPath = "/data/user/0/app/no_backup/sock_path",
                stack = "userspace",
            ),
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun singTunCommandRejectsDisabledUdpRelay() {
        buildSingTun2SocksCommand(
            executable = File("/data/app/libsing-tun2socks.so"),
            config = Tun2SocksConfig(
                socksServerAddress = "127.0.0.1:1080",
                enableUdpRelay = false,
                socketPath = "/data/user/0/app/no_backup/sock_path",
            ),
        )
    }

    private fun assertArgumentValue(command: List<String>, argument: String, expectedValue: String) {
        val index = command.indexOf(argument)
        assertTrue("Missing $argument in ${command.joinToString(" ")}", index >= 0)
        assertTrue("$argument is missing a value", index + 1 < command.size)
        assertEquals(expectedValue, command[index + 1])
    }
}
