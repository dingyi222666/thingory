package com.thingory.core.sync

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.thingory.shared.domain.OrganizeUndoSnapshot
import com.thingory.shared.repository.OrganizeSnapshotStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * [OrganizeSnapshotStore] 的本机 DataStore Preferences 实现。
 * 以 JSON 数组持久化最近 [MAX_SNAPSHOTS]（3）条 [OrganizeUndoSnapshot]，支持跨重启一键全部撤销与单条撤回。
 */
class DataStoreOrganizeSnapshotStore(
    private val dataStore: DataStore<Preferences>,
) : OrganizeSnapshotStore {

    private object Keys {
        val SNAPSHOTS_JSON = stringPreferencesKey("organize_undo_snapshots_v1")
    }

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val listSerializer = ListSerializer(OrganizeUndoSnapshot.serializer())

    override val snapshots: Flow<List<OrganizeUndoSnapshot>> = dataStore.data.map(::decode)

    override suspend fun current(): List<OrganizeUndoSnapshot> = decode(dataStore.data.first())

    override suspend fun save(snapshot: OrganizeUndoSnapshot) {
        dataStore.edit { prefs ->
            val currentList = decode(prefs)
            val nextList = (listOf(snapshot) + currentList.filterNot { it.snapshotId == snapshot.snapshotId })
                .sortedByDescending { it.createdAtMs }
                .take(MAX_SNAPSHOTS)
            prefs[Keys.SNAPSHOTS_JSON] = json.encodeToString(listSerializer, nextList)
        }
    }

    override suspend fun update(snapshot: OrganizeUndoSnapshot) {
        dataStore.edit { prefs ->
            val currentList = decode(prefs)
            val replaced = if (currentList.any { it.snapshotId == snapshot.snapshotId }) {
                currentList.map { if (it.snapshotId == snapshot.snapshotId) snapshot else it }
            } else {
                listOf(snapshot) + currentList
            }
            val nextList = replaced
                .sortedByDescending { it.createdAtMs }
                .take(MAX_SNAPSHOTS)
            prefs[Keys.SNAPSHOTS_JSON] = json.encodeToString(listSerializer, nextList)
        }
    }

    private fun decode(prefs: Preferences): List<OrganizeUndoSnapshot> {
        val raw = prefs[Keys.SNAPSHOTS_JSON]?.trim()?.takeIf { it.isNotEmpty() } ?: return emptyList()
        return runCatching {
            json.decodeFromString(listSerializer, raw)
                .sortedByDescending { it.createdAtMs }
                .take(MAX_SNAPSHOTS)
        }.getOrElse { emptyList() }
    }

    companion object {
        const val MAX_SNAPSHOTS: Int = 3
    }
}
