package com.a32b.plant.core.navigation

import androidx.activity.ComponentActivity
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 저장된 상태로 화면이 다시 만들어질 때 [PlantNavHost]가 이전 백스택을 되살리거나 버리는지 확인한다 (#626) */
@RunWith(AndroidJUnit4::class)
class RestoredBackStackTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val restorationTester by lazy { StateRestorationTester(composeRule) }
    private lateinit var navController: NavHostController

    // 다시 만들어질 때 자동 로그인 결과가 바뀐 것처럼 값을 바꿔 쓴다
    private var startDestination: Routes = Routes.HomeMain
    private var discard = false
    private val wasSignedInCalls = mutableListOf<Boolean?>()
    private val composedScreens = mutableSetOf<Routes>()

    private fun setNavHost() {
        restorationTester.setContent {
            navController = rememberNavController()
            PlantNavHost(
                navController = navController,
                startDestination = startDestination,
                shouldDiscardBackStack = { wasSignedInScreen ->
                    wasSignedInCalls += wasSignedInScreen
                    discard
                }
            ) {
                composable<Routes.SignIn> { SideEffect { composedScreens += Routes.SignIn } }
                composable<Routes.HomeMain> { SideEffect { composedScreens += Routes.HomeMain } }
                composable<Routes.Mypage> { SideEffect { composedScreens += Routes.Mypage } }
            }
        }
        composeRule.waitForIdle()
    }

    private fun restoreWith(startDestination: Routes, discard: Boolean) {
        this.startDestination = startDestination
        this.discard = discard
        composedScreens.clear()
        wasSignedInCalls.clear()
        restorationTester.emulateSavedInstanceStateRestore()
        composeRule.waitForIdle()
    }

    private fun navigateToMypage() {
        composeRule.runOnUiThread { navController.navigate(Routes.Mypage) }
        composeRule.waitForIdle()
    }

    /** 버리지 않으면 startDestination이 로그인 화면이어도 이전 백스택이 되살아난다 — 이 버그의 원인 */
    @Test
    fun withoutDiscard_previousBackStackIsRestored() {
        setNavHost()
        navigateToMypage()

        restoreWith(Routes.SignIn, discard = false)

        assertEquals(listOf(true), wasSignedInCalls)
        composeRule.runOnUiThread {
            assertTrue(navController.currentDestination!!.hasRoute<Routes.Mypage>())
            assertTrue(navController.previousBackStackEntry!!.destination.hasRoute<Routes.HomeMain>())
        }
    }

    @Test
    fun withDiscard_onlySignInIsComposed() {
        setNavHost()
        navigateToMypage()

        restoreWith(Routes.SignIn, discard = true)

        assertEquals(listOf(true), wasSignedInCalls)
        assertEquals(setOf<Routes>(Routes.SignIn), composedScreens)
        composeRule.runOnUiThread {
            assertTrue(navController.currentDestination!!.hasRoute<Routes.SignIn>())
            assertNull(navController.previousBackStackEntry)
        }
    }

    /** 로그인 화면에서 저장됐는데 자동 로그인에 성공한 경우 */
    @Test
    fun signInScreenWithDiscard_onlyHomeIsComposed() {
        startDestination = Routes.SignIn
        setNavHost()

        restoreWith(Routes.HomeMain, discard = true)

        assertEquals(listOf(false), wasSignedInCalls)
        assertEquals(setOf<Routes>(Routes.HomeMain), composedScreens)
        composeRule.runOnUiThread { assertNull(navController.previousBackStackEntry) }
    }

    /** 처음 실행하면 저장된 화면 정보가 없고(null), 로그인 화면에서 저장됐으면 로그인한 뒤의 화면이 아니라고 알린다 */
    @Test
    fun freshStartAndSignInScreen_areNotReportedAsSignedIn() {
        startDestination = Routes.SignIn
        setNavHost()
        assertEquals(listOf(null), wasSignedInCalls)

        restoreWith(Routes.SignIn, discard = false)

        assertEquals(listOf(false), wasSignedInCalls)
        assertFalse(Routes.HomeMain in composedScreens)
    }
}
