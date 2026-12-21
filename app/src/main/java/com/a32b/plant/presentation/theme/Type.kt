package com.a32b.plant.presentation.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.sp
import com.a32b.plant.R

// Set of Material typography styles to start with
val basic = FontFamily(
    Font(R.font.light)
)
val bold = FontFamily(Font(R.font.medium))
val title = FontFamily(Font(R.font.bold))

@Composable
fun plantTypography(colorScheme: ColorScheme): Typography{
    return Typography(
        //primary위에 거대 로고 표시용
        headlineLarge = TextStyle(
            fontFamily = title,
            fontSize = 40.sp,
            color = colorScheme.onPrimary
        ),
        //프라이머리 로고 표현 시
        headlineMedium = TextStyle(
            fontFamily = title,
            fontSize = 22.sp,
            color = colorScheme.primary
        ),
        //앱바 타이틀(헤더)용
        displayLarge = TextStyle(
            fontFamily = title,
            fontSize = 22.sp,
            lineHeight = 36.sp,
            color = colorScheme.onSurface
        ),
        //큰 타이머 숫자 - 학습 결과 화면의 학습 시간 (autoSize 최대 크기로 사용) (#644)
        displayMedium = TextStyle(
            fontFamily = title,
            fontSize = 50.sp,
            color = colorScheme.onSurface
        ),
        //중간 크기 시간 숫자 - 홈 메인카드의 오늘 학습 시간 (#644)
        displaySmall = TextStyle(
            fontFamily = title,
            fontSize = 26.sp,
            color = colorScheme.onSurface
        ),
        //결과 날짜 - 학습 결과 화면 상단의 날짜·시각 (autoSize 최대 크기로 사용) (#644)
        //줄 높이는 원래 쓰던 titleSmall 값(20sp)을 그대로 옮겨 화면 높이가 바뀌지 않게 함
        headlineSmall = TextStyle(
            fontFamily = bold,
            fontSize = 22.sp,
            lineHeight = 20.sp,
            color = colorScheme.onSurface
        ),
        //타이틀 부분 - 커뮤니티 디테일의 제목, 학습계획창의 제목, 마이페이지(닉네임, 버튼들, 창 제목) 등
        titleLarge = TextStyle(
            fontFamily = title,
            fontSize = 22.sp, // 30sp -> 22sp 2026.9.22 zickk-kth
            color = colorScheme.onSurface
        ),
        //기본 글씨 볼드용 - 버튼 글자의 기본 스타일 (홈 "공부 시작" 기준, #825)
        titleMedium = TextStyle(
            fontFamily = bold,
            fontSize = 15.sp,
            lineHeight = 23.sp,
            color = colorScheme.onSurface
        ),

        //작은 글씨 강조용 - 댓글 닉네임, 공부 중 사용자 카드 제목, 내 화분 탭(공부 중·기른 화분), 공부 목표 다이얼로그 작은 버튼(#825) 등 (ConfirmDialog 제목은 titleMedium 사용)
        titleSmall = TextStyle(
            fontFamily = bold,
            fontSize = 12.sp,
            lineHeight = 20.sp,
            color = colorScheme.onSurface
        ),
        //스타일 미지정 걸러내기용
        bodyLarge = TextStyle(
            fontFamily = bold,
            fontStyle = FontStyle.Italic
        ),
        //기본 글씨 - 커뮤니티의 게시글 본문 등 기타 모든 일반 글씨 작성 시
        bodyMedium = TextStyle(
            fontFamily = basic,
            fontSize = 15.sp,
            lineHeight = 23.sp,
            color = colorScheme.onSurface
        ),
        //작은 글씨
        bodySmall = TextStyle(
            fontFamily = basic,
            fontSize = 12.sp, // 15sp -> 12sp 2026.9.22 zickk-kth
            lineHeight = 20.sp,
            color = colorScheme.onSurface
        ),
        //17sp 기본 글씨 - 앱 코드에서 직접 쓰는 곳 없음(버튼 글자는 titleMedium, #825). M3 버튼이 스타일 없는 Text에 넣는 기본값이라 남겨 둠
        labelLarge = TextStyle(
            fontFamily = basic,
            fontSize = 17.sp,
            lineHeight = 23.sp,
            color = colorScheme.onSurface
        ),
        //힌트용
        labelMedium = TextStyle(
            fontFamily = basic,
            fontSize = 13.sp, // 15sp -> 13sp 2026.9.22 zickk-kth
            lineHeight = 20.sp,
            color = colorScheme.onSecondary
        ),
        //작은 강조 글씨 (11sp, bodySmall 12sp보다 작게) - 출석판 골드 라벨 (#644), 홈 화분 위치 숫자 (#956), 상점 판매 마감일 (#890)
        labelSmall = TextStyle(
            fontFamily = bold,
            fontSize = 11.sp,
            lineHeight = 16.sp,
            color = colorScheme.onSurface
        ),
    )
}

//홈 아이템 칸 아래 이름 (#644) - Typography 기본 항목을 모두 써서 확장 속성으로 정의
//labelSmall(11sp)보다 1sp 작게: 글꼴 2배에서 11sp는 "영양제"가 좁은 칸에 다 들어가지 않고 "영양…"으로 잘렸다
val Typography.homeItemLabel: TextStyle
    get() = labelSmall.copy(fontSize = 10.sp)

//마이페이지 메뉴 글자 (#801) - 다크모드 줄과 메뉴 버튼(ButtonTemplate)이 함께 씀
//titleMedium(Medium 15sp)에서 크기만 14sp로 줄임
val Typography.mypageMenuLabel: TextStyle
    get() = titleMedium.copy(fontSize = 14.sp)

//내 화분 카드 아래 화분 이름 (#826) - 3열 그리드 칸이 좁아 bodyMedium(15sp)에서 말줄임되던 이름이 더 보이도록 13sp로 줄임
//아래 공부 시간·태그(bodySmall 12sp)보다 1sp 크게 두고, 줄 높이는 bodySmall과 같은 20sp
val Typography.potCardName: TextStyle
    get() = bodyMedium.copy(fontSize = 13.sp, lineHeight = 20.sp)

//상점 한정판 대각선 띠지 글자 (#890) - 띠가 화분 그림을 덜 가리도록 labelSmall(11sp)보다 작은 9sp, 줄 높이도 좁게
val Typography.limitedRibbonLabel: TextStyle
    get() = labelSmall.copy(fontSize = 9.sp, lineHeight = 11.sp)
