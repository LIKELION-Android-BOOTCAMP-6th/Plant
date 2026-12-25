package com.a32b.plant.core.navigation

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.a32b.plant.presentation.core.component.BottomBarScaffold
import com.a32b.plant.presentation.core.component.BottomBarState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 탭을 빠르게 오갈 때 새 화면이 왼쪽 위부터 펼쳐지지 않는지 확인 (#879)
 *
 * 앱과 같은 전환 설정([PlantNavHost])을 MainActivity처럼 [BottomBarScaffold] 안에 두고,
 * 시간을 한 프레임씩 진행하며 도착 화면의 보이는 영역(boundsInRoot, 부모에서 잘린 뒤의 영역)과 위치를 잰다.
 */
@RunWith(AndroidJUnit4::class)
class TabSwitchClipTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var navController: NavHostController
    private val bottomBarState = BottomBarState()
    private var onPotListComposed: (() -> Unit)? = null
    private var onShopComposed: (() -> Unit)? = null
    private val coordinates = mutableMapOf<Routes, LayoutCoordinates>()

    private fun setNavHost() {
        composeRule.setContent {
            navController = rememberNavController()
            BottomBarScaffold(
                state = bottomBarState,
                isBottomBarVisible = visibleBottomTab(navController, bottomBarState) != null,
                bottomBar = { Box(Modifier.fillMaxWidth().height(80.dp)) }
            ) {
                PlantNavHost(navController = navController, startDestination = Routes.HomeMain) {
                    composable<Routes.HomeMain> { Screen(Routes.HomeMain, it.destination) }
                    composable<Routes.PotList> {
                        Screen(Routes.PotList, it.destination)
                        SideEffect { onPotListComposed?.invoke() }
                    }
                    composable<Routes.CommunityList> { Screen(Routes.CommunityList, it.destination) }
                    composable<Routes.Report> { Screen(Routes.Report, it.destination) }
                    composable<Routes.Mypage> { Screen(Routes.Mypage, it.destination) }
                    composable<Routes.Shop> {
                        Screen(Routes.Shop, it.destination)
                        SideEffect { onShopComposed?.invoke() }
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
            Box(Modifier.fillMaxSize().background(Color.Green).onGloballyPositioned { coordinates[route] = it })
        }
    }

    /** 하단바와 같은 방식의 탭 이동 (BottomBar) */
    private fun navigateTab(route: Routes) {
        navController.navigate(route) {
            popUpTo(Routes.HomeMain) { inclusive = false }
            launchSingleTop = true
        }
    }

    private fun switchTab(route: Routes) = composeRule.runOnUiThread { navigateTab(route) }

    /** [route] 화면의 "보이는 영역 / 위치"를 문자열로. 배치 전이면 null */
    private fun visible(route: Routes): String? {
        var result: String? = null
        composeRule.runOnUiThread {
            coordinates[route]?.takeIf { it.isAttached }?.let { result = "${it.boundsInRoot()} @ ${it.positionInRoot()}" }
        }
        return result
    }

    /** 전환이 끝날 때까지 프레임마다 도착 화면이 [full]과 다르게 보인 순간을 모은다 */
    private fun collectBrokenFrames(route: Routes, full: String): List<String> {
        val broken = mutableListOf<String>()
        var seen = 0
        repeat(FRAMES) { frame ->
            composeRule.mainClock.advanceTimeByFrame()
            visible(route)?.let {
                seen++
                if (it != full) broken += "frame $frame: $it"
            }
        }
        assertTrue("도착 화면이 배치되지 않음: $route", seen > 0)
        return broken
    }

    /**
     * 증상이 생기던 시점: 내 화분으로 가는 전환이 끝나 내 화분이 다시 구성된 직후, NavHost가 전환 완료를 처리하기 전에 홈으로 이동.
     * 이때 내 화분이 visibleEntries에서 먼저 빠지면 NavHost가 크기 변화 효과(기본 SizeTransform)를 붙여 빈 화면(크기 0)에서 커진다
     * (navigation-compose 2.9.8, animation 1.11.2). 몇 번째 구성인지는 라이브러리 내부 동작이라 앞의 몇 번을 모두 시도한다.
     */
    @Test
    fun returnToHome_justAsTransitionEnds_isNotClipped() {
        setNavHost()
        val full = visible(Routes.HomeMain)!!
        val failures = mutableListOf<String>()
        var returnedAfterRecomposition = false

        for (nth in 1..3) {
            var count = 0
            var returned = false
            onPotListComposed = {
                if (++count == nth) {
                    returned = true
                    navigateTab(Routes.HomeMain)
                }
            }
            switchTab(Routes.PotList)
            val broken = collectBrokenFrames(Routes.HomeMain, full)
            if (returned && visible(Routes.HomeMain) != full) failures += "return at composition $nth: 홈이 끝까지 나타나지 않음"
            if (broken.isNotEmpty()) failures += "return at composition $nth: ${broken.size} broken, first 5 ${broken.take(5)}"
            if (nth > 1 && returned) returnedAfterRecomposition = true
            onPotListComposed = null
            switchTab(Routes.HomeMain)
            composeRule.mainClock.advanceTimeBy(1_000)
        }

        assertTrue("내 화분이 다시 구성된 뒤의 이동이 한 번도 일어나지 않음", returnedAfterRecomposition)
        assertEquals("", failures.joinToString("\n"))
    }

    /**
     * 하단바가 없는 화면(상점)에서 같은 시점에 홈으로 돌아오는 경우.
     * 옆으로 밀리는 전환일 수 있으므로 전환 중에는 홈이 자기 크기보다 작게 잘리는지만 보고, 위치는 끝난 뒤에 확인한다.
     */
    @Test
    fun returnFromShop_justAsTransitionEnds_isNotClipped() {
        setNavHost()
        val full = visible(Routes.HomeMain)!!
        val clipped = mutableListOf<String>()
        var count = 0
        var returned = false
        onShopComposed = {
            if (++count == 2) {
                returned = true
                navController.popBackStack()
            }
        }

        composeRule.runOnUiThread { navController.navigate(Routes.Shop) }
        repeat(FRAMES * 2) { frame ->
            composeRule.mainClock.advanceTimeByFrame()
            if (returned) composeRule.runOnUiThread {
                coordinates[Routes.HomeMain]?.takeIf { it.isAttached && it.positionInRoot().x == 0f }?.let {
                    val bounds = it.boundsInRoot()
                    if (bounds.width != it.size.width.toFloat() || bounds.height != it.size.height.toFloat()) {
                        clipped += "frame $frame: $bounds / ${it.size}"
                    }
                }
            }
        }

        assertTrue("상점이 다시 구성된 뒤의 이동이 일어나지 않음", returned)
        assertEquals("", clipped.joinToString("\n"))
        assertEquals(full, visible(Routes.HomeMain))
    }

    @Test
    fun quickReturnToHome_isNotClipped() {
        setNavHost()
        val full = visible(Routes.HomeMain)!!
        val failures = mutableListOf<String>()

        // 첫 전환이 진행 중인 여러 시점에서 홈으로 돌아온다
        for (framesBeforeReturn in 0..14) {
            switchTab(Routes.PotList)
            repeat(framesBeforeReturn) { composeRule.mainClock.advanceTimeByFrame() }
            switchTab(Routes.HomeMain)
            val broken = collectBrokenFrames(Routes.HomeMain, full)
            if (visible(Routes.HomeMain) != full) failures += "return after $framesBeforeReturn frames: 홈이 끝까지 나타나지 않음"
            if (broken.isNotEmpty()) failures += "return after $framesBeforeReturn frames: ${broken.size} broken, first 5 ${broken.take(5)}"
        }

        assertEquals("", failures.joinToString("\n"))
    }

    @Test
    fun quickSwitchAcrossTabs_isNotClipped() {
        setNavHost()
        val full = visible(Routes.HomeMain)!!
        val tabs = listOf(Routes.PotList, Routes.CommunityList, Routes.Report, Routes.Mypage, Routes.HomeMain)
        val failures = mutableListOf<String>()

        for (framesBetween in 0..14) {
            tabs.forEach { tab ->
                switchTab(tab)
                repeat(framesBetween) {
                    composeRule.mainClock.advanceTimeByFrame()
                    visible(tab)?.let { if (it != full) failures += "between $framesBetween, $tab: $it" }
                }
            }
            val broken = collectBrokenFrames(Routes.HomeMain, full)
            if (visible(Routes.HomeMain) != full) failures += "between $framesBetween: 홈이 끝까지 나타나지 않음"
            if (broken.isNotEmpty()) failures += "between $framesBetween, end: ${broken.size} broken, first 5 ${broken.take(5)}"
        }

        assertEquals("", failures.joinToString("\n"))
    }

    private companion object {
        const val FRAMES = 60
    }
}
