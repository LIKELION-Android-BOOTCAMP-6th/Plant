package com.a32b.plant.presentation.core.component

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.a32b.plant.core.navigation.Routes
import com.a32b.plant.di.CurrentUser
import com.a32b.plant.di.UserModel
import com.a32b.plant.domain.model.SaveResult
import com.a32b.plant.domain.model.Tag
import com.a32b.plant.domain.model.TagCategory
import com.a32b.plant.domain.model.User
import com.a32b.plant.domain.repository.PotRepository
import com.a32b.plant.domain.repository.UserRepository
import com.a32b.plant.domain.result.Result
import com.a32b.plant.domain.session.SessionExpiredNotifier
import com.a32b.plant.domain.session.SessionExpiredReason
import com.a32b.plant.domain.type.PotType
import com.a32b.plant.domain.usecase.auth.SignOutUseCase
import com.a32b.plant.domain.usecase.mypage.GetProfileImageLevelListUseCase
import com.a32b.plant.domain.usecase.mypage.ObserveDarkModeUseCase
import com.a32b.plant.domain.usecase.mypage.UpdateProfileUseCase
import com.a32b.plant.domain.usecase.pot.ObserveSelectablePotTypesUseCase
import com.a32b.plant.domain.usecase.session.EnsureCurrentUserUseCase
import com.a32b.plant.domain.usecase.shop.PurchaseShopProductUseCase
import com.a32b.plant.presentation.mypage.ui.MyPageScreen
import com.a32b.plant.presentation.mypage.viewmodel.MyPageViewModel
import com.a32b.plant.presentation.pot.ui.NewBornTreeScreen
import com.a32b.plant.presentation.pot.viewmodel.NewBornTreeViewModel
import com.a32b.plant.presentation.shop.ui.ShopScreen
import com.a32b.plant.presentation.shop.viewmodel.ShopViewModel
import com.a32b.plant.presentation.studying.session.StudySessionController
import com.a32b.plant.presentation.theme.PlantTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 화면이 다시 만들어질 때의 입력값과 화면 닫기 (#613)
 *
 * 상점 수량 창·프로필 창
 * - 회전: ViewModel이 남아 창이 열려 있고, 입력값도 그대로다
 * - 앱 종료 뒤 복원: ViewModel이 새로 만들어져 창이 닫혀 있다. 저장된 입력값이 다음에 여는 창에 나오면 안 된다
 *
 * 새 화분 만들기: 저장하는 동안 회전해도 저장이 끝나면 화면이 닫힌다
 */
@RunWith(AndroidJUnit4::class)
class InputRestorationTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val restorationTester = StateRestorationTester(composeRule)
    private val viewModels = mutableListOf<ViewModel>()

    @After
    fun tearDown() {
        viewModels.forEach { it.viewModelScope.cancel() }
        CurrentUser.clear()
    }

    @Test
    fun shopQuantity_survivesRotation() {
        val viewModel = shopViewModel()
        setContent { ShopScreen(rememberNavController(), viewModel) }
        openMaterialDialog("물")
        clickButton("+")

        restorationTester.emulateSavedInstanceStateRestore()

        composeRule.onNodeWithText("2개").assertIsDisplayed()
    }

    @Test
    fun shopQuantity_startsFromOneAfterProcessDeath() {
        var viewModel = shopViewModel()
        setContent { ShopScreen(rememberNavController(), viewModel) }
        openMaterialDialog("물")
        clickButton("+")

        viewModel = shopViewModel()
        restorationTester.emulateSavedInstanceStateRestore()
        openMaterialDialog("비료")

        composeRule.onNodeWithText("1개").assertIsDisplayed()
    }

    @Test
    fun profileInput_survivesRotation() {
        val viewModel = myPageViewModel()
        setContent { MyPageScreen(rememberNavController(), viewModel) }
        openProfileDialog(viewModel)
        nicknameField().performTextReplacement("바꾸는중")

        restorationTester.emulateSavedInstanceStateRestore()

        nicknameField().assertTextContains("바꾸는중")
    }

    @Test
    fun profileInput_startsFromCurrentProfileAfterProcessDeath() {
        var viewModel = myPageViewModel()
        setContent { MyPageScreen(rememberNavController(), viewModel) }
        openProfileDialog(viewModel)
        nicknameField().performTextReplacement("바꾸는중")

        viewModel = myPageViewModel()
        restorationTester.emulateSavedInstanceStateRestore()
        openProfileDialog(viewModel)

        nicknameField().assertTextContains(NICKNAME)
    }

    // 저장이 끝났을 때 회전 전 navController가 아니라 지금 화면을 닫아야, 남은 입력값으로 한 번 더 만들지 않는다
    @Test
    fun newPot_closesWhenSavedAfterRotation() {
        CurrentUser.set(UserModel(uid = UID))
        val gate = CompletableDeferred<Unit>()
        var saveCount = 0
        val potRepository = object : PotRepository by unused() {
            override suspend fun addPot(uid: String, tag: Tag, name: String, potType: PotType): Result<SaveResult> {
                saveCount++
                gate.await()
                return Result.Success(SaveResult.Saved)
            }
        }
        val viewModel = NewBornTreeViewModel(SavedStateHandle(), potRepository, ObserveSelectablePotTypesUseCase(userRepository))
            .also { viewModels += it }
        lateinit var navController: NavHostController
        setContent {
            navController = rememberNavController()
            NavHost(navController, startDestination = Routes.PotList) {
                composable<Routes.PotList> { Text(LIST) }
                composable<Routes.NewBornTree> { NewBornTreeScreen(navController, viewModel) }
            }
        }
        composeRule.runOnUiThread { navController.navigate(Routes.NewBornTree) }
        composeRule.waitForIdle()
        composeRule.onNode(hasText(TagCategory.ALL.first().name)).performClick()
        composeRule.onNode(hasSetTextAction()).performTextInput("화분")
        clickButton("완료")

        restorationTester.emulateSavedInstanceStateRestore()
        composeRule.onNode(hasSetTextAction()).assertTextContains("화분")
        composeRule.runOnUiThread { gate.complete(Unit) }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(LIST).assertIsDisplayed()
        composeRule.onNode(hasSetTextAction()).assertDoesNotExist()
        assertEquals(1, saveCount)
    }

    private fun setContent(content: @Composable () -> Unit) {
        restorationTester.setContent { PlantTheme(darkTheme = false) { content() } }
        composeRule.waitForIdle()
    }

    private fun openMaterialDialog(name: String) {
        composeRule.onNode(hasContentDescription("$name 사기", substring = true)).performClick()
        composeRule.onNodeWithText("$name 사기").assertIsDisplayed()
    }

    private fun openProfileDialog(viewModel: MyPageViewModel) {
        composeRule.runOnUiThread { viewModel.openProfileDialog() }
        composeRule.waitForIdle()
    }

    private fun nicknameField() = composeRule.onNode(hasSetTextAction())

    private fun clickButton(text: String) {
        composeRule.onNode(hasText(text) and hasClickAction()).assertIsEnabled().performClick()
        composeRule.waitForIdle()
    }

    private fun shopViewModel() = ShopViewModel(
        userRepository = userRepository,
        shopRepository = unused(),
        purchaseShopProductUseCase = PurchaseShopProductUseCase(unused(), ensureCurrentUser),
        ensureCurrentUserUseCase = ensureCurrentUser
    ).also { viewModels += it }

    private fun myPageViewModel() = MyPageViewModel(
        ensureCurrentUserUseCase = ensureCurrentUser,
        getProfileImageLevelListUseCase = GetProfileImageLevelListUseCase(ensureCurrentUser),
        signOutUseCase = SignOutUseCase(unused(), userRepository),
        userRepository = userRepository,
        updateProfileUseCase = UpdateProfileUseCase(userRepository, ensureCurrentUser),
        observeDarkModeUseCase = ObserveDarkModeUseCase(userRepository),
        studySessionController = StudySessionController(
            repository = unused(),
            userRepository = userRepository,
            authRepository = unused(),
            ensureCurrentUserUseCase = ensureCurrentUser,
            timer = unused(),
            clock = unused()
        )
    ).also { viewModels += it }

    private val userRepository = object : UserRepository by unused() {
        override val currentUser: StateFlow<User?> =
            MutableStateFlow(User.create().copy(uid = UID, nickname = NICKNAME, gold = 100_000))

        override fun observeDarkMode(): Flow<Boolean> = flow {
            emit(false)
            awaitCancellation()
        }
    }
    private val ensureCurrentUser = EnsureCurrentUserUseCase(
        userRepository,
        object : SessionExpiredNotifier {
            override fun notifySessionExpired(reason: SessionExpiredReason) = Unit
        }
    )

    private companion object {
        const val UID = "uid-1"
        const val NICKNAME = "새싹"
        const val LIST = "화분 목록"
    }
}
