package com.github.shadowsocks.core.runtime

import com.github.shadowsocks.core.compat.ProfileCompatibilityValidator

class NoOpLocalProxyEngine(
    private val validator: ProfileCompatibilityValidator,
) : LocalProxyEngine {
    @Volatile
    private var running = false

    override suspend fun start(config: ProxyEngineConfig): Result<Unit> {
        val errors = validator.validationErrors(config.profile)
        return if (errors.isEmpty()) {
            running = true
            Result.success(Unit)
        } else {
            Result.failure(IllegalStateException(errors.joinToString(separator = "\n")))
        }
    }

    override suspend fun stop(): Result<Unit> {
        running = false
        return Result.success(Unit)
    }

    override fun isRunning(): Boolean = running

    override fun trafficSnapshot(sampledAtMillis: Long): TrafficSnapshot {
        return TrafficSnapshot(sampledAtMillis = sampledAtMillis)
    }
}
