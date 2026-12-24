package com.a32b.plant.presentation.auth.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.a32b.plant.R
import com.a32b.plant.presentation.core.component.announceLoading
import com.a32b.plant.presentation.theme.LocalIsDarkTheme
import com.a32b.plant.presentation.theme.googleButtonBorderDark
import com.a32b.plant.presentation.theme.googleButtonBorderLight
import com.a32b.plant.presentation.theme.googleButtonContainerDark
import com.a32b.plant.presentation.theme.googleButtonContainerLight
import com.a32b.plant.presentation.theme.googleButtonContentDark
import com.a32b.plant.presentation.theme.googleButtonContentLight

private val GoogleSignInButtonShape = RoundedCornerShape(24.dp)

/**
 * 구글 브랜딩 가이드(pill 형태)를 따르는 "Google로 계속하기" 버튼
 * - 라이트: 흰 배경 + 회색 테두리 / 다크: 검정 배경 + 회색 테두리
 * - Surface(onClick)로 리플과 Button Role(접근성)을 제공
 * - [isLoading]이면 배경·테두리는 그대로 두고 가운데에 스피너만 보여주며, 누를 수 없다 (#1025)
 *   로고와 글자는 지우지 않고 투명하게만 해서, 글자가 두 줄이어도 버튼 크기가 바뀌지 않고 TalkBack에 버튼 이름이 남게 한다
 */
@Composable
fun GoogleSignInButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isLoading: Boolean = false
) {
    val isDark = LocalIsDarkTheme.current
    val containerColor = if (isDark) googleButtonContainerDark else googleButtonContainerLight
    val borderColor = if (isDark) googleButtonBorderDark else googleButtonBorderLight
    val contentColor = if (isDark) googleButtonContentDark else googleButtonContentLight

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Surface(
            onClick = onClick,
            enabled = !isLoading,
            // 큰 글씨 설정에서 문구가 두 줄이 되어도 잘리지 않도록 최소 높이만 지정
            modifier = Modifier.heightIn(min = 48.dp),
            shape = GoogleSignInButtonShape,
            color = containerColor,
            contentColor = contentColor,
            border = BorderStroke(1.dp, borderColor)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_google_logo),
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    alpha = if (isLoading) 0f else 1f
                )

                Spacer(modifier = Modifier.width(12.dp))

                // 브랜딩 가이드 지정 폰트(Roboto Medium) 사용을 위해 시스템 기본 폰트 적용
                Text(
                    text = "Google로 계속하기",
                    style = TextStyle(
                        fontFamily = FontFamily.Default,
                        fontWeight = FontWeight.Medium,
                        fontSize = 14.sp,
                        lineHeight = 20.sp
                    ),
                    // Surface contentColor와 중복처럼 보여도 지우지 말 것:
                    // 색이 지정된 MaterialTheme.typography 스타일로 바꾸면 스타일 색이 contentColor를 덮어써 다크모드 색이 틀어짐
                    color = if (isLoading) Color.Transparent else contentColor,
                    textAlign = TextAlign.Center
                )
            }
        }

        // 버튼과 진행 안내가 따로 읽히게 버튼 위에 겹쳐 그린다 (#1001)
        if (isLoading) {
            CircularProgressIndicator(
                modifier = Modifier
                    .size(20.dp)
                    .announceLoading(stringResource(R.string.loading_in_progress)),
                color = contentColor,
                strokeWidth = 2.dp
            )
        }
    }
}
