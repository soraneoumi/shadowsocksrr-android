package com.github.shadowsocks.core.runtime
import com.github.shadowsocks.core.data.entity.ProfileEntity
data class ProxyEngineConfig(
    val profile: ProfileEntity,
)

data class TrafficSnapshot(
    val txTotalBytes: Long = 0L,
    val rxTotalBytes: Long = 0L,
    val txRateBytesPerSecond: Long = 0L,
    val rxRateBytesPerSecond: Long = 0L,
    val directTxTotalBytes: Long = 0L,
    val directRxTotalBytes: Long = 0L,
    val directTxRateBytesPerSecond: Long = 0L,
    val directRxRateBytesPerSecond: Long = 0L,
    val sampledAtMillis: Long = 0L,
) {
    fun withRatesFrom(previous: TrafficSnapshot): TrafficSnapshot {
        val elapsedMillis = sampledAtMillis - previous.sampledAtMillis
        if (elapsedMillis <= 0L) {
            return copy(
                txRateBytesPerSecond = 0L,
                rxRateBytesPerSecond = 0L,
                directTxRateBytesPerSecond = 0L,
                directRxRateBytesPerSecond = 0L,
            )
        }
        val txDelta = (txTotalBytes - previous.txTotalBytes).coerceAtLeast(0L)
        val rxDelta = (rxTotalBytes - previous.rxTotalBytes).coerceAtLeast(0L)
        val directTxDelta = (directTxTotalBytes - previous.directTxTotalBytes).coerceAtLeast(0L)
        val directRxDelta = (directRxTotalBytes - previous.directRxTotalBytes).coerceAtLeast(0L)
        return copy(
            txRateBytesPerSecond = txDelta * 1_000L / elapsedMillis,
            rxRateBytesPerSecond = rxDelta * 1_000L / elapsedMillis,
            directTxRateBytesPerSecond = directTxDelta * 1_000L / elapsedMillis,
            directRxRateBytesPerSecond = directRxDelta * 1_000L / elapsedMillis,
        )
    }
}

interface LocalProxyEngine {
    suspend fun start(config: ProxyEngineConfig): Result<Unit>
    suspend fun notifyNetworkChanged(): Result<Unit> = Result.success(Unit)
    suspend fun stop(): Result<Unit>
    fun isRunning(): Boolean
    fun trafficSnapshot(sampledAtMillis: Long): TrafficSnapshot
}
