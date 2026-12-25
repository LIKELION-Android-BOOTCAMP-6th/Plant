package com.a32b.plant.presentation.community.ui

import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * 키보드가 열리는 동안 입력 영역을 키보드와 함께 한 번에 올린다 (#877).
 *
 * 리스트가 줄어들 때 LazyColumn 내장 "포커스 입력란 유지" 스크롤은 TextField까지만 보이게 하므로, 맡겨 두면
 * 아래 버튼은 키보드가 다 열린 뒤 따로 올려야 해서 화면이 두 번에 나눠 움직인다. 그래서 열리는 동안은
 * 내장 스크롤(Default)보다 높은 우선순위로 스크롤을 잡고, 버튼까지 포함한 위치로 프레임마다 옮긴다.
 * 열리는 중에 사용자가 새로 스크롤을 시작하면 같은 우선순위라 이 스크롤이 취소되고 사용자의 스크롤이 이어진다.
 * 반대로 이미 드래그 중일 때 호출하면 사용자의 드래그가 취소되므로, 드래그 중에는 호출하지 않아야 한다.
 *
 * 키보드가 이미 다 열려 있으면 최종 위치로 바로 옮긴다.
 *
 * @param itemIndex 입력 영역이 들어 있는 item. 입력 영역은 item의 맨 아래(여백 [bottomSpacingPx] 제외)까지여야 한다
 * @param alignToTop true면 item을 리스트 최상단까지 올린다. false면 키보드에 가려지는 만큼만 올린다
 * @param imePx 현재 키보드 높이
 * @param imeTargetPx 키보드가 다 열렸을 때의 높이
 */
internal suspend fun LazyListState.scrollWithImeOpening(
    itemIndex: Int,
    bottomSpacingPx: Int,
    alignToTop: Boolean,
    imePx: () -> Int,
    imeTargetPx: () -> Int
) = coroutineScope {
    // 자식 코루틴으로 실행해, 사용자의 스크롤로 취소돼도 호출한 쪽의 다음 보정까지 막히지 않게 한다
    launch {
        scroll(MutatePriority.UserInput) {
            val start = findItem(itemIndex) ?: return@scroll
            val startTop = start.offset
            val startHidden = hiddenHeight(start, bottomSpacingPx).coerceAtLeast(0)
            val startIme = imePx()

            do {
                // 키보드 높이는 이 프레임의 레이아웃에 반영되므로, 다 열린 것을 확인한 뒤 한 프레임 더 보정하고 끝낸다
                val isLastFrame = imePx() >= imeTargetPx()
                withFrameNanos { }

                val item = findItem(itemIndex) ?: return@scroll
                // 남은 공간보다 크면 전부 보이게 할 수 없으므로 입력란을 보이게 하는 내장 스크롤에 맡긴다
                if (item.size - bottomSpacingPx > layoutInfo.viewportSize.height) return@scroll

                val remaining = imeRemainingFraction(startIme, imePx(), imeTargetPx())
                val delta = imeOpeningScrollDelta(
                    top = item.offset,
                    targetTop = if (alignToTop) (startTop * remaining).roundToInt() else null,
                    hidden = hiddenHeight(item, bottomSpacingPx),
                    targetHidden = (startHidden * remaining).roundToInt()
                )
                if (delta != 0) scrollBy(delta.toFloat())
            } while (!isLastFrame)
        }
    }.join()
}

/** 키보드가 열리기까지 남은 비율. 시작할 때 1, 다 열리면 0 (처음부터 다 열려 있어도 0) */
internal fun imeRemainingFraction(startPx: Int, currentPx: Int, targetPx: Int): Float =
    if (targetPx <= startPx) 0f
    else ((targetPx - currentPx).toFloat() / (targetPx - startPx)).coerceIn(0f, 1f)

/**
 * 이번 프레임에 스크롤할 양 (양수면 내용이 위로 올라간다).
 *
 * 열기 전부터 가려져 있던 만큼([targetHidden])은 한 프레임에 튀지 않고 키보드와 함께 줄어들게 한다.
 * [targetTop]이 null이면 가려진 만큼만 올린다.
 *
 * @param hidden 리스트 아래로 가려진 높이. 음수면 그만큼 공간이 남아 있다
 */
internal fun imeOpeningScrollDelta(top: Int, targetTop: Int?, hidden: Int, targetHidden: Int): Int {
    val toReveal = hidden - targetHidden
    return if (targetTop == null) toReveal.coerceAtLeast(0) else maxOf(top - targetTop, toReveal)
}

private fun LazyListState.findItem(index: Int): LazyListItemInfo? =
    layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }

/** item에서 리스트 아래로 가려진 높이 (item 맨 아래 여백 제외). 다 보이면 남은 공간만큼 음수 */
private fun LazyListState.hiddenHeight(item: LazyListItemInfo, bottomSpacingPx: Int): Int =
    item.offset + item.size - bottomSpacingPx - layoutInfo.viewportEndOffset
