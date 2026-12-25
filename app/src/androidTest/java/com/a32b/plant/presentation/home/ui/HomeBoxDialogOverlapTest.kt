package com.a32b.plant.presentation.home.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.viewModelScope
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.a32b.plant.core.util.DeviceClock
import com.a32b.plant.core.util.KST_ZONE_ID
import com.a32b.plant.core.util.ServerDateTracker
import com.a32b.plant.domain.model.DailyCheckThisMonth
import com.a32b.plant.domain.model.Item
import com.a32b.plant.domain.model.StudyLogRef
import com.a32b.plant.domain.model.StudyReward
import com.a32b.plant.domain.model.StudyingSession
import com.a32b.plant.domain.model.UnseenStudyReward
import com.a32b.plant.domain.model.User
import com.a32b.plant.domain.network.NetworkMonitor
import com.a32b.plant.domain.repository.ItemRepository
import com.a32b.plant.domain.repository.PotRepository
import com.a32b.plant.domain.repository.StudyingRepository
import com.a32b.plant.domain.repository.UserRepository
import com.a32b.plant.domain.result.Result
import com.a32b.plant.domain.session.SessionExpiredNotifier
import com.a32b.plant.domain.session.SessionExpiredReason
import com.a32b.plant.domain.type.ItemType
import com.a32b.plant.domain.type.StudyingSessionStatus
import com.a32b.plant.domain.usecase.item.OpenBonusBoxUseCase
import com.a32b.plant.domain.usecase.pot.CheckLevelUpConditionUseCase
import com.a32b.plant.domain.usecase.pot.GetActivePotUseCase
import com.a32b.plant.domain.usecase.pot.GetPotListUseCase
import com.a32b.plant.domain.usecase.pot.GetTodayTotalStudyTimeUseCase
import com.a32b.plant.domain.usecase.pot.LevelUpPotUseCase
import com.a32b.plant.domain.usecase.session.EnsureCurrentUserUseCase
import com.a32b.plant.domain.usecase.studying.FinishStudyingUseCase
import com.a32b.plant.domain.usecase.studying.GetRecoverySessionUseCase
import com.a32b.plant.domain.usecase.studying.RecoverStudySessionUseCase
import com.a32b.plant.presentation.core.component.unused
import com.a32b.plant.presentation.home.viewmodel.HomeViewModel
import com.a32b.plant.presentation.studying.session.StudySessionController
import com.a32b.plant.presentation.studying.session.StudyingTimerLauncher
import com.a32b.plant.presentation.theme.PlantTheme
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/**
 * 앱이 종료됐다가 복원된 박스 창이 홈의 다른 창과 겹치지 않는지 확인한다 (#613)
 * 앱 종료는 화면 상태를 저장·복원하면서 ViewModel을 새로 만들어 흉내 낸다
 */
@RunWith(AndroidJUnit4::class)
class HomeBoxDialogOverlapTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val restorationTester = StateRestorationTester(composeRule)
    private val viewModels = mutableListOf<HomeViewModel>()
    private val unseenRewards = MutableStateFlow<List<UnseenStudyReward>>(emptyList())
    private var backup: StudyingSession? = null
    private lateinit var viewModel: HomeViewModel

    @After
    fun tearDown() = viewModels.forEach { it.viewModelScope.cancel() }

    @Test
    fun openDialog_waitsForAttendanceDialogAfterProcessDeath() {
        openBoxDialogWithTwoBoxes()

        restartProcess(isAttendedToday = false)

        composeRule.onNodeWithText("출석하기").assertIsDisplayed()
        composeRule.onNodeWithText(BOX_TITLE).assertDoesNotExist()

        composeRule.runOnUiThread { viewModel.closeAttendanceDialog() }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(BOX_TITLE).assertIsDisplayed()
        composeRule.onNodeWithText("2개").assertIsDisplayed()
    }

    @Test
    fun openDialog_waitsForRecoveryDialogAfterProcessDeath() {
        openBoxDialogWithTwoBoxes()

        backup = StudyingSession(
            userId = UID, tag = "영어", title = "내 화분", potId = "p1", time = 3_600, log = emptyList(),
            startedAt = System.currentTimeMillis(), isPaused = false, status = StudyingSessionStatus.STUDYING, sessionId = "s1",
            completed = emptyList(), tagId = "", level = "", potType = ""
        )
        restartProcess(isAttendedToday = true)

        composeRule.onNodeWithText("폐기").assertIsDisplayed()
        composeRule.onNodeWithText(BOX_TITLE).assertDoesNotExist()
    }

    @Test
    fun studyReward_waitsForOpenDialog() {
        openBoxDialogWithTwoBoxes()

        unseenRewards.value = listOf(
            UnseenStudyReward(StudyLogRef(potId = "p1", logId = "s1"), StudyReward(listOf(ItemType.WATER), boxCount = 0))
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithText(REWARD_TITLE).assertDoesNotExist()

        composeRule.onNode(hasText("취소") and hasClickAction()).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(BOX_TITLE).assertDoesNotExist()
        composeRule.onNodeWithText(REWARD_TITLE).assertIsDisplayed()
    }

    private fun openBoxDialogWithTwoBoxes() {
        viewModel = createViewModel(isAttendedToday = true)
        restorationTester.setContent {
            PlantTheme(darkTheme = false) { HomeScreen(rememberNavController(), isSplashFinished = true, viewModel) }
        }
        composeRule.waitForIdle()
        composeRule.runOnUiThread { viewModel.onBonusBoxClick() }
        composeRule.waitForIdle()
        composeRule.onNode(hasText("+") and hasClickAction()).performClick()
        composeRule.onNodeWithText("2개").assertIsDisplayed()
    }

    private fun restartProcess(isAttendedToday: Boolean) {
        viewModel = createViewModel(isAttendedToday)
        // 보통은 홈 로딩과 창 판단이 끝난 뒤에 스플래시가 끝나므로, 화면을 복원하기 전에 판단을 마친다
        composeRule.runOnUiThread { viewModel.onHomeResumed() }
        composeRule.waitForIdle()
        restorationTester.emulateSavedInstanceStateRestore()
    }

    private fun createViewModel(isAttendedToday: Boolean): HomeViewModel {
        val monthCheck = DailyCheckThisMonth(
            count = 1,
            lastCheckedAt = null,
            lastCheckedDate = LocalDate.now(KST_ZONE_ID).let { if (isAttendedToday) it else it.minusDays(1) }.toString()
        )
        val userRepository = object : UserRepository by unused() {
            override val currentUser: StateFlow<User?> = MutableStateFlow(
                User.create().copy(uid = UID, nickname = "새싹", monthCheck = monthCheck, item = Item(0, 0, 0, 0, 0, box = 3))
            )
            // 출석 창이 자동으로 열리면 보내는 준비 요청 (#1027)
            override suspend fun warmUpAttendance(): Result<Unit> = Result.Success(Unit)
        }
        val ensureCurrentUser = EnsureCurrentUserUseCase(
            userRepository,
            object : SessionExpiredNotifier {
                override fun notifySessionExpired(reason: SessionExpiredReason) = Unit
            }
        )
        val studyingRepository = object : StudyingRepository by unused() {
            override fun observeUnseenStudyRewards(uid: String): Flow<List<UnseenStudyReward>> = unseenRewards
            override suspend fun readLocalSession(): Result<StudyingSession?> = Result.Success(backup)
        }
        // 화분 조회가 실패해도 홈은 열리므로 화분은 만들지 않는다
        val potRepository = unused<PotRepository>()
        val clock = object : DeviceClock {
            override fun wallClockMs() = System.currentTimeMillis()
            override fun elapsedMs() = 0L
        }
        val timer = object : StudyingTimerLauncher by unused() {
            override fun cancelTimeLimit() = Unit
        }
        return HomeViewModel(
            getActivePotUseCase = GetActivePotUseCase(),
            getPotListUseCase = GetPotListUseCase(potRepository),
            userRepository = userRepository,
            ensureCurrentUserUseCase = ensureCurrentUser,
            getTodayTotalStudyTimeUseCase = GetTodayTotalStudyTimeUseCase(potRepository),
            studyingRepository = studyingRepository,
            getRecoverySessionUseCase = GetRecoverySessionUseCase(studyingRepository, ensureCurrentUser),
            recoverStudySessionUseCase = RecoverStudySessionUseCase(
                FinishStudyingUseCase(studyingRepository, ensureCurrentUser), studyingRepository
            ),
            openBonusBoxUseCase = OpenBonusBoxUseCase(unused<ItemRepository>(), ensureCurrentUser),
            checkLevelUpConditionUseCase = CheckLevelUpConditionUseCase(),
            levelUpPotUseCase = LevelUpPotUseCase(potRepository, ensureCurrentUser),
            studySessionController = StudySessionController(
                studyingRepository, userRepository, unused(), ensureCurrentUser, timer, clock
            ),
            networkMonitor = object : NetworkMonitor {
                override fun isOnline() = true
                override fun observeIsOnline() = flowOf(true)
            },
            serverDateTracker = ServerDateTracker(clock),
            appCheckTokenPrefetcher = {},
            deviceClock = clock
        ).also { viewModels += it }
    }

    private companion object {
        const val UID = "uid-1"
        const val BOX_TITLE = "보너스 박스 개봉"
        const val REWARD_TITLE = "학습 보상이 도착했어요!"
    }
}
