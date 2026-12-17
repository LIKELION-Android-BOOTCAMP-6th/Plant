package com.a32b.plant.data.mapper

import com.a32b.plant.data.model.PotDto
import com.a32b.plant.domain.type.PotType
import org.junit.Assert.assertEquals
import org.junit.Test

/** 화분 종류(potType) 변환 (#889) */
class PotMapperTest {

    @Test
    fun `potType이 없는 옛 화분은 기본 종류로 읽는다`() {
        assertEquals(PotType.DEFAULT, PotDto(potType = null).toDomain().potType)
        assertEquals(PotType.DEFAULT, PotDto(potType = "default").toDomain().potType)
    }

    @Test
    fun `저장된 종류를 읽고, 앱이 모르는 종류는 기본 종류로 읽는다`() {
        assertEquals(PotType.SUNFLOWER1, PotDto(potType = "sunflower1").toDomain().potType)
        assertEquals(PotType.DEFAULT, PotDto(potType = "cactus2").toDomain().potType)
    }

    @Test
    fun `저장할 때는 종류 id를 쓴다`() {
        assertEquals("bamboo1", PotDto(potType = "bamboo1").toDomain().toDto().potType)
        assertEquals("default", PotDto(potType = null).toDomain().toDto().potType)
    }
}
