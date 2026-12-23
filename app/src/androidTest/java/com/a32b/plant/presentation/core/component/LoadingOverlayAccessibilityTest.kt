package com.a32b.plant.presentation.core.component

import android.accessibilityservice.AccessibilityServiceInfo
import android.os.SystemClock
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.a32b.plant.domain.error.AppError
import com.a32b.plant.domain.model.BlockedUser
import com.a32b.plant.domain.model.DailyGoldResult
import com.a32b.plant.domain.model.Pot
import com.a32b.plant.domain.model.SaveResult
import com.a32b.plant.domain.model.StudyLog
import com.a32b.plant.domain.model.User
import com.a32b.plant.domain.repository.AuthRepository
import com.a32b.plant.domain.repository.BlockRepository
import com.a32b.plant.domain.repository.PotRepository
import com.a32b.plant.domain.repository.ShopRepository
import com.a32b.plant.domain.repository.StudyLogRepository
import com.a32b.plant.domain.repository.UserRepository
import com.a32b.plant.domain.result.Result
import com.a32b.plant.domain.session.SessionExpiredNotifier
import com.a32b.plant.domain.session.SessionExpiredReason
import com.a32b.plant.domain.usecase.auth.ResolveUserSessionUseCase
import com.a32b.plant.domain.usecase.auth.SetNicknameUseCase
import com.a32b.plant.domain.usecase.auth.SignInWithGoogleUseCase
import com.a32b.plant.domain.usecase.auth.SignOutUseCase
import com.a32b.plant.domain.usecase.community.ObserveBlockedUsersUseCase
import com.a32b.plant.domain.usecase.community.UnblockUserUseCase
import com.a32b.plant.domain.usecase.pot.CompleteStudyPlanUseCase
import com.a32b.plant.domain.usecase.pot.DeleteEntirePotUseCase
import com.a32b.plant.domain.usecase.pot.GetPotDetailUseCase
import com.a32b.plant.domain.usecase.pot.RestoreCompletedPotUseCase
import com.a32b.plant.domain.usecase.pot.UpdatePotNameUseCase
import com.a32b.plant.domain.usecase.session.EnsureCurrentUserUseCase
import com.a32b.plant.domain.usecase.shop.PurchaseShopProductUseCase
import com.a32b.plant.domain.usecase.studyLog.DeleteStudyLogUseCase
import com.a32b.plant.domain.usecase.studyLog.GetStudyLogsUseCase
import com.a32b.plant.presentation.auth.ui.SignInScreen
import com.a32b.plant.presentation.auth.viewmodel.SignInViewModel
import com.a32b.plant.presentation.goalPresets.ui.GoalPresetInputDialog
import com.a32b.plant.presentation.home.ui.AttendanceDialogContent
import com.a32b.plant.presentation.home.viewmodel.AttendanceUiState
import com.a32b.plant.presentation.mypage.ui.BlockedUsersScreen
import com.a32b.plant.presentation.mypage.viewmodel.BlockedUsersViewModel
import com.a32b.plant.presentation.shop.ui.ShopScreen
import com.a32b.plant.presentation.shop.viewmodel.ShopViewModel
import com.a32b.plant.presentation.studyPlanDetail.ui.StudyPlanDetailScreen
import com.a32b.plant.presentation.studyPlanDetail.viewmodel.StudyPlanDetailViewModel
import com.a32b.plant.presentation.studying.session.StudySessionController
import com.a32b.plant.presentation.theme.PlantTheme
import java.lang.reflect.Proxy
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 로딩 덮개([LoadingBox])가 떠 있는 동안 덮개 아래 내용이 접근성 트리에서 빠지는지 확인 (#767)
 *
 * TalkBack의 두 번 탭은 터치가 아니라 노드의 ACTION_CLICK을 실행하므로 덮개의 터치 막기로는 막히지 않는다.
 * - 공통 부품: 접근성 서비스가 쓰는 경로(AccessibilityNodeInfo)로 노드를 찾아 직접 ACTION_CLICK을 실행해 본다
 * - 덮개를 쓰는 화면·다이얼로그: 처리 중에는 덮개 아래 노드가 없고, 처리가 끝나면 다시 나타나는지 본다
 * - 접근성 서비스가 받는 노드에 진행 안내(문구 + liveRegion)가 있는지 본다 (#768)
 * - 내 활동 화면은 CommunityActivityDeleteBlockTest(#753)가 확인한다
 */
@RunWith(AndroidJUnit4::class)
class LoadingOverlayAccessibilityTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val uiAutomation = InstrumentationRegistry.getInstrumentation().uiAutomation
    private val gate = CompletableDeferred<Unit>()
    private var isLoading by mutableStateOf(false)
    private var createdViewModel: ViewModel? = null

    @After
    fun tearDown() {
        gate.complete(Unit)
        createdViewModel?.viewModelScope?.cancel()
    }

    // ---------- 접근성 서비스 경로 ----------

    @Test
    fun control_withoutHiding_accessibilityClickPassesThroughLoadingBox() {
        // 대조군: 덮개만 있으면 ACTION_CLICK이 덮개 아래 버튼을 실행한다 (#767의 원인)
        var clicks = 0
        isLoading = true
        setThemedContent { ButtonUnderOverlay(hide = false) { clicks++ } }

        val button = waitForNode(BUTTON)
        assertNotNull("덮개 아래 버튼을 찾지 못함", button)
        clickByAccessibility(button!!)
        assertEquals(1, clicks)
    }

    @Test
    fun hiddenContent_isNotReachableWhileLoading_andWorksAfter() {
        var clicks = 0
        setThemedContent { ButtonUnderOverlay(hide = true) { clicks++ } }
        // 덮개가 뜨기 전에 TalkBack이 잡아 둔 노드
        val heldNode = waitForNode(BUTTON)
        assertNotNull("덮개가 뜨기 전 버튼을 찾지 못함", heldNode)

        isLoading = true
        composeRule.waitForIdle()
        assertTrue("덮개가 떠도 버튼 노드가 남아 있음", waitForNodeGone(BUTTON))
        clickByAccessibility(heldNode!!)
        assertEquals("덮개 아래 버튼이 실행됨", 0, clicks)

        isLoading = false
        composeRule.waitForIdle()
        val button = waitForNode(BUTTON)
        assertNotNull("덮개가 사라진 뒤 버튼이 돌아오지 않음", button)
        clickByAccessibility(button!!)
        assertEquals(1, clicks)
    }

    @Test
    fun loadingDialog_hidesScreenBelowFromAccessibilityWindows() {
        // LoadingDialog는 별도 창이라 아래 화면에 따로 처리하지 않는다. 접근성 서비스가 받는 창 목록에서 아래 화면이 빠지는지 확인
        val info = uiAutomation.serviceInfo
        val originalFlags = info.flags
        info.flags = originalFlags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        uiAutomation.serviceInfo = info
        try {
            setThemedContent {
                Button(onClick = {}) { Text(BUTTON) }
                if (isLoading) LoadingDialog()
            }
            assertTrue("덮기 전 버튼이 창 목록에 없음", waitUntil { isInAnyAppWindow(BUTTON) })
            val screenWindowId = appWindows().first { it.root?.findByText(BUTTON) != null }.id

            isLoading = true
            composeRule.waitForIdle()
            // 목록이 비었을 때 통과하지 않도록, 다른 앱 창(덮개 창)은 있고 아래 화면 창만 없는지 함께 본다
            assertTrue(
                "덮개 창만 남아야 하는데 아래 화면 창이 있거나 목록이 비어 있음",
                waitUntil { appWindows().let { windows -> windows.isNotEmpty() && windows.none { it.id == screenWindowId } } }
            )

            isLoading = false
            composeRule.waitForIdle()
            assertTrue("덮개가 닫힌 뒤 버튼이 창 목록에 없음", waitUntil { isInAnyAppWindow(BUTTON) })
        } finally {
            info.flags = originalFlags
            uiAutomation.serviceInfo = info
        }
    }

    @Test
    fun loadingBox_exposesPoliteLiveRegionWithMessage() {
        setThemedContent { ButtonUnderOverlay(hide = true) {} }
        assertNull("덮개가 뜨기 전에 진행 안내가 있음", findLoadingNode())

        isLoading = true
        composeRule.waitForIdle()
        assertTrue("진행 안내 노드를 찾지 못함", waitUntil { findLoadingNode() != null })
        assertEquals(View.ACCESSIBILITY_LIVE_REGION_POLITE, findLoadingNode()!!.liveRegion)

        isLoading = false
        composeRule.waitForIdle()
        assertTrue("덮개가 사라진 뒤에도 진행 안내가 남음", waitUntil { findLoadingNode() == null })
    }

    // ---------- 다이얼로그 ----------

    @Test
    fun confirmDialog() {
        setThemedContent {
            ConfirmDialog(text = "삭제할까요?", onDismiss = {}, onConfirm = {}, confirmBtnText = "삭제", isLoading = isLoading)
        }
        assertHiddenOnlyWhileLoading("삭제할까요?", "취소", "삭제")
    }

    @Test
    fun goalPresetInputDialog() {
        setThemedContent {
            GoalPresetInputDialog("영어 단어", isEditing = true, isSaving = isLoading, {}, {}, {}, {})
        }
        assertHiddenOnlyWhileLoading("영어 단어", "삭제", "저장", "닫기")
    }

    @Test
    fun attendanceDialog() {
        setThemedContent {
            AttendanceDialogContent(AttendanceUiState(count = 3, isChecking = isLoading, buttonText = "출석하기"))
        }
        assertHiddenOnlyWhileLoading("출석 체크", "출석하기", "취소")
    }

    // ---------- 화면 (응답을 gate로 붙잡아 처리 중 상태를 만든다) ----------

    @Test
    fun shopScreen_whileClaimingGold_hidesContentButKeepsTopBar() {
        val shopRepository = object : ShopRepository by unused() {
            override suspend fun claimDailyGold(): Result<DailyGoldResult> {
                gate.await()
                return Result.Success(DailyGoldResult.AlreadyClaimed)
            }
        }
        val viewModel = ShopViewModel(
            userRepository = userRepository,
            shopRepository = shopRepository,
            purchaseShopProductUseCase = PurchaseShopProductUseCase(shopRepository, ensureCurrentUser),
            ensureCurrentUserUseCase = ensureCurrentUser
        ).also { createdViewModel = it }
        setThemedContent { ShopScreen(rememberNavController(), viewModel) }
        assertExists("오늘의 무료 골드", "아이템")

        composeRule.runOnUiThread { viewModel.claimDailyGold() }
        composeRule.waitForIdle()
        assertTrue(viewModel.uiState.value.isClaimingGold)
        assertDoesNotExist("오늘의 무료 골드", "아이템")
        // 상단바는 덮개 밖이라 터치처럼 TalkBack으로도 뒤로 갈 수 있다
        composeRule.onNode(hasContentDescription("뒤로가기")).assertExists()

        gate.complete(Unit)
        composeRule.waitUntil(WAIT_MS) { !viewModel.uiState.value.isClaimingGold }
        assertExists("오늘의 무료 골드", "아이템")
    }

    @Test
    fun blockedUsersScreen_whileUnblocking_hidesListButKeepsTopBar() {
        val first = BlockedUser.create("u1", "첫째", "0")
        val second = BlockedUser.create("u2", "둘째", "0")
        val users = MutableStateFlow(listOf(first, second))
        val blockRepository = object : BlockRepository by unused() {
            override fun observeBlockedUsers(uid: String): Flow<Result<List<BlockedUser>>> = users.map { Result.Success(it) }
            override suspend fun unblockUser(uid: String, blockedUid: String): Result<SaveResult> {
                // 실제처럼 목록에서 먼저 빠지고(확인 창 닫힘) 응답은 나중에 온다
                users.value = users.value.filterNot { it.uid == blockedUid }
                gate.await()
                return Result.Success(SaveResult.Saved)
            }
        }
        val viewModel = BlockedUsersViewModel(
            ObserveBlockedUsersUseCase(blockRepository, userRepository),
            UnblockUserUseCase(blockRepository, ensureCurrentUser)
        ).also { createdViewModel = it }
        setThemedContent { BlockedUsersScreen(rememberNavController(), viewModel) }
        assertExists("첫째", "둘째")

        composeRule.runOnUiThread {
            viewModel.openUnblockDialog(first)
            viewModel.confirmUnblock()
        }
        composeRule.waitForIdle()
        assertTrue(viewModel.uiState.value.isLoading)
        assertNull("확인 창이 닫히지 않아 화면 덮개를 확인할 수 없음", viewModel.uiState.value.unblockTarget)
        assertDoesNotExist("둘째", "차단 해제")
        composeRule.onNode(hasContentDescription("뒤로가기")).assertExists()

        gate.complete(Unit)
        composeRule.waitUntil(WAIT_MS) { !viewModel.uiState.value.isLoading }
        assertExists("둘째", "차단 해제")
    }

    @Test
    fun blockedUsersScreen_showsOneOverlayAtATime_whileUnblocking() {
        // 확인 창과 화면에 덮개가 함께 떴을 때 Z Flip 3 삼성 TalkBack 15.1이 진행 안내를 읽지 않았다 (#768)
        val user = BlockedUser.create("u1", "첫째", "0")
        val users = MutableStateFlow(listOf(user))
        val blockRepository = object : BlockRepository by unused() {
            override fun observeBlockedUsers(uid: String): Flow<Result<List<BlockedUser>>> = users.map { Result.Success(it) }
            override suspend fun unblockUser(uid: String, blockedUid: String): Result<SaveResult> {
                gate.await()
                return Result.Success(SaveResult.Saved)
            }
        }
        val viewModel = BlockedUsersViewModel(
            ObserveBlockedUsersUseCase(blockRepository, userRepository),
            UnblockUserUseCase(blockRepository, ensureCurrentUser)
        ).also { createdViewModel = it }
        setThemedContent { BlockedUsersScreen(rememberNavController(), viewModel) }

        composeRule.runOnUiThread {
            viewModel.openUnblockDialog(user)
            viewModel.confirmUnblock()
        }
        composeRule.waitForIdle()
        assertNotNull("확인 창이 열려 있지 않음", viewModel.uiState.value.unblockTarget)
        composeRule.onAllNodes(hasContentDescription(LOADING_MESSAGE)).assertCountEquals(1)

        // 목록에서 빠지면 확인 창이 닫히고 화면의 덮개가 이어받는다
        composeRule.runOnUiThread { users.value = emptyList() }
        composeRule.waitForIdle()
        assertTrue(viewModel.uiState.value.isLoading)
        assertNull("확인 창이 닫히지 않음", viewModel.uiState.value.unblockTarget)
        composeRule.onAllNodes(hasContentDescription(LOADING_MESSAGE)).assertCountEquals(1)

        gate.complete(Unit)
        composeRule.waitUntil(WAIT_MS) { !viewModel.uiState.value.isLoading }
        composeRule.onAllNodes(hasContentDescription(LOADING_MESSAGE)).assertCountEquals(0)
    }

    @Test
    fun renameDialog_whileSaving_hidesInputAndButtons() {
        val potRepository = object : PotRepository by unused() {
            override suspend fun getUserPotById(uid: String, potId: String): Pot =
                Pot.EMPTY.copy(id = potId, tagName = "영어", name = "내 화분")

            override suspend fun updatePotName(uid: String, potId: String, newName: String): Result<SaveResult> {
                gate.await()
                // 실패하면 창이 열린 채 남아 다시 입력할 수 있어야 한다
                return Result.Failure(AppError.Network())
            }
        }
        val logRepository = object : StudyLogRepository by unused() {
            override fun getStudyLogs(uid: String, potId: String): Flow<Result<List<StudyLog>>> =
                MutableStateFlow(Result.Success(emptyList()))
        }
        val viewModel = StudyPlanDetailViewModel(
            savedStateHandle = SavedStateHandle(mapOf("potId" to "pot-1")),
            getPotDetailUseCase = GetPotDetailUseCase(potRepository),
            getStudyLogsUseCase = GetStudyLogsUseCase(logRepository),
            updatePotNameUseCase = UpdatePotNameUseCase(potRepository, ensureCurrentUser),
            deleteStudyLogUseCase = DeleteStudyLogUseCase(logRepository, ensureCurrentUser),
            deleteEntirePotUseCase = DeleteEntirePotUseCase(potRepository, ensureCurrentUser),
            completeStudyPlanUseCase = CompleteStudyPlanUseCase(potRepository, ensureCurrentUser),
            restoreCompletedPotUseCase = RestoreCompletedPotUseCase(potRepository, ensureCurrentUser),
            ensureCurrentUserUseCase = ensureCurrentUser,
            // 이름 변경에서는 쓰지 않는다
            studySessionController = StudySessionController(
                repository = unused(),
                userRepository = userRepository,
                authRepository = unused(),
                ensureCurrentUserUseCase = ensureCurrentUser,
                timer = unused(),
                clock = unused()
            )
        ).also { createdViewModel = it }
        setThemedContent { StudyPlanDetailScreen(rememberNavController(), viewModel) }
        composeRule.runOnUiThread { viewModel.setEditDialogShown(true) }
        composeRule.waitForIdle()
        composeRule.onNode(hasSetTextAction()).assertExists()
        assertExists("제목 변경", "취소", "확인")

        composeRule.runOnUiThread { viewModel.updatePotName("새 이름") }
        composeRule.waitForIdle()
        assertTrue(viewModel.isRenaming.value)
        composeRule.onNode(hasSetTextAction()).assertDoesNotExist()
        assertDoesNotExist("제목 변경", "취소", "확인")

        gate.complete(Unit)
        composeRule.waitUntil(WAIT_MS) { !viewModel.isRenaming.value }
        composeRule.onNode(hasSetTextAction()).assertExists()
        assertExists("제목 변경", "취소", "확인")
    }

    @Test
    fun signInScreen_whileSigningIn_hidesGoogleButtonOnly() {
        val authRepository = unused<AuthRepository>()
        val viewModel = SignInViewModel(
            SignInWithGoogleUseCase(authRepository, ResolveUserSessionUseCase(userRepository)),
            SetNicknameUseCase(userRepository),
            SignOutUseCase(authRepository, userRepository)
        ).also { createdViewModel = it }
        setThemedContent { SignInScreen(rememberNavController(), viewModel) }
        assertExists(GOOGLE_BUTTON)

        composeRule.runOnUiThread { viewModel.tryStartGoogleSignIn() }
        composeRule.waitForIdle()
        assertDoesNotExist(GOOGLE_BUTTON)
        // 덮개는 버튼만 덮으므로 나머지는 그대로 읽힌다
        assertExists("간편하게 시작해 보세요")

        composeRule.runOnUiThread { viewModel.cancelGoogleSignIn() }
        composeRule.waitForIdle()
        assertExists(GOOGLE_BUTTON)
    }

    // ---------- 도우미 ----------

    private val userRepository = object : UserRepository by unused() {
        override val currentUser: StateFlow<User?> = MutableStateFlow(User.create().copy(uid = "uid-1", nickname = "나"))
    }
    private val ensureCurrentUser = EnsureCurrentUserUseCase(
        userRepository,
        object : SessionExpiredNotifier {
            override fun notifySessionExpired(reason: SessionExpiredReason) = Unit
        }
    )

    private fun setThemedContent(content: @Composable () -> Unit) {
        composeRule.setContent { PlantTheme(darkTheme = false) { content() } }
        composeRule.waitForIdle()
    }

    @Composable
    private fun ButtonUnderOverlay(hide: Boolean, onClick: () -> Unit) {
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.hideFromAccessibilityWhileLoading(hide && isLoading)) {
                Button(onClick = onClick) { Text(BUTTON) }
            }
            if (isLoading) LoadingBox()
        }
    }

    /** 처리 전에는 보이고, 처리 중에는 로딩 표시만 남고, 끝나면 다시 보이는지 */
    private fun assertHiddenOnlyWhileLoading(vararg texts: String) {
        assertExists(*texts)

        isLoading = true
        composeRule.waitForIdle()
        assertDoesNotExist(*texts)
        composeRule.onAllNodes(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate)).assertCountEquals(1)
        composeRule.onNode(hasContentDescription(LOADING_MESSAGE)).assertExists()

        isLoading = false
        composeRule.waitForIdle()
        assertExists(*texts)
    }

    private fun assertExists(vararg texts: String) =
        texts.forEach { composeRule.onNode(hasText(it)).assertExists() }

    private fun assertDoesNotExist(vararg texts: String) =
        texts.forEach { composeRule.onNode(hasText(it)).assertDoesNotExist() }

    private fun clickByAccessibility(node: AccessibilityNodeInfo) {
        node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        composeRule.waitForIdle()
    }

    /** [text]가 있는, 클릭할 수 있는 노드 (글자가 버튼의 자식 노드로 나오면 버튼까지 올라간다) */
    private fun findNode(text: String): AccessibilityNodeInfo? {
        var node = uiAutomation.rootInActiveWindow?.findByText(text)
        while (node != null && !node.isClickable) node = node.parent
        return node
    }

    private fun findLoadingNode(): AccessibilityNodeInfo? =
        uiAutomation.rootInActiveWindow?.findFirst { it.contentDescription?.toString() == LOADING_MESSAGE }

    // 부분 일치가 아니라 글자가 정확히 같은 노드를 찾으려고 트리를 직접 훑는다
    private fun AccessibilityNodeInfo.findByText(text: String): AccessibilityNodeInfo? =
        findFirst { it.text?.toString() == text }

    private fun AccessibilityNodeInfo.findFirst(match: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (match(this)) return this
        for (i in 0 until childCount) getChild(i)?.findFirst(match)?.let { return it }
        return null
    }

    private fun waitForNode(text: String): AccessibilityNodeInfo? {
        waitUntil { findNode(text) != null }
        return findNode(text)
    }

    private fun waitForNodeGone(text: String): Boolean =
        waitUntil { uiAutomation.rootInActiveWindow != null && findNode(text) == null }

    private fun appWindows(): List<AccessibilityWindowInfo> =
        uiAutomation.windows.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }

    private fun isInAnyAppWindow(text: String): Boolean =
        appWindows().any { it.root?.findByText(text) != null }

    // 접근성 노드·창 목록은 화면이 그려진 뒤 조금 늦게 바뀌므로 기다린다
    private fun waitUntil(condition: () -> Boolean): Boolean {
        val deadline = SystemClock.uptimeMillis() + WAIT_MS
        while (SystemClock.uptimeMillis() < deadline) {
            if (condition()) return true
            SystemClock.sleep(100)
        }
        return condition()
    }

    private companion object {
        const val BUTTON = "덮개 아래 버튼"
        const val LOADING_MESSAGE = "처리하고 있어요"
        const val GOOGLE_BUTTON = "Google로 계속하기"
        const val WAIT_MS = 5_000L
    }
}

/** 이 테스트에서 부르지 않는 메서드만 있는 저장소. 불리면 바로 실패시킨다 */
internal inline fun <reified T : Any> unused(): T =
    Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { proxy, method, args ->
        when (method.name) {
            "toString" -> "unused ${T::class.java.simpleName}"
            "hashCode" -> System.identityHashCode(proxy)
            "equals" -> proxy === args?.firstOrNull()
            else -> throw UnsupportedOperationException("테스트에서 쓰지 않는 메서드: ${method.name}")
        }
    } as T
