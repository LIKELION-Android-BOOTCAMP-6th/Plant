package com.a32b.plant.presentation.community.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** 키보드가 열릴 때 프레임마다 스크롤할 양 계산 (#877) */
class CommentImeScrollTest {

    @Test
    fun `남은 비율은 키보드가 열리는 만큼 1에서 0으로 줄어든다`() {
        assertEquals(1f, imeRemainingFraction(startPx = 0, currentPx = 0, targetPx = 800), 0f)
        assertEquals(0.25f, imeRemainingFraction(startPx = 0, currentPx = 600, targetPx = 800), 0f)
        assertEquals(0f, imeRemainingFraction(startPx = 0, currentPx = 800, targetPx = 800), 0f)
    }

    @Test
    fun `키보드가 이미 다 열려 있으면 남은 비율은 0이다`() {
        assertEquals(0f, imeRemainingFraction(startPx = 800, currentPx = 800, targetPx = 800), 0f)
    }

    @Test
    fun `키보드 높이가 시작이나 목표를 벗어나도 비율은 0에서 1 사이다`() {
        assertEquals(1f, imeRemainingFraction(startPx = 100, currentPx = 50, targetPx = 800), 0f)
        assertEquals(0f, imeRemainingFraction(startPx = 100, currentPx = 900, targetPx = 800), 0f)
    }

    @Test
    fun `최상단으로 올릴 때는 이번 프레임 목표 위치까지 스크롤한다`() {
        assertEquals(100, imeOpeningScrollDelta(top = 500, targetTop = 400, hidden = -300, targetHidden = 0))
    }

    @Test
    fun `목표 위치까지 올려도 버튼이 가려지면 가려진 만큼 더 올린다`() {
        assertEquals(150, imeOpeningScrollDelta(top = 500, targetTop = 400, hidden = 150, targetHidden = 0))
    }

    @Test
    fun `리스트 위로 벗어나 있던 입력창은 아래로 내린다`() {
        assertEquals(-40, imeOpeningScrollDelta(top = -80, targetTop = -40, hidden = -300, targetHidden = 0))
    }

    @Test
    fun `아래로 내릴 때도 버튼이 가려지지 않는 만큼만 내린다`() {
        assertEquals(-10, imeOpeningScrollDelta(top = -80, targetTop = -40, hidden = -10, targetHidden = 0))
    }

    @Test
    fun `가려진 만큼만 올릴 때 이미 보이면 움직이지 않는다`() {
        assertEquals(0, imeOpeningScrollDelta(top = 500, targetTop = null, hidden = -300, targetHidden = 0))
        assertEquals(150, imeOpeningScrollDelta(top = 500, targetTop = null, hidden = 150, targetHidden = 0))
    }

    @Test
    fun `열기 전부터 가려져 있던 만큼은 한 번에 드러내지 않는다`() {
        assertEquals(20, imeOpeningScrollDelta(top = 500, targetTop = null, hidden = 100, targetHidden = 80))
    }
}
