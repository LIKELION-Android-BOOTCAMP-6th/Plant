package com.a32b.plant.domain.model

import com.a32b.plant.domain.type.PotType
import org.junit.Assert.assertEquals
import org.junit.Test

/** 프로필 이미지(profileImg) 문자열 만들기·해석 (#889, docs/POT_TYPES.md "profileImg 형식") */
class PotImageTest {

    @Test
    fun `기본 화분은 레벨 숫자 한 자리, 다른 종류는 id와 레벨로 저장한다`() {
        assertEquals("0", PotImage(PotType.DEFAULT, 0).toProfileImg())
        assertEquals("6", PotImage(PotType.DEFAULT, 6).toProfileImg())
        assertEquals("cactus1:3", PotImage(PotType.CACTUS1, 3).toProfileImg())
        assertEquals("xmas1:6", PotImage(PotType.XMAS1, 6).toProfileImg())
    }

    @Test
    fun `만든 값을 다시 읽으면 같은 그림이다`() {
        for (type in PotType.entries) {
            for (level in 0..PotLevelConditions.MAX_LEVEL) {
                val image = PotImage(type, level)
                assertEquals(image, PotImage.parse(image.toProfileImg()))
            }
        }
    }

    @Test
    fun `콜론이 없는 값은 예전처럼 숫자만 뽑아 기본 화분 레벨로 읽는다`() {
        assertEquals(PotImage(PotType.DEFAULT, 3), PotImage.parse("3"))
        assertEquals(PotImage(PotType.DEFAULT, 3), PotImage.parse("lv.3"))   // 예전 형식
        assertEquals(PotImage(PotType.DEFAULT, 2), PotImage.parse("Lv.2"))   // 화분 화면의 레벨 표시
        assertEquals(PotImage(PotType.DEFAULT, 0), PotImage.parse(""))       // 가입 직후
        assertEquals(PotImage(PotType.DEFAULT, 0), PotImage.parse("lv."))
    }

    @Test
    fun `숫자가 레벨 범위 밖이면 기본 lv0`() {
        assertEquals(PotImage(PotType.DEFAULT, 0), PotImage.parse("7"))
        assertEquals(PotImage(PotType.DEFAULT, 0), PotImage.parse("lv.13"))
        assertEquals(PotImage(PotType.DEFAULT, 0), PotImage.parse("99999999999999999999"))
        // ASCII 숫자만 본다
        assertEquals(PotImage(PotType.DEFAULT, 0), PotImage.parse("٣"))
    }

    @Test
    fun `앱이 모르는 종류는 기본 화분의 같은 레벨로 읽는다`() {
        assertEquals(PotImage(PotType.DEFAULT, 4), PotImage.parse("cactus2:4"))
        assertEquals(PotImage(PotType.DEFAULT, 1), PotImage.parse("tulip1:1"))
    }

    @Test
    fun `형식이 맞지 않는 종류 값은 기본 lv0`() {
        val invalid = listOf(
            "cactus1:7", "cactus1:", ":2", "cactus1:01", "cactus1:1:1", "Cactus1:1", "cactus:1",
            "cactus1 :1", "default:3", "cactus1:٣", "a".repeat(16) + "1:1", ":",
        )
        for (value in invalid) {
            assertEquals(value, PotImage(PotType.DEFAULT, 0), PotImage.parse(value))
        }
    }

    @Test
    fun `16자 id까지 형식으로 받는다`() {
        assertEquals(PotImage(PotType.DEFAULT, 5), PotImage.parse("a".repeat(15) + "1:5"))
    }
}
