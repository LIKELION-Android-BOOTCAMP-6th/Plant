package com.a32b.plant.presentation.core.component

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.a32b.plant.di.CurrentUser
import com.a32b.plant.di.UserModel
import com.a32b.plant.domain.error.AppError
import com.a32b.plant.domain.model.SaveResult
import com.a32b.plant.domain.model.StudyingSession
import com.a32b.plant.domain.model.Tag
import com.a32b.plant.domain.model.TagCategory
import com.a32b.plant.domain.model.User
import com.a32b.plant.domain.repository.AuthRepository
import com.a32b.plant.domain.repository.PotRepository
import com.a32b.plant.domain.repository.UserRepository
import com.a32b.plant.domain.result.Result
import com.a32b.plant.domain.type.PotType
import com.a32b.plant.domain.type.StudyingSessionStatus
import com.a32b.plant.domain.usecase.auth.ResolveUserSessionUseCase
import com.a32b.plant.domain.usecase.auth.SetNicknameUseCase
import com.a32b.plant.domain.usecase.auth.SignInWithGoogleUseCase
import com.a32b.plant.domain.usecase.auth.SignOutUseCase
import com.a32b.plant.domain.usecase.pot.ObserveSelectablePotTypesUseCase
import com.a32b.plant.presentation.auth.ui.SignInScreen
import com.a32b.plant.presentation.auth.viewmodel.SignInViewModel
import com.a32b.plant.presentation.home.ui.RecoveryDialog
import com.a32b.plant.presentation.pot.ui.NewBornTreeScreen
import com.a32b.plant.presentation.pot.viewmodel.NewBornTreeViewModel
import com.a32b.plant.presentation.theme.PlantTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 로딩 덮개([LoadingBox])를 쓰지 않는 처리 중 스피너 4곳의 TalkBack 진행 안내 (#1001, #1025)
 *
 * 실제로 소리 내어 읽는지는 볼 수 없어, TalkBack이 읽는 데 쓰는 정보를 확인한다.
 * - 처리 중에만 진행 안내(문구 + liveRegion)가 있다
 * - 안내가 버튼 안에 있지 않고, 버튼은 처리 중에도 이름이 남는다
 */
@RunWith(AndroidJUnit4::class)
class ProcessingSpinnerAnnounceTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val gate = CompletableDeferred<Unit>()
    private var createdViewModel: ViewModel? = null

    @After
    fun tearDown() {
        gate.complete(Unit)
        createdViewModel?.viewModelScope?.cancel()
        CurrentUser.clear()
    }

    @Test
    fun googleSignInButton() {
        val authRepository = unused<AuthRepository>()
        val userRepository = unused<UserRepository>()
        val viewModel = SignInViewModel(
            SignInWithGoogleUseCase(authRepository, ResolveUserSessionUseCase(userRepository)),
            SetNicknameUseCase(userRepository),
            SignOutUseCase(authRepository, userRepository)
        ).also { createdViewModel = it }
        setThemedContent { SignInScreen(rememberNavController(), viewModel) }

        // 실제로 누르면 계정 선택 창이 뜨므로, 누른 뒤 상태(로그인 중)와 취소·실패 뒤 상태를 ViewModel로 만든다
        assertAnnouncedOutsideButton("Google로 계속하기", finish = { viewModel.cancelGoogleSignIn() }) {
            composeRule.runOnUiThread { viewModel.tryStartGoogleSignIn() }
        }
    }

    @Test
    fun nicknameDialog() {
        val userRepository = object : UserRepository by unused() {
            override val currentUser: StateFlow<User?> = MutableStateFlow(null)
            override suspend fun getUser(uid: String): Result<User?> =
                Result.Success(User.create().copy(uid = uid, isFirstLogin = true))

            override suspend fun updateSessionToken(uid: String, token: String?): Result<Unit> = Result.Success(Unit)
            override fun startUserSession(user: User) = Unit
            override suspend fun completeFirstLogin(uid: String, nickname: String): Result<String> {
                gate.await()
                return Result.Failure(AppError.Network())
            }
        }
        val authRepository = object : AuthRepository by unused() {
            override suspend fun signInWithGoogle(idToken: String): Result<String> = Result.Success(UID)
        }
        val viewModel = SignInViewModel(
            SignInWithGoogleUseCase(authRepository, ResolveUserSessionUseCase(userRepository)),
            SetNicknameUseCase(userRepository),
            SignOutUseCase(authRepository, userRepository)
        ).also { createdViewModel = it }
        setThemedContent { SignInScreen(rememberNavController(), viewModel) }
        composeRule.runOnUiThread {
            viewModel.tryStartGoogleSignIn()
            viewModel.handleGoogleSignIn("token")
            viewModel.onNicknameChange("새싹")
            viewModel.onAllConsentChange(true)
        }
        composeRule.waitForIdle()

        assertAnnouncedOutsideButton("설정 완료") { button(it).performClick() }
    }

    @Test
    fun newBornTreeScreen() {
        CurrentUser.set(UserModel(uid = UID))
        val userRepository = object : UserRepository by unused() {
            override val currentUser: StateFlow<User?> = MutableStateFlow(User.create().copy(uid = UID))
        }
        val potRepository = object : PotRepository by unused() {
            override suspend fun addPot(uid: String, tag: Tag, name: String, potType: PotType): Result<SaveResult> {
                gate.await()
                return Result.Failure(AppError.Network())
            }
        }
        val viewModel = NewBornTreeViewModel(SavedStateHandle(), potRepository, ObserveSelectablePotTypesUseCase(userRepository))
            .also { createdViewModel = it }
        setThemedContent { NewBornTreeScreen(rememberNavController(), viewModel) }
        composeRule.onNode(hasText(TagCategory.ALL.first().name)).performClick()
        composeRule.onNode(hasSetTextAction()).performTextInput("화분")
        composeRule.waitForIdle()

        assertAnnouncedOutsideButton("완료") { button(it).performClick() }
    }

    @Test
    fun recoveryDialog() {
        var isLoading by mutableStateOf(false)
        val session = StudyingSession(
            userId = UID, tag = "영어", title = "내 화분", potId = "p1", time = 3_600, log = emptyList(),
            startedAt = 1L, isPaused = false, status = StudyingSessionStatus.STUDYING, sessionId = "s1",
            completed = emptyList(), tagId = "", level = "", potType = ""
        )
        setThemedContent {
            RecoveryDialog(session, isTooOldToSave = false, isLoading = isLoading, onRecover = { isLoading = true }, onDiscard = {})
        }

        assertAnnouncedOutsideButton("저장", finish = { isLoading = false }) { button(it).performClick() }
    }

    /** [start]로 처리를 시작하고 [finish]로 끝내며, 진행 안내와 [buttonName] 버튼의 상태를 확인한다 */
    private fun assertAnnouncedOutsideButton(
        buttonName: String,
        finish: () -> Unit = { gate.complete(Unit) },
        start: (String) -> Unit
    ) {
        button(buttonName).assertIsEnabled()
        composeRule.onAllNodes(hasContentDescription(MESSAGE)).assertCountEquals(0)

        start(buttonName)
        composeRule.waitForIdle()
        button(buttonName).assertIsNotEnabled()
        // 스피너는 버튼 안에 있어도 별도 노드로 남으므로, 버튼의 자손인지로 확인한다
        composeRule.onAllNodes(hasContentDescription(MESSAGE) and hasAnyAncestor(hasClickAction())).assertCountEquals(0)
        composeRule.onAllNodes(hasContentDescription(MESSAGE) and isPoliteLiveRegion).assertCountEquals(1)

        composeRule.runOnUiThread(finish)
        composeRule.waitUntil(WAIT_MS) {
            composeRule.onAllNodes(hasContentDescription(MESSAGE)).fetchSemanticsNodes().isEmpty()
        }
        button(buttonName).assertIsEnabled()
    }

    private fun button(name: String) = composeRule.onNode(hasText(name) and hasClickAction())

    private val isPoliteLiveRegion =
        SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)

    private fun setThemedContent(content: @Composable () -> Unit) {
        composeRule.setContent { PlantTheme(darkTheme = false) { content() } }
        composeRule.waitForIdle()
    }

    private companion object {
        const val MESSAGE = "처리하고 있어요"
        const val UID = "uid-1"
        const val WAIT_MS = 5_000L
    }
}
