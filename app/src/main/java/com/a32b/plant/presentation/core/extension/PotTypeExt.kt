package com.a32b.plant.presentation.core.extension

import androidx.annotation.DrawableRes
import com.a32b.plant.R
import com.a32b.plant.domain.type.PotType

/** 종류별 레벨 0~6 그림 (#889). 480×480, drawable-xhdpi. 모든 종류가 같은 화분 몸체·같은 배치다 */
private val PotType.levelResIds: List<Int>
    get() = when (this) {
        PotType.DEFAULT -> listOf(
            R.drawable.ic_pot_lv0, R.drawable.ic_pot_lv1, R.drawable.ic_pot_lv2, R.drawable.ic_pot_lv3,
            R.drawable.ic_pot_lv4, R.drawable.ic_pot_lv5, R.drawable.ic_pot_lv6,
        )
        PotType.CACTUS1 -> listOf(
            R.drawable.ic_pot_cactus1_lv0, R.drawable.ic_pot_cactus1_lv1, R.drawable.ic_pot_cactus1_lv2,
            R.drawable.ic_pot_cactus1_lv3, R.drawable.ic_pot_cactus1_lv4, R.drawable.ic_pot_cactus1_lv5,
            R.drawable.ic_pot_cactus1_lv6,
        )
        PotType.SUNFLOWER1 -> listOf(
            R.drawable.ic_pot_sunflower1_lv0, R.drawable.ic_pot_sunflower1_lv1, R.drawable.ic_pot_sunflower1_lv2,
            R.drawable.ic_pot_sunflower1_lv3, R.drawable.ic_pot_sunflower1_lv4, R.drawable.ic_pot_sunflower1_lv5,
            R.drawable.ic_pot_sunflower1_lv6,
        )
        PotType.BAMBOO1 -> listOf(
            R.drawable.ic_pot_bamboo1_lv0, R.drawable.ic_pot_bamboo1_lv1, R.drawable.ic_pot_bamboo1_lv2,
            R.drawable.ic_pot_bamboo1_lv3, R.drawable.ic_pot_bamboo1_lv4, R.drawable.ic_pot_bamboo1_lv5,
            R.drawable.ic_pot_bamboo1_lv6,
        )
        PotType.XMAS1 -> listOf(
            R.drawable.ic_pot_xmas1_lv0, R.drawable.ic_pot_xmas1_lv1, R.drawable.ic_pot_xmas1_lv2,
            R.drawable.ic_pot_xmas1_lv3, R.drawable.ic_pot_xmas1_lv4, R.drawable.ic_pot_xmas1_lv5,
            R.drawable.ic_pot_xmas1_lv6,
        )
    }

/** 그 종류·레벨의 그림. 레벨 범위(0~6) 밖이면 lv0 그림 (예전 ProfileImage와 같은 처리) */
@DrawableRes
fun PotType.potResId(level: Int): Int = levelResIds.getOrNull(level) ?: levelResIds[0]
