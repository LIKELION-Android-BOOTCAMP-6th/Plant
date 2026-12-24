package com.a32b.plant.core.navigation

import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.a32b.plant.presentation.core.component.BOTTOM_BAR_LABELS
import com.a32b.plant.presentation.core.component.BottomBar
import com.a32b.plant.presentation.core.component.BottomBarScaffold
import com.a32b.plant.presentation.core.component.BottomBarState
import com.a32b.plant.presentation.theme.PlantTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 하단바가 있는 화면과 없는 화면을 오갈 때 내용이 위아래로 움직이지 않는지 확인 (#1022)
 *
 * MainActivity와 같은 틀([BottomBarScaffold], 실제 [BottomBar], [PlantNavHost])에서 시간을 한 프레임씩 진행하며
 * 두 화면의 세로 위치·높이와 하단바 자리의 픽셀 색을 본다.
 */
@RunWith(AndroidJUnit4::class)
class BottomBarTransitionTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var navController: NavHostController
    private val bottomBarState = BottomBarState()
    private val coordinates = mutableMapOf<Routes, LayoutCoordinates>()

    private fun setApp(start: Routes = Routes.HomeMain) {
        composeRule.setContent {
            PlantTheme(darkTheme = false) {
                navController = rememberNavController()
                val visibleTab = visibleBottomTab(navController, bottomBarState)
                BottomBarScaffold(
                    state = bottomBarState,
                    isBottomBarVisible = visibleTab != null,
                    bottomBar = { BottomBar(navController, selectedTab = visibleTab) }
                ) {
                    PlantNavHost(navController = navController, startDestination = start) {
                        composable<Routes.HomeMain> { Screen(Routes.HomeMain, it.destination) }
                        composable<Routes.PotList> { Screen(Routes.PotList, it.destination) }
                        composable<Routes.Shop> { Screen(Routes.Shop, it.destination) }
                    }
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.mainClock.autoAdvance = false
    }

    @Composable
    private fun Screen(route: Routes, destination: NavDestination) {
        BottomBarAwareScreen(destination, bottomBarState) {
            // 실제 화면의 Scaffold처럼 터치를 막고 접근성 영역을 갖는 Surface를 쓴다
            Surface(
                modifier = Modifier.fillMaxSize().onGloballyPositioned { coordinates[route] = it },
                color = if (route == Routes.Shop) SHOP_COLOR else TAB_COLOR
            ) {}
        }
    }

    /** "세로 위치 / 높이". 배치 전이거나 화면이 없어졌으면 null */
    private fun vertical(route: Routes): String? = composeRule.runOnUiThread {
        coordinates[route]?.takeIf { it.isAttached }?.let { "${it.positionInRoot().y} / ${it.size.height}" }
    }

    private fun x(route: Routes): Float? =
        composeRule.runOnUiThread { coordinates[route]?.takeIf { it.isAttached }?.positionInRoot()?.x }

    private fun homeLabel() = composeRule.onNodeWithText("홈", useUnmergedTree = true)
    private fun isBarShown() = homeLabel().fetchSemanticsNode().layoutInfo.isPlaced
    private fun isAt(route: Routes) = composeRule.runOnUiThread { navController.currentDestination?.hasRoute(route::class) == true }
    private fun navigate(route: Routes) = composeRule.runOnUiThread { navController.navigate(route) }

    /** 하단바 글자 높이에서 왼쪽·오른쪽 끝 픽셀 색 */
    private fun barRowEdges(): Pair<Int, Int> {
        val labelTop = with(composeRule.density) { homeLabel().getUnclippedBoundsInRoot().top.roundToPx() }
        val pixels = composeRule.onRoot().captureToImage().toPixelMap()
        return pixels[2, labelTop].toArgb() to pixels[pixels.width - 3, labelTop].toArgb()
    }

    /** 전환이 끝날 때까지 프레임마다 두 화면의 세로 위치·높이를 모으고, 실제로 옆으로 움직였는지 확인한다 */
    private fun collectVertical(leaving: Routes, entering: Routes): Pair<Set<String>, Set<String>> {
        val left = mutableSetOf<String>()
        val entered = mutableSetOf<String>()
        var movingFrames = 0
        repeat(FRAMES) {
            composeRule.mainClock.advanceTimeByFrame()
            vertical(leaving)?.let(left::add)
            vertical(entering)?.let(entered::add)
            if (x(leaving).let { it != null && it != 0f }) movingFrames++
        }
        assertTrue("전환이 일어나지 않음", movingFrames > 5)
        return left to entered
    }

    @Test
    fun leavingAndReturning_keepsBothScreensStill() {
        setApp()
        val home = vertical(Routes.HomeMain)!!

        navigate(Routes.Shop)
        val (homeWhileLeaving, shopWhileEntering) = collectVertical(Routes.HomeMain, Routes.Shop)
        val shop = vertical(Routes.Shop)!!
        assertEquals(setOf(home), homeWhileLeaving)
        assertEquals(setOf(shop), shopWhileEntering)
        assertFalse(isBarShown())

        composeRule.runOnUiThread { navController.popBackStack() }
        val (shopWhileLeaving, homeWhileEntering) = collectVertical(Routes.Shop, Routes.HomeMain)
        assertEquals(setOf(shop), shopWhileLeaving)
        assertEquals(setOf(home), homeWhileEntering)
        assertTrue(isBarShown())
    }

    /** 하단바 없는 화면에서 시작해 탭 화면이 처음 만들어질 때도 첫 프레임부터 여백이 맞는지 */
    @Test
    fun firstTabAfterScreenWithoutBar_hasRightHeightFromFirstFrame() {
        setApp(start = Routes.Shop)
        assertFalse(isBarShown())

        navigate(Routes.HomeMain)
        val (_, home) = collectVertical(Routes.Shop, Routes.HomeMain)

        assertEquals(1, home.size)
        assertTrue(isBarShown())
    }

    /** 돌아오는 동안 하단바가 나가는 화면을 가리지 않고, 밀려난 자리에서만 드러나는지 */
    @Test
    fun returning_barStaysBehindLeavingScreen() {
        setApp()
        navigate(Routes.Shop)
        composeRule.mainClock.advanceTimeBy(1_000)

        composeRule.runOnUiThread { navController.popBackStack() }
        while ((x(Routes.Shop) ?: 0f) < 100f) composeRule.mainClock.advanceTimeByFrame()

        val (leftEdge, rightEdge) = barRowEdges()
        assertTrue(isBarShown())
        assertTrue("밀려난 자리에 하단바가 보이지 않음", leftEdge != SHOP_COLOR.toArgb() && leftEdge != TAB_COLOR.toArgb())
        assertEquals("하단바가 나가는 화면을 가림", SHOP_COLOR.toArgb(), rightEdge)
    }

    @Test
    fun cancelledBackGesture_showsBarOnlyWhileDragging() {
        setApp()
        navigate(Routes.Shop)
        composeRule.mainClock.advanceTimeBy(1_000)
        val shop = vertical(Routes.Shop)!!
        val dispatcher = composeRule.activity.onBackPressedDispatcher
        fun event(progress: Float) = BackEventCompat(0f, 0f, progress, BackEventCompat.EDGE_LEFT)

        composeRule.runOnUiThread { dispatcher.dispatchOnBackStarted(event(0f)) }
        for (progress in listOf(0.1f, 0.3f, 0.5f)) {
            composeRule.runOnUiThread { dispatcher.dispatchOnBackProgressed(event(progress)) }
            repeat(3) { composeRule.mainClock.advanceTimeByFrame() }
            assertEquals(shop, vertical(Routes.Shop))
        }
        assertTrue("제스처로 화면이 움직이지 않음", x(Routes.Shop)!! > 0f)
        assertTrue(isBarShown())

        composeRule.runOnUiThread { dispatcher.dispatchOnBackCancelled() }
        repeat(FRAMES) {
            composeRule.mainClock.advanceTimeByFrame()
            assertEquals(shop, vertical(Routes.Shop))
        }
        assertEquals(0f, x(Routes.Shop))
        assertTrue(isAt(Routes.Shop))
        assertFalse(isBarShown())
    }

    /** 하단바가 NavHost 뒤에 있어도 탭이 눌리고, 떠나는 전환 중에 누른 것은 무시되는지 */
    @Test
    fun barIsClickable_butIgnoredWhileLeaving() {
        setApp()
        composeRule.onNodeWithText("내 화분", useUnmergedTree = true).performClick()
        composeRule.mainClock.advanceTimeBy(1_000)
        assertTrue(isAt(Routes.PotList))

        navigate(Routes.Shop)
        repeat(3) { composeRule.mainClock.advanceTimeByFrame() }
        assertTrue(isBarShown())
        val label = homeLabel().getUnclippedBoundsInRoot()
        val position = with(composeRule.density) { Offset(label.left.toPx() + 2, label.top.toPx() + 2) }
        composeRule.onRoot().performTouchInput { click(position) }
        composeRule.mainClock.advanceTimeBy(1_000)

        assertTrue(isAt(Routes.Shop))
    }

    /** NavHost 뒤에 있는 하단바가 TalkBack이 읽는 접근성 트리에서 빠지지 않는지 */
    @Test
    fun bar_isInAccessibilityTree() {
        setApp()
        val uiAutomation = InstrumentationRegistry.getInstrumentation().uiAutomation
        fun hasText(node: AccessibilityNodeInfo?, text: String): Boolean =
            node != null && (node.text?.toString() == text || (0 until node.childCount).any { hasText(node.getChild(it), text) })

        val deadline = SystemClock.uptimeMillis() + 10_000
        var missing = BOTTOM_BAR_LABELS
        while (missing.isNotEmpty() && SystemClock.uptimeMillis() < deadline) {
            val root = uiAutomation.rootInActiveWindow
            missing = BOTTOM_BAR_LABELS.filterNot { hasText(root, it) }
            SystemClock.sleep(200)
        }
        assertEquals(emptyList<String>(), missing)
    }

    private companion object {
        const val FRAMES = 60
        val TAB_COLOR = Color.Green
        val SHOP_COLOR = Color.Red
    }
}
