package com.a32b.plant.domain.type

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZonedDateTime

/**
 * 화분 종류 표 (#889). 설계 표(docs/POT_TYPES.md)와 같은 값인지 확인한다
 * 서버 functions/potTypes.js와는 자동으로 비교하지 않는다. 값을 바꿀 때 손으로 함께 맞춘다
 */
class PotTypeTest {

    @Test
    fun `종류 id와 가격은 설계 표와 같다`() {
        assertEquals(
            mapOf("default" to null, "cactus1" to 3000, "sunflower1" to 3000, "bamboo1" to 3000, "xmas1" to 5000),
            PotType.entries.associate { it.id to it.price }
        )
        assertEquals(PotType.DEFAULT.id, PotType.DEFAULT_ID)
    }

    @Test
    fun `크리스마스 트리만 한정이고 2027-01-04 23시 59분 KST까지 판매한다`() {
        assertEquals(listOf(PotType.XMAS1), PotType.entries.filter { it.isLimited })
        val end = PotType.XMAS1.saleEndsAtMillis!!
        assertTrue(end >= ZonedDateTime.parse("2027-01-04T23:59:59+09:00").toInstant().toEpochMilli())
        assertTrue(end < ZonedDateTime.parse("2027-01-05T00:00:00+09:00").toInstant().toEpochMilli())
        for (type in PotType.entries - PotType.XMAS1) {
            assertNull(type.saleEndsAtMillis)
        }
    }

    @Test
    fun `기본 외 종류 id는 모두 종류 id 형식이다`() {
        for (type in PotType.entries - PotType.DEFAULT) {
            assertTrue(type.id, PotType.isTypeId(type.id))
        }
        assertFalse(PotType.isTypeId(PotType.DEFAULT.id))
    }

    @Test
    fun `저장된 id로 종류를 찾고, 없거나 모르는 id는 기본 종류다`() {
        assertEquals(PotType.CACTUS1, PotType.fromId("cactus1"))
        assertEquals(PotType.XMAS1, PotType.fromId("xmas1"))
        assertEquals(PotType.DEFAULT, PotType.fromId("default"))
        assertEquals(PotType.DEFAULT, PotType.fromId(null))      // 옛 화분
        assertEquals(PotType.DEFAULT, PotType.fromId("cactus2"))  // 앱보다 새 종류
        assertEquals(PotType.DEFAULT, PotType.fromId(""))
    }
}
