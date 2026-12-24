package com.a32b.plant.core.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.navigation.NavController
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.currentBackStackEntryAsState
import com.a32b.plant.presentation.core.component.BottomBarState

/**
 * 하단바가 보이는 탭 화면(홈·내 화분·커뮤니티·리포트·마이페이지)인지 판별한다.
 * 하단바 표시 여부(MainActivity)와 탭 ↔ 탭 페이드 전환(Navigation.kt, #674)이 같은 기준을 쓴다.
 */
fun NavDestination.isBottomTab(): Boolean =
    hasRoute<Routes.HomeMain>() ||
            hasRoute<Routes.PotList>() ||
            hasRoute<Routes.CommunityList>() ||
            hasRoute<Routes.Report>() ||
            hasRoute<Routes.Mypage>()

/**
 * 지금 화면에 보이는 탭 화면. 없으면 null (하단바를 숨긴다)
 *
 * 현재 화면이 탭이 아니어도 전환 중이거나 뒤로가기 제스처를 끄는 동안 보이는 탭이 있으면 그 탭을 준다.
 * NavController.visibleEntries에는 제스처로 드러나는 이전 화면이 없어(navigation 2.9.8) 탭 화면이 직접 알린 목록을 쓴다.
 * 하단바가 전환 중에 갑자기 사라지거나 늦게 나타나지 않게 하려는 것 (#1022)
 */
@Composable
internal fun visibleBottomTab(navController: NavController, bottomBarState: BottomBarState): NavDestination? {
    val currentEntry by navController.currentBackStackEntryAsState()
    return currentEntry?.destination?.takeIf { it.isBottomTab() }
        ?: bottomBarState.shownTabs.lastOrNull()
}
