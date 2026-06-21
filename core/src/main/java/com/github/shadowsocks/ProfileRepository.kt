package com.github.shadowsocks

import android.app.Application
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.room.Room
import com.github.shadowsocks.core.data.entity.ProfileEntity
import com.github.shadowsocks.core.data.entity.SsrUrlCodec
import com.github.shadowsocks.core.route.RouteMode
import com.github.shadowsocks.database.AppDatabase
import com.github.shadowsocks.database.ProfileRecord
import com.github.shadowsocks.database.LegacyProfileMigrator
import com.github.shadowsocks.database.toEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

interface ProfileRepository {
    val profiles: StateFlow<List<ProfileEntity>>
    val currentProfileId: StateFlow<Int>
    val currentProfile: StateFlow<ProfileEntity>

    fun selectProfile(id: Int)
    fun updateCurrentProfile(transform: (ProfileEntity) -> ProfileEntity)
    fun applyPerAppProxySettingsToAllProfiles(proxyApps: Boolean, bypass: Boolean, individual: String)
    fun addProfile(profile: ProfileEntity): ProfileEntity
    fun deleteProfile(id: Int): Boolean
    fun importProfiles(raw: CharSequence): List<ProfileEntity>
    fun exportProfiles(): String
}

class RoomProfileRepository(
    private val application: Application,
) : ProfileRepository {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val database = Room.databaseBuilder(
        application,
        AppDatabase::class.java,
        "profiles.db",
    ).addMigrations(
        AppDatabase.MIGRATION_1_2,
        AppDatabase.MIGRATION_2_3,
        AppDatabase.MIGRATION_3_4,
    ).build()
    private val preferenceStore: DataStore<Preferences> = PreferenceDataStoreFactory.create(
        scope = scope,
        produceFile = { application.filesDir.resolve("current_profile.preferences_pb") },
    )
    private val currentProfileKey = intPreferencesKey("current_profile_id")
    private val nextId = AtomicInteger(DEFAULT_PROFILE.id + 1)

    private val profilesState = MutableStateFlow(listOf(DEFAULT_PROFILE))
    private val currentIdState = MutableStateFlow(DEFAULT_PROFILE.id)
    private val currentProfileState = MutableStateFlow(DEFAULT_PROFILE)

    override val profiles: StateFlow<List<ProfileEntity>> = profilesState.asStateFlow()
    override val currentProfileId: StateFlow<Int> = currentIdState.asStateFlow()
    override val currentProfile: StateFlow<ProfileEntity> = currentProfileState.asStateFlow()

    init {
        runBlocking(Dispatchers.IO) {
            bootstrap()
        }
    }

    override fun selectProfile(id: Int) {
        selectProfileInternal(id, persistSelection = true)
    }

    override fun updateCurrentProfile(transform: (ProfileEntity) -> ProfileEntity) {
        val current = currentProfileState.value
        val updated = sanitize(transform(current))
        profilesState.update { items ->
            items.map { if (it.id == updated.id) updated else it }
        }
        currentProfileState.value = updated
        currentIdState.value = updated.id
        scope.launch {
            database.profileDao().upsert(updated.toRecord())
            persistSelection(updated.id)
        }
    }

    override fun applyPerAppProxySettingsToAllProfiles(proxyApps: Boolean, bypass: Boolean, individual: String) {
        val currentId = currentIdState.value
        val normalizedIndividual = individual.lineSequence()
            .map(String::trim)
            .filter(String::isNotBlank)
            .distinct()
            .joinToString(separator = "\n")
        val updated = profilesState.value.map { profile ->
            sanitize(
                profile.copy(
                    proxyApps = proxyApps,
                    bypass = bypass,
                    individual = normalizedIndividual,
                ),
            )
        }
        profilesState.value = updated
        val selected = updated.firstOrNull { it.id == currentId } ?: updated.firstOrNull() ?: DEFAULT_PROFILE
        currentIdState.value = selected.id
        currentProfileState.value = selected
        scope.launch {
            database.profileDao().upsertAll(updated.map(ProfileEntity::toRecord))
            persistSelection(selected.id)
        }
    }

    override fun addProfile(profile: ProfileEntity): ProfileEntity {
        val created = sanitize(profile.copy(id = nextId.getAndIncrement()))
        profilesState.update { it + created }
        selectProfileInternal(created.id, persistSelection = true)
        scope.launch {
            database.profileDao().upsert(created.toRecord())
        }
        return created
    }

    override fun deleteProfile(id: Int): Boolean {
        val currentItems = profilesState.value
        if (currentItems.none { it.id == id }) return false

        val remaining = currentItems.filterNot { it.id == id }
        val updated = remaining.ifEmpty { listOf(DEFAULT_PROFILE) }
        val selected = updated.firstOrNull { it.id == currentIdState.value } ?: updated.first()
        profilesState.value = updated
        currentIdState.value = selected.id
        currentProfileState.value = selected
        scope.launch {
            database.profileDao().deleteById(id)
            if (remaining.isEmpty()) {
                database.profileDao().upsert(DEFAULT_PROFILE.toRecord())
            }
            persistSelection(selected.id)
        }
        return true
    }

    override fun importProfiles(raw: CharSequence): List<ProfileEntity> {
        val decoded = SsrUrlCodec.decodeProfiles(raw)
        if (decoded.isEmpty()) return emptyList()
        val merged = mergeImportedProfiles(
            existingProfiles = profilesState.value,
            decodedProfiles = decoded,
            firstNewId = nextId.get(),
            sanitize = ::sanitize,
        )
        nextId.set(merged.nextId)
        profilesState.value = merged.allProfiles
        val selected = merged.importedProfiles.last()
        selectProfileInternal(selected.id, persistSelection = true)
        scope.launch {
            database.profileDao().upsertAll(merged.importedProfiles.map(ProfileEntity::toRecord))
        }
        return merged.importedProfiles
    }

    override fun exportProfiles(): String {
        return profilesState.value.joinToString(separator = "\n") { it.toSsrUri() }
    }

    private suspend fun bootstrap() {
        val stored: List<ProfileEntity> = database.profileDao().getAll().map { record -> sanitize(record.toEntity()) }
        if (stored.isEmpty()) {
            val imported = LegacyProfileMigrator.import(application)
            if (imported.profiles.isNotEmpty()) {
                val sanitized = imported.profiles.map(::sanitize)
                database.profileDao().upsertAll(sanitized.map(ProfileEntity::toRecord))
                profilesState.value = sanitized
                nextId.set((sanitized.maxOfOrNull { profile -> profile.id } ?: 0) + 1)
                val selected = imported.selectedProfileId
                    ?.takeIf { id -> sanitized.any { profile -> profile.id == id } }
                    ?: sanitized.first().id
                currentIdState.value = selected
                currentProfileState.value = sanitized.first { it.id == selected }
                persistSelection(selected)
                return
            }

            database.profileDao().upsert(DEFAULT_PROFILE.toRecord())
            profilesState.value = listOf(DEFAULT_PROFILE)
            currentIdState.value = DEFAULT_PROFILE.id
            currentProfileState.value = DEFAULT_PROFILE
            persistSelection(DEFAULT_PROFILE.id)
            return
        }

        profilesState.value = stored
        database.profileDao().upsertAll(stored.map(ProfileEntity::toRecord))
        nextId.set((stored.maxOfOrNull { profile -> profile.id } ?: 0) + 1)
        val savedId = preferenceStore.data.first()[currentProfileKey] ?: stored.first().id
        selectProfileInternal(savedId, persistSelection = false)
    }

    private fun selectProfileInternal(id: Int, persistSelection: Boolean) {
        val selected = profilesState.value.firstOrNull { it.id == id } ?: profilesState.value.firstOrNull() ?: DEFAULT_PROFILE
        currentIdState.value = selected.id
        currentProfileState.value = selected
        if (persistSelection) {
            scope.launch { persistSelection(selected.id) }
        }
    }

    private suspend fun persistSelection(id: Int) {
        preferenceStore.edit { it[currentProfileKey] = id }
    }

    private fun sanitize(profile: ProfileEntity): ProfileEntity {
        return profile.copy(
            method = profile.method.trim().lowercase(),
            protocol = profile.protocol.trim().lowercase(),
            obfs = profile.obfs.trim().lowercase(),
            route = RouteMode.fromValue(profile.route).value,
            udpdns = true,
        )
    }

    private companion object {
        val DEFAULT_PROFILE = ProfileEntity(
            id = 1,
            name = "Default",
            host = "",
            remotePort = 8388,
            localPort = 1080,
            password = "",
            method = "none",
            protocol = "auth_chain_d",
            obfs = "tls1.2_ticket_auth",
            udpdns = true,
        )
    }
}

private fun ProfileEntity.toRecord(): ProfileRecord {
    return ProfileRecord(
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

internal fun findImportedProfileMatch(
    existingProfiles: List<ProfileEntity>,
    imported: ProfileEntity,
    consumedMatchIds: Set<Int> = emptySet(),
): ProfileEntity? {
    val candidates = existingProfiles.asSequence().filter { it.id !in consumedMatchIds }
    return candidates.firstOrNull { it.hasSameSsrEndpoint(imported) }
        ?: existingProfiles.asSequence()
            .filter { it.id !in consumedMatchIds }
            .firstOrNull { it.hasSameSubscriptionProfileKey(imported) }
}

internal data class ImportedProfilesMerge(
    val allProfiles: List<ProfileEntity>,
    val importedProfiles: List<ProfileEntity>,
    val nextId: Int,
)

internal fun mergeImportedProfiles(
    existingProfiles: List<ProfileEntity>,
    decodedProfiles: List<ProfileEntity>,
    firstNewId: Int,
    sanitize: (ProfileEntity) -> ProfileEntity = { it },
): ImportedProfilesMerge {
    var nextId = firstNewId
    val updatedProfiles = existingProfiles.toMutableList()
    val consumedMatchIds = mutableSetOf<Int>()
    val imported = decodedProfiles.map { profile ->
        val sanitized = sanitize(profile)
        val existing = findImportedProfileMatch(updatedProfiles, sanitized, consumedMatchIds)
        val importedProfile = if (existing == null) {
            sanitize(sanitized.copy(id = nextId++))
        } else {
            consumedMatchIds += existing.id
            sanitize(sanitized.withInheritedLocalProfileSettings(existing))
        }
        val existingIndex = updatedProfiles.indexOfFirst { it.id == importedProfile.id }
        if (existingIndex >= 0) {
            updatedProfiles[existingIndex] = importedProfile
        } else {
            updatedProfiles += importedProfile
        }
        importedProfile
    }
    return ImportedProfilesMerge(
        allProfiles = updatedProfiles,
        importedProfiles = imported,
        nextId = nextId,
    )
}

internal fun ProfileEntity.withInheritedLocalProfileSettings(existing: ProfileEntity): ProfileEntity {
    return copy(
        id = existing.id,
        localPort = existing.localPort,
        route = existing.route,
        proxyApps = existing.proxyApps,
        bypass = existing.bypass,
        udpdns = existing.udpdns,
        udp0Rtt = existing.udp0Rtt,
        dns = existing.dns,
        chinaDns = existing.chinaDns,
        ipv6 = existing.ipv6,
        individual = existing.individual,
        tx = existing.tx,
        rx = existing.rx,
        elapsed = existing.elapsed,
        date = existing.date,
        userOrder = existing.userOrder,
        auth = existing.auth,
    )
}

private fun ProfileEntity.hasSameSsrEndpoint(other: ProfileEntity): Boolean {
    return normalizedHost() == other.normalizedHost() &&
        remotePort == other.remotePort &&
        method.normalizedOption() == other.method.normalizedOption() &&
        protocol.normalizedOption() == other.protocol.normalizedOption() &&
        protocolParam == other.protocolParam &&
        obfs.normalizedOption() == other.obfs.normalizedOption() &&
        obfsParam == other.obfsParam &&
        password == other.password &&
        (urlGroup.isBlank() || other.urlGroup.isBlank() || urlGroup == other.urlGroup)
}

private fun ProfileEntity.hasSameSubscriptionProfileKey(other: ProfileEntity): Boolean {
    return urlGroup.isNotBlank() &&
        other.urlGroup.isNotBlank() &&
        name.isNotBlank() &&
        other.name.isNotBlank() &&
        urlGroup == other.urlGroup &&
        name == other.name
}

private fun ProfileEntity.normalizedHost(): String {
    return host.trim()
        .removePrefix("[")
        .removeSuffix("]")
        .lowercase(Locale.ENGLISH)
}

private fun String.normalizedOption(): String = trim().lowercase(Locale.ENGLISH)
