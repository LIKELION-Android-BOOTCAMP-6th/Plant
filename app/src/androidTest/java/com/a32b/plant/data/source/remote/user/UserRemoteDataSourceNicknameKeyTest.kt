package com.a32b.plant.data.source.remote.user

import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreSettings
import com.google.firebase.firestore.MemoryCacheSettings
import com.google.firebase.functions.FirebaseFunctions
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import org.json.JSONObject
import org.junit.After
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith
import java.net.HttpURLConnection
import java.net.URL

/**
 * 닉네임 중복 확인용 키(#875)로 실제 [UserRemoteDataSourceImpl]이 보안 규칙과 함께 맞게 동작하는지 확인
 * - 첫 로그인·닉네임 변경에서 영문 대소문자만 다른 닉네임은 중복으로 판정
 * - 대소문자만 바꾸는 변경은 내 키 문서를 그대로 두고 users만 바꿈
 * - #875 이전에 겹쳐 등록된 계정은 다른 사람 키 문서를 지우지 않고 바꿀 수 있음
 *
 * PC의 Firestore·Auth 에뮬레이터가 필요하다 (운영·개발 서버에 접속하지 않도록 demo- 프로젝트 ID를 쓴다):
 *   firebase emulators:start --only firestore,auth --project demo-plant
 *   adb reverse tcp:8080 tcp:8080 && adb reverse tcp:9099 tcp:9099
 * Auth 에뮬레이터는 평문 HTTP라 debug 빌드에 127.0.0.1 평문 허용 설정이 있어야 한다.
 * 앱의 기본 Firebase 앱은 건드리지 않고, 별도 이름의 FirebaseApp을 만들어 쓴다.
 */
@RunWith(AndroidJUnit4::class)
class UserRemoteDataSourceNicknameKeyTest {

    private val db get() = sharedDb
    private val uid get() = sharedUid
    private val dataSource get() = UserRemoteDataSourceImpl(sharedDb, FirebaseFunctions.getInstance(sharedApp))

    // 테스트마다 데이터만 비운다 (같은 이름의 FirebaseApp을 테스트마다 다시 만들면 Firebase 내부 DataStore가 겹쳐 프로세스가 죽는다)
    @Before
    fun setUp() = clearFirestore()

    @After
    fun tearDown() = clearFirestore()

    @Test
    fun firstLogin_caseOnlyDifferentNickname_isTaken() = runBlocking {
        seed("users/$uid", mapOf("nickname" to "", "isFirstLogin" to true))
        seed("nicknames/tester001", mapOf("nickname" to "Tester001", "uid" to OTHER_UID))

        assertEquals(CompleteFirstLoginResult.NicknameTaken, dataSource.completeFirstLogin(uid, "TESTER001"))
        assertEquals("", read("users/$uid")!!.getString("nickname"))
    }

    @Test
    fun firstLogin_storesKeyDocumentAndTypedNickname() = runBlocking {
        seed("users/$uid", mapOf("nickname" to "", "isFirstLogin" to true))

        assertEquals(CompleteFirstLoginResult.Completed, dataSource.completeFirstLogin(uid, "Plant_01"))
        assertEquals(mapOf("nickname" to "Plant_01", "uid" to uid), read("nicknames/plant_01")!!.toMap())
        assertEquals("Plant_01", read("users/$uid")!!.getString("nickname"))
    }

    @Test
    fun updateProfile_caseOnlyChange_keepsMyKeyDocument() = runBlocking {
        seed("users/$uid", mapOf("nickname" to "Alice", "profileImg" to "1", "unlockedProfileLevel" to 3))
        seed("nicknames/alice", mapOf("nickname" to "Alice", "uid" to uid))

        assertEquals(UpdateProfileResult.Updated, dataSource.updateProfile(uid, "ALICE", "1"))
        assertEquals("ALICE", read("users/$uid")!!.getString("nickname"))
        // 키 문서는 다시 쓰지 않으므로 처음 등록한 표기가 남는다
        assertEquals(mapOf("nickname" to "Alice", "uid" to uid), read("nicknames/alice")!!.toMap())
    }

    @Test
    fun updateProfile_caseOnlyDifferentFromOthers_isTaken() = runBlocking {
        seed("users/$uid", mapOf("nickname" to "Alice", "profileImg" to "1", "unlockedProfileLevel" to 3))
        seed("nicknames/alice", mapOf("nickname" to "Alice", "uid" to uid))
        seed("nicknames/bob01", mapOf("nickname" to "Bob01", "uid" to OTHER_UID))

        assertEquals(UpdateProfileResult.NicknameTaken, dataSource.updateProfile(uid, "BOB01", "1"))
        assertEquals("Alice", read("users/$uid")!!.getString("nickname"))
        assertEquals(mapOf("nickname" to "Alice", "uid" to uid), read("nicknames/alice")!!.toMap())
    }

    @Test
    fun updateProfile_deletesMyPreviousKeyDocument() = runBlocking {
        seed("users/$uid", mapOf("nickname" to "Alice", "profileImg" to "1", "unlockedProfileLevel" to 3))
        seed("nicknames/alice", mapOf("nickname" to "Alice", "uid" to uid))

        assertEquals(UpdateProfileResult.Updated, dataSource.updateProfile(uid, "Plant_01", "1"))
        assertNull(read("nicknames/alice"))
        assertEquals(mapOf("nickname" to "Plant_01", "uid" to uid), read("nicknames/plant_01")!!.toMap())
        assertEquals("Plant_01", read("users/$uid")!!.getString("nickname"))
    }

    @Test
    fun updateProfile_previousKeyOwnedByOthers_isKeptAndChangeSucceeds() = runBlocking {
        // #875 이전에 "Tester001"(다른 사람)과 "tester001"(나)이 함께 등록됐고, 이전 뒤 키 문서는 먼저 만든 사람 것
        seed("users/$uid", mapOf("nickname" to "tester001", "profileImg" to "1", "unlockedProfileLevel" to 3))
        seed("nicknames/tester001", mapOf("nickname" to "Tester001", "uid" to OTHER_UID))

        assertEquals(UpdateProfileResult.Updated, dataSource.updateProfile(uid, "새이름", "1"))
        assertEquals(mapOf("nickname" to "Tester001", "uid" to OTHER_UID), read("nicknames/tester001")!!.toMap())
        assertEquals(mapOf("nickname" to "새이름", "uid" to uid), read("nicknames/새이름")!!.toMap())
        assertEquals("새이름", read("users/$uid")!!.getString("nickname"))
    }

    // --- 에뮬레이터 REST (Bearer owner: 규칙을 거치지 않는 관리자 권한) ---

    // 시드는 documents:commit(POST)으로 넣는다 (HttpURLConnection은 PATCH를 보내지 못함)
    private fun documentsUrl(path: String) =
        "http://$HOST:8080/v1/projects/$PROJECT_ID/databases/(default)/documents/" +
            path.split("/").joinToString("/") { Uri.encode(it) }

    private fun seed(path: String, fields: Map<String, Any>) {
        val body = JSONObject().put("fields", JSONObject().apply {
            fields.forEach { (key, value) ->
                put(key, when (value) {
                    is String -> JSONObject().put("stringValue", value)
                    is Boolean -> JSONObject().put("booleanValue", value)
                    is Int -> JSONObject().put("integerValue", value.toString())
                    else -> error("지원하지 않는 값: $value")
                })
            }
        })
        val document = JSONObject(body.toString())
            .put("name", "projects/$PROJECT_ID/databases/(default)/documents/$path")
        val writes = JSONObject().put("writes", org.json.JSONArray().put(JSONObject().put("update", document)))
        val (code, text) = request("POST", "http://$HOST:8080/v1/projects/$PROJECT_ID/databases/(default)/documents:commit", writes.toString())
        check(code == 200) { "시드 실패 $path: $code $text" }
    }

    /** 문서가 없으면 null, 있으면 문자열 필드만 담은 JSON */
    private fun read(path: String): JSONObject? {
        val (code, text) = request("GET", documentsUrl(path), null)
        if (code == 404) return null
        check(code == 200) { "조회 실패 $path: $code" }
        val fields = JSONObject(text).optJSONObject("fields") ?: JSONObject()
        return JSONObject().apply {
            fields.keys().forEach { key -> fields.getJSONObject(key).optString("stringValue", null)?.let { put(key, it) } }
        }
    }

    private fun JSONObject.toMap(): Map<String, String> = keys().asSequence().associateWith { getString(it) }

    private fun clearFirestore() {
        request("DELETE", "http://$HOST:8080/emulator/v1/projects/$PROJECT_ID/databases/(default)/documents", null)
    }

    private fun request(method: String, url: String, body: String?): Pair<Int, String> {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.requestMethod = method
        connection.setRequestProperty("Authorization", "Bearer owner")
        if (body != null) {
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            connection.outputStream.use { it.write(body.toByteArray()) }
        }
        val code = connection.responseCode
        val stream = if (code < 400) connection.inputStream else connection.errorStream
        val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
        connection.disconnect()
        return code to text
    }

    companion object {
        private const val HOST = "127.0.0.1"
        private const val PROJECT_ID = "demo-plant"
        private const val OTHER_UID = "other-user"

        private lateinit var sharedApp: FirebaseApp
        private lateinit var sharedDb: FirebaseFirestore
        private lateinit var sharedUid: String

        @JvmStatic
        @BeforeClass
        fun setUpClass() = runBlocking {
            val options = FirebaseOptions.Builder()
                .setProjectId(PROJECT_ID)
                .setApplicationId("1:1:android:1")
                .setApiKey("fake-api-key")
                .build()
            sharedApp = FirebaseApp.initializeApp(ApplicationProvider.getApplicationContext(), options, "verify875")
            val auth = FirebaseAuth.getInstance(sharedApp).apply { useEmulator(HOST, 9099) }
            sharedDb = FirebaseFirestore.getInstance(sharedApp).apply {
                useEmulator(HOST, 8080)
                firestoreSettings = FirebaseFirestoreSettings.Builder()
                    .setLocalCacheSettings(MemoryCacheSettings.newBuilder().build())
                    .build()
            }
            sharedUid = auth.signInAnonymously().await().user!!.uid
        }

        @JvmStatic
        @AfterClass
        fun tearDownClass() = runBlocking {
            FirebaseAuth.getInstance(sharedApp).signOut()
            sharedDb.terminate().await()
            sharedApp.delete()
        }
    }
}
