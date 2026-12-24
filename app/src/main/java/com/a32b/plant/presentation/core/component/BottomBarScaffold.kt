package com.a32b.plant.presentation.core.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.navigation.NavDestination

/**
 * 하단바를 [content](NavHost) 뒤에 두는 바깥 틀 (#1022)
 *
 * Scaffold의 bottomBar에 넣으면 이동하는 순간 하단바가 사라지거나 나타나면서 NavHost 높이가 바뀌어,
 * 아직 보이는 이전 화면이 위아래로 움직인다. 그래서 NavHost 크기는 그대로 두고 탭 화면만 [BottomBarState.insets]만큼 아래를 비운다.
 * - 탭 화면: 비워 둔 자리로 뒤의 하단바가 보이고 눌린다
 * - 하단바 없는 화면: 배경을 칠해 하단바를 덮으며 들어오고, 돌아갈 때는 밀려나며 하단바가 드러난다
 */
@Composable
internal fun BottomBarScaffold(
    state: BottomBarState,
    isBottomBarVisible: Boolean,
    bottomBar: @Composable () -> Unit,
    content: @Composable () -> Unit
) {
    Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
        Box(modifier = Modifier.fillMaxSize()) {
            // content보다 먼저 재야 탭 화면이 첫 프레임부터 맞는 여백을 쓴다.
            // 숨길 때도 높이는 재고 배치만 하지 않는다 (배치하지 않으면 보이지 않고 눌리지도 않음)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .layout { measurable, constraints ->
                        val placeable = measurable.measure(constraints)
                        state.height = placeable.height
                        layout(placeable.width, placeable.height) {
                            if (isBottomBarVisible) placeable.place(0, 0)
                        }
                    }
            ) { bottomBar() }

            // Modifier.padding()은 inset을 소비하지 않아, 하위 화면의 Scaffold나
            // imePadding() 등이 같은 시스템 인셋(내비바 등)을 중복으로 더하게 됨.
            // consumeWindowInsets로 여기서 소비해 하위에서 중복 적용되지 않도록 한다.
            Box(
                modifier = Modifier
                    .padding(innerPadding)
                    .consumeWindowInsets(innerPadding)
            ) { content() }
        }
    }
}

/** 바깥 틀([BottomBarScaffold])과 NavHost 안의 탭 화면이 함께 쓰는 하단바 상태 (#1022) */
@Stable
internal class BottomBarState {
    /** 하단바 전체 높이(px, 내비게이션 바 포함) */
    var height by mutableIntStateOf(0)

    /** 지금 그려지고 있는 탭 화면. 전환 중이거나 뒤로가기 제스처를 끄는 동안 보이는 화면도 들어 있다 */
    val shownTabs = mutableStateListOf<NavDestination>()

    /** 탭 화면이 비워 둘 아래 여백. windowInsetsPadding으로 쓰면 이미 소비한 내비게이션 바만큼은 빠진다 */
    val insets = object : WindowInsets {
        override fun getLeft(density: Density, layoutDirection: LayoutDirection) = 0
        override fun getTop(density: Density) = 0
        override fun getRight(density: Density, layoutDirection: LayoutDirection) = 0
        override fun getBottom(density: Density) = height
    }
}
