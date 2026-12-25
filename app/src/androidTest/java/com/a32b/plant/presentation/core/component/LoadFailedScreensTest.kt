package com.a32b.plant.presentation.core.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.viewModelScope
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.a32b.plant.domain.error.AppError
import com.a32b.plant.domain.model.BlockedUser
import com.a32b.plant.domain.model.Pot
import com.a32b.plant.domain.model.User
import com.a32b.plant.domain.repository.BlockRepository
import com.a32b.plant.domain.repository.UserRepository
import com.a32b.plant.domain.result.Result
import com.a32b.plant.domain.usecase.community.ObserveBlockedUsersUseCase
import com.a32b.plant.domain.usecase.community.UnblockUserUseCase
import com.a32b.plant.domain.usecase.session.EnsureCurrentUserUseCase
import com.a32b.plant.presentation.home.ui.MainPlantCard
import com.a32b.plant.presentation.mypage.ui.BlockedUsersScreen
import com.a32b.plant.presentation.mypage.viewmodel.BlockedUsersViewModel
import com.a32b.plant.presentation.theme.PlantTheme
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 불러오기 실패가 빈 목록·화분 없음과 다르게 보이고, 화면에서 다시 시도할 수 있는지 확인한다 (#873) */
@RunWith(AndroidJUnit4::class)
class LoadFailedScreensTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun blockedUsersScreen_showsFailure_andRetryLoadsList() {
        var fails = true
        val userRepository = object : UserRepository by unused() {
            override val currentUser = MutableStateFlow<User?>(User.create().copy(uid = "uid-1"))
        }
        val blockRepository = object : BlockRepository by unused() {
            override fun observeBlockedUsers(uid: String): Flow<Result<List<BlockedUser>>> =
                if (fails) flowOf(Result.Failure(AppError.Permission()))
                else MutableStateFlow(Result.Success(listOf(BlockedUser.create("u1", "첫째", "0"))))
        }
        val viewModel = BlockedUsersViewModel(
            ObserveBlockedUsersUseCase(blockRepository, userRepository),
            UnblockUserUseCase(blockRepository, EnsureCurrentUserUseCase(userRepository, unused()))
        )
        composeRule.setContent { PlantTheme(darkTheme = false) { BlockedUsersScreen(rememberNavController(), viewModel) } }

        composeRule.onNodeWithText("차단 목록을 불러오지 못했어요.").assertExists()
        composeRule.onNodeWithText("차단한 사용자가 없어요").assertDoesNotExist()

        fails = false
        composeRule.onNodeWithText("다시 시도").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("첫째").assertExists()
        composeRule.onNodeWithText("차단 목록을 불러오지 못했어요.").assertDoesNotExist()
        viewModel.viewModelScope.cancel()
    }

    @Test
    fun homeCard_showsFailureInsteadOfNoPot_andRetryButton() {
        var clicks = 0
        composeRule.setContent {
            PlantTheme(darkTheme = false) {
                Box(Modifier.height(IntrinsicSize.Min)) {
                    MainPlantCard(
                        displayPot = Pot.EMPTY,
                        hasNoPot = true,
                        isPotLoadFailed = true,
                        todayStudyTime = null,
                        levelUpProgress = 0f,
                        levelUpProgressText = "",
                        levelUpReady = false,
                        isLoading = false,
                        onStartClick = {},
                        onLevelUpClick = {},
                        onChangeOrMakeClick = { clicks++ },
                        onRecordClick = {}
                    )
                }
            }
        }

        composeRule.onNodeWithText("화분을 불러오지 못했어요").assertExists()
        composeRule.onNodeWithText("공부 화분이 없어요").assertDoesNotExist()
        composeRule.onNodeWithText("화분 생성").assertDoesNotExist()
        composeRule.onNodeWithText("공부 시작").assertIsNotEnabled()
        composeRule.onNodeWithText("다시 시도").assertHasClickAction().performClick()
        assertEquals(1, clicks)
    }
}
