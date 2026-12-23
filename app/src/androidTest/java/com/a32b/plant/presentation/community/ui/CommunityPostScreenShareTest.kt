package com.a32b.plant.presentation.community.ui

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.SavedStateHandle
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.a32b.plant.domain.community.PostUpdateNotifier
import com.a32b.plant.domain.model.Pot
import com.a32b.plant.domain.model.StudyLog
import com.a32b.plant.domain.model.User
import com.a32b.plant.domain.network.NetworkMonitor
import com.a32b.plant.domain.repository.CommunityRepository
import com.a32b.plant.domain.repository.PotRepository
import com.a32b.plant.domain.repository.StudyLogRepository
import com.a32b.plant.domain.repository.UserRepository
import com.a32b.plant.domain.result.Result
import com.a32b.plant.domain.service.PostCooldownManager
import com.a32b.plant.domain.session.SessionExpiredNotifier
import com.a32b.plant.domain.usecase.community.CreatePostUseCase
import com.a32b.plant.domain.usecase.pot.GetPotListUseCase
import com.a32b.plant.domain.usecase.session.EnsureCurrentUserUseCase
import com.a32b.plant.domain.usecase.studyLog.GetSelectedStudyLogUseCase
import com.a32b.plant.domain.usecase.studyLog.GetStudyLogsUseCase
import com.a32b.plant.presentation.community.viewmodel.CommunityPostViewModel
import com.a32b.plant.presentation.theme.PlantTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.lang.reflect.Proxy

/**
 * 실제 글쓰기 화면에서 공부 기록을 불러오고 뗄 때 입력란에 옮긴 글이 보이는지 확인 (#894)
 * 입력란(PostInputField)은 처음 값만 읽으므로, 상태만 바뀌고 화면은 그대로인 문제는 ViewModel 테스트로 잡히지 않는다
 */
@RunWith(AndroidJUnit4::class)
class CommunityPostScreenShareTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun loadThenRemove_movesTextBetweenFields() {
        setScreen()
        input(TITLE_HINT, "")
        scrollTo("본문")
        input("나누고 싶은 이야기", "쓰던 본문")

        scrollTo("공부 기록 불러오기")
        composeRule.onNodeWithText("공부 기록 불러오기").performClick()
        composeRule.onNodeWithText(POT_NAME).performClick()
        composeRule.onNodeWithText("기록 하나").performClick()
        composeRule.onNodeWithText("1개 불러오기").performClick()
        composeRule.waitForIdle()

        scrollTo("제목")
        composeRule.onNode(hasSetTextAction() and hasText(POT_NAME)).assertIsDisplayed()
        composeRule.onNodeWithText("어학, 공유").assertExists()
        scrollTo("추가 내용")
        composeRule.onNode(hasSetTextAction() and hasText("쓰던 본문")).assertExists()

        scrollTo("공유 기록")
        composeRule.onNodeWithText("불러오기 취소").performClick()
        composeRule.waitForIdle()
        scrollTo("본문")
        composeRule.onNode(hasSetTextAction() and hasText("쓰던 본문")).assertExists()
        composeRule.onNodeWithText("추가 내용").assertDoesNotExist()
    }

    /** 화분 상세에서 오면 기록 선택부터. 뒤로가기는 시트만 닫고, 한 번 더 누르면 기존처럼 태그 목록 → 종료 확인 창 */
    @Test
    fun fromPotDetail_backClosesOnlySheet() {
        setScreen("potId" to "pot1")
        composeRule.onNodeWithText("기록 하나").assertIsDisplayed()

        pressBack()
        composeRule.onNodeWithText("기록 하나").assertDoesNotExist()
        composeRule.onNodeWithText("게시글 작성을 종료할까요?").assertDoesNotExist()
        composeRule.onNodeWithText("글쓰기").assertIsDisplayed()
        composeRule.onNodeWithText("추가 내용").assertDoesNotExist()

        pressBack() // 새 글이라 펼쳐져 있던 태그 목록 접기
        pressBack()
        composeRule.onNodeWithText("게시글 작성을 종료할까요?").assertIsDisplayed()
    }

    private fun input(hint: String, text: String) {
        val field = composeRule.onNode(hasSetTextAction() and hasText(hint, substring = true))
        field.assertExists()
        if (text.isNotEmpty()) field.performTextInput(text)
        composeRule.waitForIdle()
    }

    private fun scrollTo(text: String) {
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(text))
        composeRule.waitForIdle()
    }

    private fun pressBack() {
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
    }

    private fun setScreen(vararg args: Pair<String, Any?>) {
        val pot = Pot.EMPTY.copy(id = "pot1", name = POT_NAME, tagId = "category_language", tagName = "어학")
        val log = StudyLog.write("기록 하나", listOf("단어 외우기"), listOf(true), 60_000L, 0L).copy(id = "log1")
        val user = MutableStateFlow<User?>(User.create().copy(uid = "me", nickname = "나", profileImg = "1"))

        val community = fake<CommunityRepository>()
        val ensureCurrentUser = EnsureCurrentUserUseCase(fake<UserRepository>("getCurrentUser" to user), fake<SessionExpiredNotifier>())
        val logs = fake<StudyLogRepository>("getStudyLogs" to flowOf(Result.Success(listOf(log))))
        val viewModel = CommunityPostViewModel(
            repository = community,
            createPostUseCase = CreatePostUseCase(community, ensureCurrentUser),
            postCooldownManager = PostCooldownManager(),
            ensureCurrentUserUseCase = ensureCurrentUser,
            getPotListUseCase = GetPotListUseCase(fake<PotRepository>("getPots" to flowOf(Result.Success(listOf(pot))))),
            getStudyLogsUseCase = GetStudyLogsUseCase(logs),
            getSelectedStudyLogUseCase = GetSelectedStudyLogUseCase(logs),
            postUpdateNotifier = fake<PostUpdateNotifier>(),
            networkMonitor = fake<NetworkMonitor>("isOnline" to true, "observeIsOnline" to flowOf(true)),
            savedStateHandle = SavedStateHandle(mapOf(*args))
        )
        composeRule.setContent {
            PlantTheme(darkTheme = false) { CommunityPostScreen(rememberNavController(), viewModel) }
        }
        composeRule.waitForIdle()
    }

    /** [results]에 넣은 함수만 값을 돌려주고 나머지는 호출되면 실패하는 가짜 구현 */
    private inline fun <reified T : Any> fake(vararg results: Pair<String, Any>): T {
        val byName = mapOf(*results)
        return Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ ->
            byName[method.name] ?: error("Unused: ${method.name}")
        } as T
    }

    private companion object {
        const val POT_NAME = "토익 화분"
        const val TITLE_HINT = "제목을 입력하세요"
    }
}
