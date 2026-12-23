package com.a32b.plant.presentation.mypage.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.click
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.a32b.plant.presentation.theme.PlantTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 마이페이지 다크모드 줄: 줄 전체가 스위치 하나로 동작 (#880) */
@RunWith(AndroidJUnit4::class)
class DarkModeToggleButtonTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var isDarkMode by mutableStateOf(false)
    private var isEnabled by mutableStateOf(true)
    private val toggles = mutableListOf<Boolean>()

    private fun setContent() = composeRule.setContent {
        PlantTheme(darkTheme = false) {
            DarkModeToggleButton(isDarkMode = isDarkMode, isEnabled = isEnabled, onToggle = {
                toggles += it
                isDarkMode = it
            })
        }
    }

    // onNode는 맞는 노드가 하나가 아니면 실패한다 — 줄과 스위치가 따로 잡히지 않는지도 함께 확인된다
    private fun row() = composeRule.onNode(isToggleable())

    @Test
    fun labelSide_andSwitchSide_toggleOnceEach() {
        setContent()
        row().assertIsOff()
        row().performTouchInput { click(centerLeft.copy(x = 30.dp.toPx())) }
        row().assertIsOn()
        row().performTouchInput { click(centerRight.copy(x = width - 40.dp.toPx())) }
        row().assertIsOff()
        assertEquals(listOf(true, false), toggles)
    }

    @Test
    fun row_isSwitchRole_andKeepsTouchHeight() {
        setContent()
        row().assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
        row().assertHeightIsAtLeast(48.dp)
    }

    /** 저장 중(isDarkModeUpdating)에는 줄을 눌러도 바뀌지 않음 */
    @Test
    fun disabled_ignoresClick() {
        isEnabled = false
        setContent()
        row().assertIsNotEnabled()
        row().performTouchInput { click() }
        composeRule.waitForIdle()
        assertEquals(emptyList<Boolean>(), toggles)
    }
}
