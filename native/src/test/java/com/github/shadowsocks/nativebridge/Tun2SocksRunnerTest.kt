package com.github.shadowsocks.nativebridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Tun2SocksRunnerTest {
    @Test
    fun gvisorCommandUsesSocketFdDeviceAndAutoTuning() {
        val executable = File("/data/app/libtun2socks-gvisor.so")
        val command = buildGvisorTun2SocksCommand(
            executable = executable,
            config = Tun2SocksConfig(
                socksServerAddress = "127.0.0.1:1080",
                mtu = 1500,
                enableUdpRelay = true,
                socketPath = "/data/user/0/app/no_backup/sock_path",
            ),
        )

        assertEquals(executable.absolutePath, command.first())
        assertArgumentValue(command, "--device", "socketfd:///data/user/0/app/no_backup/sock_path")
        assertArgumentValue(command, "--proxy", "socks5://127.0.0.1:1080")
        assertArgumentValue(command, "--mtu", "1500")
        assertArgumentValue(command, "--tcp-sndbuf", GVISOR_TCP_BUFFER_SIZE_BYTES.toString())
        assertArgumentValue(command, "--tcp-rcvbuf", GVISOR_TCP_BUFFER_SIZE_BYTES.toString())
        assertArgumentValue(command, "--udp-timeout", "30s")
        assertTrue(command.contains("--tcp-auto-tuning"))
        assertFalse(command.contains("--sock-path"))
        assertFalse(command.contains("--dnsgw"))
        assertFalse(command.contains("--netif-ipaddr"))
        assertFalse(command.contains("--socks5-udp"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun gvisorCommandRejectsDisabledUdpRelay() {
        buildGvisorTun2SocksCommand(
            executable = File("/data/app/libtun2socks-gvisor.so"),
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
