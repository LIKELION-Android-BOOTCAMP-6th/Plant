package com.a32b.plant.presentation.core.component

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.a32b.plant.domain.model.PotImage
import com.a32b.plant.domain.type.PotType
import com.a32b.plant.presentation.core.extension.potResId

/**
 * 프로필 이미지: 저장된 profileImg 문자열을 읽어 화분 그림으로 그린다 (#889)
 * 예전 형식("lv.3", "")과 앱이 모르는 종류도 [PotImage.parse]가 기본 화분으로 읽는다
 */
@Composable
fun ProfileImage(level: String, size: Int, modifier: Modifier = Modifier){
    val image = PotImage.parse(level)
    PotGrowthImage(potType = image.type, level = image.level, size = size, modifier = modifier)
}

/**
 * 화분 그림: 화분 화면(홈 카드, 내 화분, 학습 결과 등)에서 종류·레벨로 그린다 (#889)
 * 레벨 범위(0~6) 밖이면 lv0 그림
 */
@Composable
fun PotGrowthImage(potType: PotType, level: Int, size: Int, modifier: Modifier = Modifier) {
    val levelLabel = "lv.${level.takeIf { it in 0..6 } ?: 0}"
    // 기본 화분 설명은 예전 문구 그대로 둔다 (UI 테스트가 이 문구로 찾는다: MainPlantCardLayoutTest)
    val description = if (potType == PotType.DEFAULT) {
        "화분 성장 단계 : $levelLabel"
    } else {
        "${potType.displayName} 화분 성장 단계 : $levelLabel"
    }
    Image(
        painter = painterResource(id = potType.potResId(level)),
        contentDescription = description,
        contentScale = ContentScale.Fit,
        modifier = modifier
            .size(size.dp)
            .clip(CircleShape)
    )
}
