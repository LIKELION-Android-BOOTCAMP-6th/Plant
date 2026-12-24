package com.a32b.plant.presentation.studyPlanDetail.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.a32b.plant.domain.model.Pot
import com.a32b.plant.domain.model.StudyLog
import com.a32b.plant.domain.model.User
import com.a32b.plant.domain.repository.PotRepository
import com.a32b.plant.domain.repository.StudyLogRepository
import com.a32b.plant.domain.repository.UserRepository
import com.a32b.plant.domain.result.Result
import com.a32b.plant.domain.session.SessionExpiredNotifier
import com.a32b.plant.domain.session.SessionExpiredReason
import com.a32b.plant.domain.usecase.pot.CompleteStudyPlanUseCase
import com.a32b.plant.domain.usecase.pot.DeleteEntirePotUseCase
import com.a32b.plant.domain.usecase.pot.GetPotDetailUseCase
import com.a32b.plant.domain.usecase.pot.RestoreCompletedPotUseCase
import com.a32b.plant.domain.usecase.pot.UpdatePotNameUseCase
import com.a32b.plant.domain.usecase.session.EnsureCurrentUserUseCase
import com.a32b.plant.domain.usecase.studyLog.DeleteStudyLogUseCase
import com.a32b.plant.domain.usecase.studyLog.GetStudyLogsUseCase
import com.a32b.plant.presentation.core.component.unused
import com.a32b.plant.presentation.studyPlanDetail.viewmodel.StudyPlanDetailViewModel
import com.a32b.plant.presentation.studying.session.StudySessionController
import com.a32b.plant.presentation.theme.PlantTheme
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 화분 이름 변경 창의 "취소"·"확인" 버튼 글자가 잘리지 않는지 확인
 *
 * Dialog 안에는 테스트의 LocalDensity가 적용되지 않아, 글꼴 크기는 기기 설정을 따른다.
 * 큰 글꼴은 `adb shell settings put system font_scale 2.0` 뒤 같은 테스트를 실행해 확인한다
 */
@RunWith(AndroidJUnit4::class)
class PotRenameDialogButtonTextTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val userRepository = object : UserRepository by unused() {
        override val currentUser: StateFlow<User?> = MutableStateFlow(User.create().copy(uid = "uid-1", nickname = "나"))
    }
    private val ensureCurrentUser = EnsureCurrentUserUseCase(
        userRepository,
        object : SessionExpiredNotifier {
            override fun notifySessionExpired(reason: SessionExpiredReason) = Unit
        }
    )
    private lateinit var viewModel: StudyPlanDetailViewModel

    @Before
    fun showRenameDialog() {
        val potRepository = object : PotRepository by unused() {
            override suspend fun getUserPotById(uid: String, potId: String): Pot =
                Pot.EMPTY.copy(id = potId, tagName = "영어", name = "내 화분")
        }
        val logRepository = object : StudyLogRepository by unused() {
            override fun getStudyLogs(uid: String, potId: String): Flow<Result<List<StudyLog>>> =
                MutableStateFlow(Result.Success(emptyList()))
        }
        viewModel = StudyPlanDetailViewModel(
            savedStateHandle = SavedStateHandle(mapOf("potId" to "pot-1")),
            getPotDetailUseCase = GetPotDetailUseCase(potRepository),
            getStudyLogsUseCase = GetStudyLogsUseCase(logRepository),
            updatePotNameUseCase = UpdatePotNameUseCase(potRepository, ensureCurrentUser),
            deleteStudyLogUseCase = DeleteStudyLogUseCase(logRepository, ensureCurrentUser),
            deleteEntirePotUseCase = DeleteEntirePotUseCase(potRepository, ensureCurrentUser),
            completeStudyPlanUseCase = CompleteStudyPlanUseCase(potRepository, ensureCurrentUser),
            restoreCompletedPotUseCase = RestoreCompletedPotUseCase(potRepository, ensureCurrentUser),
            ensureCurrentUserUseCase = ensureCurrentUser,
            // 창을 열기만 하므로 쓰지 않는다
            studySessionController = StudySessionController(
                repository = unused(),
                userRepository = userRepository,
                authRepository = unused(),
                ensureCurrentUserUseCase = ensureCurrentUser,
                timer = unused(),
                clock = unused()
            )
        )
        composeRule.setContent {
            PlantTheme(darkTheme = false) { StudyPlanDetailScreen(rememberNavController(), viewModel) }
        }
        composeRule.waitForIdle()
        composeRule.runOnUiThread { viewModel.setEditDialogShown(true) }
        composeRule.waitForIdle()
    }

    @After
    fun tearDown() {
        viewModel.viewModelScope.cancel()
    }

    private fun layoutOf(text: String): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        composeRule.onNode(hasText(text), useUnmergedTree = true).fetchSemanticsNode()
            .config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
        return results.first()
    }

    private fun buttonHeight(text: String): Float {
        val bounds = composeRule.onNode(hasText(text) and hasClickAction()).getUnclippedBoundsInRoot()
        return (bounds.bottom - bounds.top).value
    }

    private val fontScale get() = composeRule.activity.resources.configuration.fontScale

    @Test
    fun buttonTextsAreNotClippedAtDeviceFontScale() {
        listOf("취소", "확인").forEach { text ->
            val layout = layoutOf(text)
            assertEquals("글꼴 $fontScale '$text' 줄 수", 1, layout.lineCount)
            assertFalse("글꼴 $fontScale '$text' 위아래가 잘림", layout.didOverflowHeight)
        }
        assertEquals("글꼴 $fontScale 두 버튼 높이", buttonHeight("취소"), buttonHeight("확인"), 0.5f)
    }

    /** 큰 글꼴 대응 때문에 보통 글꼴에서 버튼이 커지지 않는다 */
    @Test
    fun buttonsKeep36dpHeightAtDefaultFontScale() {
        assumeTrue("글꼴 1.0 이하에서만 확인", fontScale <= 1.0f)
        listOf("취소", "확인").forEach { assertEquals("'$it' 버튼 높이(dp)", 36f, buttonHeight(it), 0.5f) }
    }
}
