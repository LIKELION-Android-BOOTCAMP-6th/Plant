package com.a32b.plant.presentation.community.ui

import android.os.SystemClock
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.lifecycle.SavedStateHandle
import androidx.navigation.compose.rememberNavController
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleCallback
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.a32b.plant.domain.community.PostUpdateNotifier
import com.a32b.plant.domain.model.BlockedUser
import com.a32b.plant.domain.model.Comment
import com.a32b.plant.domain.model.CommentUser
import com.a32b.plant.domain.model.Post
import com.a32b.plant.domain.model.PostAuthor
import com.a32b.plant.domain.model.Tag
import com.a32b.plant.domain.model.User
import com.a32b.plant.domain.network.NetworkMonitor
import com.a32b.plant.domain.repository.BlockRepository
import com.a32b.plant.domain.repository.CommunityReportRepository
import com.a32b.plant.domain.repository.CommunityRepository
import com.a32b.plant.domain.repository.UserRepository
import com.a32b.plant.domain.result.Result
import com.a32b.plant.domain.session.SessionExpiredNotifier
import com.a32b.plant.domain.usecase.community.AddCommentUseCase
import com.a32b.plant.domain.usecase.community.BlockUserUseCase
import com.a32b.plant.domain.usecase.community.CreateCommunityReportUseCase
import com.a32b.plant.domain.usecase.community.ObserveBlockedUsersUseCase
import com.a32b.plant.domain.usecase.community.ToggleBookmarkUseCase
import com.a32b.plant.domain.usecase.community.ToggleLikeUseCase
import com.a32b.plant.domain.usecase.session.EnsureCurrentUserUseCase
import com.a32b.plant.presentation.community.viewmodel.CommunityDetailViewModel
import com.a32b.plant.presentation.theme.PlantTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.lang.reflect.Proxy
import kotlin.math.abs

/**
 * 실제 게시글 상세 화면에서 키보드가 열릴 때 화면이 한 번에 올라가고, 사용자의 드래그를 끊지 않는지 확인 (#877)
 *
 * Compose 테스트 시계는 실제 키보드 애니메이션과 맞지 않으므로, 화면을 일반 Activity에 띄우고
 * 프레임마다(onPreDraw) 버튼과 키보드의 위치를 기록해 비교한다. 화면 키보드가 뜨지 않는 기기에서는 건너뛴다.
 */
@RunWith(AndroidJUnit4::class)
class CommentKeyboardScrollTest {

    private class Frame(val timeMs: Long, val imeHeight: Int, val buttonBottom: Float, val windowHeight: Int, val windowPan: Int)

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private lateinit var scenario: ActivityScenario<ComponentActivity>
    private lateinit var content: ViewGroup
    private var density = 1f

    /** 화면(Compose)이 지금 받고 있는 키보드 높이 — 애니메이션 중 값 */
    private var imeHeight: () -> Int = { 0 }

    @After
    fun tearDown() {
        if (::scenario.isInitialized) scenario.close()
    }

    /** 댓글이 적어 입력창이 최상단까지 못 올라가는 경우 — 버그 재현 조건 */
    @Test
    fun writeComment_fewComments_movesOnce() {
        setScreen(commentCount = 1)
        scrollToEnd()
        assertMovesWithKeyboard(openBy = { isTextField() }, button = "등록")
    }

    /** 댓글이 화면을 조금 넘는 경우 — 열기 전에는 최상단까지 못 올라가지만 키보드가 열리면 더 올라갈 수 있음 */
    @Test
    fun writeComment_someComments_movesOnce() {
        setScreen(commentCount = 6)
        assertMovesWithKeyboard(openBy = { isTextField() }, button = "등록")
    }

    @Test
    fun writeComment_manyComments_movesOnce() {
        setScreen(commentCount = 30)
        assertMovesWithKeyboard(openBy = { isTextField() }, button = "등록")
    }

    @Test
    fun editLastComment_movesOnce() {
        setScreen(commentCount = 1, editing = 0)
        scrollToEnd()
        // 첫 번째 입력란은 댓글 작성, 두 번째가 수정
        assertMovesWithKeyboard(openBy = { isTextField() && hasText("댓글0") }, button = "저장")
    }

    @Test
    fun closeKeyboard_movesBackWithKeyboard() {
        setScreen(commentCount = 1)
        scrollToEnd()
        val before = find { hasText("등록") }!!.boundsInWindow.bottom
        val opened = record { tap(find { isTextField() }!!.boundsInWindow) }
        assumeTrue("화면 키보드가 뜨지 않는 기기", opened.last().imeHeight > 100 * density)
        val frames = record { instrumentation.uiAutomation.executeShellCommand("input keyevent 4").close() }
        report("close", frames)
        assertTrue("키보드가 닫히지 않음", frames.last().imeHeight == 0)
        assertSettledWithKeyboard(frames, doneIme = 0)
        assertTrue("닫은 뒤 위치가 다름", abs(frames.last().buttonBottom - before) <= 2 * density)
    }

    @Test
    fun writeComment_dragWhileOpening_keepsDrag() {
        setScreen(commentCount = 30)
        assertKeepsDrag { isTextField() }
    }

    @Test
    fun editComment_dragWhileOpening_keepsDrag() {
        setScreen(commentCount = 30, editing = 0)
        assertKeepsDrag { isTextField() && hasText("댓글0") }
    }

    // ---------- 도우미 ----------

    /**
     * 입력란을 탭하자마자 드래그를 시작해, 키보드가 다 열린 뒤에도 손가락을 떼지 않고 계속 스크롤되는지 확인.
     * 수정란은 줄어든 리스트 영역 밖으로 밀려나면 위치가 갱신되지 않아, 화면에 남아 있는 댓글 작성란의 등록 버튼으로 잰다
     */
    private fun assertKeepsDrag(openBy: SemanticsNode.() -> Boolean) {
        scrollBy(150 * density)
        val field = find(openBy)?.boundsInWindow ?: error("입력란이 화면에 없음")
        val down = SystemClock.uptimeMillis() + 60
        var y = content.rootView.height * 0.2f
        fun drag(distance: Float) = repeat(10) {
            y += distance / 10
            sendTouch(down, SystemClock.uptimeMillis(), MotionEvent.ACTION_MOVE, field.center.x, y)
        }

        tap(field)
        sendTouch(down, down, MotionEvent.ACTION_DOWN, field.center.x, y)
        drag(30 * density)
        val ime = waitUntilImeStops()
        val before = submitButtonBottom()
        drag(50 * density)
        SystemClock.sleep(200)
        val moved = submitButtonBottom() - before
        sendTouch(down, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, field.center.x, y)

        Log.i(TAG, "drag ime=$ime moved=$moved finger=${50 * density}")
        assumeTrue("화면 키보드가 뜨지 않는 기기", ime > 100 * density)
        assertTrue("드래그가 끊김: 손가락 50dp, 화면 ${moved / density}dp", moved > 40 * density)
    }

    private fun submitButtonBottom() = unclippedBounds(find { hasText("등록") } ?: error("버튼이 없음")).bottom

    /** 키보드가 열리고 높이가 [STABLE_MS] 동안 그대로일 때까지 기다린다. 열리지 않으면 [MAX_RECORD_MS] 뒤 0 */
    private fun waitUntilImeStops(): Int {
        val deadline = SystemClock.uptimeMillis() + MAX_RECORD_MS
        var last = 0
        var stableSince = SystemClock.uptimeMillis()
        while (SystemClock.uptimeMillis() < deadline) {
            SystemClock.sleep(50)
            var now = 0
            instrumentation.runOnMainSync { now = imeHeight() }
            if (now != last) stableSince = SystemClock.uptimeMillis()
            last = now
            if (now > 0 && SystemClock.uptimeMillis() - stableSince >= STABLE_MS) break
        }
        return last
    }

    private fun assertMovesWithKeyboard(openBy: SemanticsNode.() -> Boolean, button: String) {
        val field = find(openBy) ?: error("입력란이 화면에 없음")
        val frames = record(button) { tap(field.boundsInWindow) }
        report(button, frames)
        val last = frames.last()
        assumeTrue("화면 키보드가 뜨지 않는 기기", last.imeHeight > 100 * density)

        assertTrue("화면이 움직이지 않음", abs(last.buttonBottom - frames.first().buttonBottom) > 20 * density)
        assertSettledWithKeyboard(frames, doneIme = last.imeHeight)
        assertTrue(
            "버튼이 키보드에 가려짐: 버튼 ${last.buttonBottom}, 키보드 ${last.windowHeight - last.imeHeight}",
            last.buttonBottom <= last.windowHeight - last.imeHeight + 1
        )
    }

    /** 키보드가 다 움직인 뒤(레이아웃 반영용 2프레임 제외)에는 화면이 더 움직이지 않아야 한다 */
    private fun assertSettledWithKeyboard(frames: List<Frame>, doneIme: Int) {
        val done = frames.indexOfFirst { it.imeHeight == doneIme }
        val settled = frames[minOf(done + 2, frames.lastIndex)]
        val late = abs(frames.last().buttonBottom - settled.buttonBottom)
        assertTrue("키보드가 다 움직인 뒤 화면이 ${late / density}dp 더 움직임", late <= 2 * density)
    }

    private fun report(name: String, frames: List<Frame>) {
        val start = frames.first().timeMs
        var prev: Frame? = null
        frames.forEach {
            if (prev?.buttonBottom != it.buttonBottom || prev?.windowPan != it.windowPan || prev?.imeHeight != it.imeHeight) {
                Log.i(TAG, "$name t=${it.timeMs - start} ime=${it.imeHeight} button=${it.buttonBottom} pan=${it.windowPan}")
            }
            prev = it
        }
    }

    /** [action]부터 화면이 멈출 때까지 그려진 프레임마다 위치를 기록한다 */
    private fun record(button: String = "등록", action: () -> Unit): List<Frame> {
        val frames = mutableListOf<Frame>()
        fun capture() {
            val bounds = findOnMain { hasText(button) }?.let { unclippedBounds(it) } ?: return
            frames += Frame(SystemClock.uptimeMillis(), imeHeight(), bounds.bottom, content.rootView.height, windowPan())
        }
        val listener = ViewTreeObserver.OnPreDrawListener { capture(); true }
        instrumentation.runOnMainSync {
            capture()
            content.viewTreeObserver.addOnPreDrawListener(listener)
        }
        action()
        // 키보드 애니메이션 길이는 기기마다 달라(2초를 넘기도 함) 정해진 시간 대신 움직임이 멈출 때까지 기록한다
        val first = frames.first()
        val deadline = SystemClock.uptimeMillis() + MAX_RECORD_MS
        var last = first
        var stableSince = SystemClock.uptimeMillis()
        var settled = false
        while (!settled && SystemClock.uptimeMillis() < deadline) {
            SystemClock.sleep(50)
            var latest = last
            instrumentation.runOnMainSync {
                capture()
                latest = frames.last()
            }
            val now = latest
            if (now.imeHeight != last.imeHeight || now.buttonBottom != last.buttonBottom) {
                stableSince = SystemClock.uptimeMillis()
            }
            last = now
            settled = now.imeHeight != first.imeHeight && SystemClock.uptimeMillis() - stableSince >= STABLE_MS
        }
        instrumentation.runOnMainSync {
            content.viewTreeObserver.removeOnPreDrawListener(listener)
            capture()
        }
        // 키보드가 아예 움직이지 않은 경우는 부르는 쪽에서 판단한다
        assertTrue("${MAX_RECORD_MS}ms 안에 움직임이 멈추지 않음", settled || last.imeHeight == first.imeHeight)
        return frames
    }

    /** 시스템이 포커스된 입력란을 보이게 하려고 창 전체를 밀어 올린 양 (아래 버튼 위치에 이미 포함됨) */
    private fun windowPan() = IntArray(2).also { content.rootView.getLocationInWindow(it) }[1]

    /** 리스트에 잘린 부분까지 포함한 위치 */
    private fun unclippedBounds(node: SemanticsNode) =
        Rect(node.positionInWindow, Size(node.size.width.toFloat(), node.size.height.toFloat()))

    private fun tap(bounds: Rect) {
        val down = SystemClock.uptimeMillis()
        val x = bounds.center.x
        val y = bounds.center.y
        sendTouch(down, down, MotionEvent.ACTION_DOWN, x, y)
        sendTouch(down, down + 50, MotionEvent.ACTION_UP, x, y)
    }

    private fun sendTouch(down: Long, time: Long, action: Int, x: Float, y: Float) {
        val event = MotionEvent.obtain(down, time, action, x, y, 0)
        instrumentation.sendPointerSync(event)
        event.recycle()
    }

    private fun scrollToEnd() = scrollBy(100_000f)

    private fun scrollBy(distance: Float) {
        instrumentation.runOnMainSync {
            findOnMain { config.getOrNull(SemanticsActions.ScrollBy) != null }!!
                .config[SemanticsActions.ScrollBy].action!!.invoke(0f, distance)
        }
        SystemClock.sleep(1_000)
    }

    private fun SemanticsNode.isTextField() = config.getOrNull(SemanticsActions.SetText) != null
    private fun SemanticsNode.hasText(text: String) =
        config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == text } ||
            config.getOrNull(SemanticsProperties.EditableText)?.text == text

    private fun find(condition: SemanticsNode.() -> Boolean): SemanticsNode? {
        var result: SemanticsNode? = null
        instrumentation.runOnMainSync { result = findOnMain(condition) }
        return result
    }

    private fun findOnMain(condition: SemanticsNode.() -> Boolean): SemanticsNode? {
        fun search(node: SemanticsNode): SemanticsNode? =
            if (node.condition()) node else node.children.firstNotNullOfOrNull { search(it) }
        return composeRoot(content)?.semanticsOwner?.unmergedRootSemanticsNode?.let { search(it) }
    }

    private fun composeRoot(view: View): RootForTest? = when (view) {
        is RootForTest -> view
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { composeRoot(view.getChildAt(it)) }
        else -> null
    }

    private fun setScreen(commentCount: Int, editing: Int? = null) {
        val user = MutableStateFlow<User?>(User.create().copy(uid = "me", nickname = "나", profileImg = "1"))
        val comments = List(commentCount) { index ->
            Comment(
                commentId = "c$index", user = CommentUser("me", "나", "1"), content = "댓글$index", activityId = "",
                createdAt = 0L, reportCount = 0, isHidden = false, isPending = false
            )
        }
        val post = Post.createOriginal(
            author = PostAuthor(id = "author", nickname = "작성자", profileImg = "1"),
            title = "제목",
            content = List(14) { "본문 $it" }.joinToString("\n"),
            tag = Tag(id = "tag1", name = "공부")
        ).copy(postId = "post-1", commentCount = commentCount)

        val community = fake<CommunityRepository>(
            "getPostDetail" to Result.Success(post), "getComments" to Result.Success(comments)
        )
        val userRepository = fake<UserRepository>("getCurrentUser" to user)
        val ensureCurrentUser = EnsureCurrentUserUseCase(userRepository, fake<SessionExpiredNotifier>())
        val block = fake<BlockRepository>("observeBlockedUsers" to flowOf(Result.Success(emptyList<BlockedUser>())))

        // 실제 앱(매니페스트의 adjustResize)처럼 창이 만들어질 때부터 적용해야 한다.
        // 나중에 적용하면 시스템이 창 전체를 밀어 올려(adjustPan) 앱에는 없는 움직임이 섞인다
        val monitor = ActivityLifecycleMonitorRegistry.getInstance()
        val setUpWindow = ActivityLifecycleCallback { activity, stage ->
            if (stage == Stage.CREATED && activity is ComponentActivity) {
                activity.window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
                activity.enableEdgeToEdge()
            }
        }
        monitor.addLifecycleCallback(setUpWindow)
        scenario = ActivityScenario.launch(ComponentActivity::class.java)
        monitor.removeLifecycleCallback(setUpWindow)
        scenario.onActivity { activity ->
            val viewModel = CommunityDetailViewModel(
                repository = community,
                addCommentUseCase = AddCommentUseCase(community, ensureCurrentUser),
                toggleLikeUseCase = ToggleLikeUseCase(community, ensureCurrentUser),
                toggleBookmarkUseCase = ToggleBookmarkUseCase(community, ensureCurrentUser),
                createCommunityReportUseCase = CreateCommunityReportUseCase(fake<CommunityReportRepository>(), ensureCurrentUser),
                blockUserUseCase = BlockUserUseCase(block, ensureCurrentUser),
                observeBlockedUsersUseCase = ObserveBlockedUsersUseCase(block, userRepository),
                ensureCurrentUserUseCase = ensureCurrentUser,
                postUpdateNotifier = fake<PostUpdateNotifier>(),
                networkMonitor = fake<NetworkMonitor>("isOnline" to true, "observeIsOnline" to flowOf(true)),
                savedStateHandle = SavedStateHandle(mapOf("postId" to "post-1"))
            )
            if (editing != null) viewModel.startEditComment(comments[editing])
            activity.setContent {
                val ime = WindowInsets.ime
                val localDensity = LocalDensity.current
                SideEffect { imeHeight = { ime.getBottom(localDensity) } }
                PlantTheme(darkTheme = false) { CommunityDetailScreen(rememberNavController(), viewModel) }
            }
            content = activity.findViewById(android.R.id.content)
            density = activity.resources.displayMetrics.density
        }
        SystemClock.sleep(1_500)
    }

    /** [results]에 넣은 함수만 값을 돌려주고 나머지는 호출되면 실패하는 가짜 구현 */
    private inline fun <reified T : Any> fake(vararg results: Pair<String, Any>): T {
        val byName = mapOf(*results)
        return Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ ->
            byName[method.name] ?: error("Unused: ${method.name}")
        } as T
    }

    private companion object {
        const val TAG = "CommentKeyboardScroll"
        const val MAX_RECORD_MS = 10_000L
        const val STABLE_MS = 500L
    }
}
