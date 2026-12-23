package com.a32b.plant.data.source.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.a32b.plant.core.util.safeRunCatching
import com.a32b.plant.data.model.StudyingGoalDraftDto
import com.a32b.plant.data.model.StudyingSessionDto
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

private const val PREFERENCE_NAME = "studying_local"
private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = PREFERENCE_NAME)

@Singleton
class StudyingLocalDataSourceImpl @Inject constructor(
    @ApplicationContext private val context: Context
) : StudyingLocalDataSource {

    private val USER_ID = stringPreferencesKey("userId")
    private val POT_ID = stringPreferencesKey("potId")
    private val TAG = stringPreferencesKey("tag")
    private val TITLE = stringPreferencesKey("title")
    private val TIME = longPreferencesKey("time")
    private val LOG = stringPreferencesKey("log")
    private val STARTEDAT = longPreferencesKey("startedAt")
    private val IS_PAUSED = booleanPreferencesKey("isPaused")
    private val STATUS = stringPreferencesKey("status")
    private val SESSION_ID = stringPreferencesKey("sessionId")
    private val COMPLETED = stringPreferencesKey("completed")
    private val TAG_ID = stringPreferencesKey("tagId")
    private val LEVEL = stringPreferencesKey("level")
    private val POT_TYPE = stringPreferencesKey("potType")

    // 목표 입력 창 임시 글 — 세션 백업과 따로 쓰고 읽음 (clear()에서는 함께 삭제)
    private val DRAFT_USER_ID = stringPreferencesKey("goalDraftUserId")
    private val DRAFT_POT_ID = stringPreferencesKey("goalDraftPotId")
    private val DRAFT_LOGS = stringPreferencesKey("goalDraftLogs")

    override suspend fun save(studying: StudyingSessionDto) {
        context.dataStore.edit { preferences ->
            preferences[USER_ID] = studying.userId
            preferences[POT_ID] = studying.potId
            preferences[TAG] = studying.tag
            preferences[TITLE] = studying.title
            preferences[TIME] = studying.time
            preferences[STARTEDAT] = studying.startedAt
            preferences[IS_PAUSED] = studying.isPaused
            studying.status?.let { preferences[STATUS] = it }
            studying.sessionId?.let { preferences[SESSION_ID] = it }
            studying.completed?.let { preferences[COMPLETED] = Json.encodeToString(it) }
            studying.tagId?.let { preferences[TAG_ID] = it }
            studying.level?.let { preferences[LEVEL] = it }
            studying.potType?.let { preferences[POT_TYPE] = it }
            studying.log?.let {
                preferences[LOG] = Json.encodeToString(it)
            }
        }
    }

    override suspend fun updateTime(sessionId: String, time: Long, studyingStatus: String) {
        context.dataStore.edit { preferences ->
            if (preferences[SESSION_ID] != sessionId) return@edit
            if (preferences[STATUS] != studyingStatus) return@edit
            if (preferences[IS_PAUSED] == true) return@edit
            preferences[TIME] = time
        }
    }

    override suspend fun read(): StudyingSessionDto? {
        val preferences = context.dataStore.data
            .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
            .first()

        val userId = preferences[USER_ID] ?: return null
        val potId = preferences[POT_ID] ?: return null
        val tag = preferences[TAG] ?: return null
        val title = preferences[TITLE] ?: return null
        val time = preferences[TIME] ?: return null
        val startedAt = preferences[STARTEDAT] ?: return null
        val log = preferences[LOG]?.let {
            safeRunCatching { Json.decodeFromString<List<String>>(it) }.getOrNull()
        } //log를 나중에 작성한 경우일 수 있으니 nullable

        return StudyingSessionDto(
            userId = userId,
            potId = potId,
            tag = tag,
            title = title,
            time = time,
            log = log,
            startedAt = startedAt,
            isPaused = preferences[IS_PAUSED] ?: false, // 이전 버전 백업에는 값이 없으므로 공부 중으로 처리
            status = preferences[STATUS],
            sessionId = preferences[SESSION_ID], // 이전 버전 백업에는 값이 없음
            // 이전 버전 백업에는 값이 없고, 읽지 못하면 없는 것과 같이 처리 (복구 시 미완료로 채움)
            completed = preferences[COMPLETED]?.let {
                safeRunCatching { Json.decodeFromString<List<Boolean>>(it) }.getOrNull()
            },
            // 이전 버전 백업에는 값이 없음 (#883)
            tagId = preferences[TAG_ID],
            level = preferences[LEVEL],
            potType = preferences[POT_TYPE]
        )
    }

    override suspend fun clear() {
        context.dataStore.edit { it.clear() }
    }

    override suspend fun saveGoalDraft(draft: StudyingGoalDraftDto) {
        context.dataStore.edit { preferences ->
            preferences[DRAFT_USER_ID] = draft.userId
            preferences[DRAFT_POT_ID] = draft.potId
            preferences[DRAFT_LOGS] = Json.encodeToString(draft.logs)
        }
    }

    override suspend fun readGoalDraft(): StudyingGoalDraftDto? {
        val preferences = context.dataStore.data
            .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
            .first()

        val userId = preferences[DRAFT_USER_ID] ?: return null
        val potId = preferences[DRAFT_POT_ID] ?: return null
        val logs = preferences[DRAFT_LOGS]?.let {
            safeRunCatching { Json.decodeFromString<List<String>>(it) }.getOrNull()
        } ?: return null

        return StudyingGoalDraftDto(userId = userId, potId = potId, logs = logs)
    }

    override suspend fun clearGoalDraft() {
        context.dataStore.edit { preferences ->
            preferences.remove(DRAFT_USER_ID)
            preferences.remove(DRAFT_POT_ID)
            preferences.remove(DRAFT_LOGS)
        }
    }
}
