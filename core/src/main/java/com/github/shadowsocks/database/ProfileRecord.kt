package com.github.shadowsocks.database

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import com.github.shadowsocks.core.data.entity.ProfileEntity

@Entity(tableName = "profiles")
data class ProfileRecord(
    @PrimaryKey
    val id: Int,
    val name: String,
    val host: String,
    val localPort: Int,
    val remotePort: Int,
    val password: String,
    val protocol: String,
    val protocolParam: String,
    val obfs: String,
    val obfsParam: String,
    val method: String,
    val route: String,
    val proxyApps: Boolean,
    val bypass: Boolean,
    val udpdns: Boolean,
    @ColumnInfo(defaultValue = "0")
    val udp0Rtt: Boolean,
    val urlGroup: String,
    val dns: String,
    val chinaDns: String,
    val ipv6: Boolean,
    val individual: String,
    val tx: Long,
    val rx: Long,
    val elapsed: Long,
    val date: String?,
    val userOrder: Long,
    val auth: Boolean,
)

fun ProfileRecord.toEntity(): ProfileEntity {
    return ProfileEntity(
        id = id,
        name = name,
        host = host,
        localPort = localPort,
        remotePort = remotePort,
        password = password,
        protocol = protocol,
        protocolParam = protocolParam,
        obfs = obfs,
        obfsParam = obfsParam,
        method = method,
        route = route,
        proxyApps = proxyApps,
        bypass = bypass,
        udpdns = udpdns,
        udp0Rtt = udp0Rtt,
        urlGroup = urlGroup,
        dns = dns,
        chinaDns = chinaDns,
        ipv6 = ipv6,
        individual = individual,
        tx = tx,
        rx = rx,
        elapsed = elapsed,
        date = date,
        userOrder = userOrder,
        auth = auth,
    )
}
