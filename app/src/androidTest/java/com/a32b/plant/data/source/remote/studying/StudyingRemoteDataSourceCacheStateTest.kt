package com.a32b.plant.data.source.remote.studying

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreSettings
import com.google.firebase.firestore.MemoryCacheSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 공부 중 목록 구독이 "서버에서 확인한 목록인지"를 실제 Firestore SDK에서 맞게 알려 주는지 확인 (#1028)
 * 목록 내용(여기서는 빈 목록)이 그대로여도 연결이 끊기고 붙을 때 알려 줘야 화면이 혼자라는 안내를 내리고 다시 보인다
 *
 * PC의 Firestore·Auth 에뮬레이터가 필요하다 (운영·개발 서버에 접속하지 않도록 demo- 프로젝트 ID를 쓴다):
 *   firebase emulators:start --only firestore,auth --project demo-plant
 *   adb reverse tcp:8080 tcp:8080 && adb reverse tcp:9099 tcp:9099
 */
@RunWith(AndroidJUnit4::class)
class StudyingRemoteDataSourceCacheStateTest {

    private val scope = CoroutineScope(Dispatchers.IO)
    private val results = Channel<ObserveStudyingUsersResult>(Channel.UNLIMITED)

    @Before
    fun setUp() = runBlocking<Unit> { db.enableNetwork().await() }

    @After
    fun tearDown() = scope.cancel()

    private fun observe() {
        val dataSource = StudyingRemoteDataSourceImpl(auth, db)
        // 다른 테스트와 겹치지 않는 분류라 목록은 항상 비어 있다
        scope.launch { dataSource.observeStudyingUser("없는 분류", 10L).collect { results.send(it) } }
    }

    private suspend fun next() = withTimeout(20_000L) { results.receive() }

    @Test
    fun online_emptyList_isFromServer() = runBlocking {
        observe()
        assertEquals(ObserveStudyingUsersResult(emptyList(), isFromCache = false), next())
    }

    @Test
    fun startOffline_emptyListIsFromCache_thenFromServerWhenConnected() = runBlocking {
        db.disableNetwork().await()
        observe()
        assertEquals(ObserveStudyingUsersResult(emptyList(), isFromCache = true), next())

        db.enableNetwork().await()
        assertEquals(ObserveStudyingUsersResult(emptyList(), isFromCache = false), next())
    }

    @Test
    fun disconnectedWhileObserving_sameListIsFromCache() = runBlocking {
        observe()
        assertEquals(ObserveStudyingUsersResult(emptyList(), isFromCache = false), next())

        db.disableNetwork().await()
        assertEquals(ObserveStudyingUsersResult(emptyList(), isFromCache = true), next())
    }

    companion object {
        private const val HOST = "127.0.0.1"

        private lateinit var app: FirebaseApp
        private lateinit var db: FirebaseFirestore
        private lateinit var auth: FirebaseAuth

        @JvmStatic
        @BeforeClass
        fun setUpClass() = runBlocking<Unit> {
            val options = FirebaseOptions.Builder()
                .setProjectId("demo-plant")
                .setApplicationId("1:1:android:1")
                .setApiKey("fake-api-key")
                .build()
            app = FirebaseApp.initializeApp(ApplicationProvider.getApplicationContext(), options, "verify1028")
            auth = FirebaseAuth.getInstance(app).apply { useEmulator(HOST, 9099) }
            db = FirebaseFirestore.getInstance(app).apply {
                useEmulator(HOST, 8080)
                firestoreSettings = FirebaseFirestoreSettings.Builder()
                    .setLocalCacheSettings(MemoryCacheSettings.newBuilder().build())
                    .build()
            }
            auth.signInAnonymously().await()
        }

        @JvmStatic
        @AfterClass
        fun tearDownClass() = runBlocking<Unit> {
            auth.signOut()
            db.terminate().await()
            app.delete()
        }
    }
}
