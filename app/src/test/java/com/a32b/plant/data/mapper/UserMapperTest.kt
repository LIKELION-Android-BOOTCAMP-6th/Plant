package com.a32b.plant.data.mapper

import org.junit.Assert.assertNull
import com.a32b.plant.data.model.UserDto
import com.a32b.plant.domain.model.User
import org.junit.Assert.assertEquals
import org.junit.Test

class UserMapperTest {
    @Test
    fun missingUnlockedProfileLevelMapsToZero() {
        val user = UserDto(unlockedProfileLevel = null).toDomain()

        assertEquals(0, user.unlockedProfileLevel)
    }

    @Test
    fun storedUnlockedProfileLevelIsPreserved() {
        val user = UserDto(unlockedProfileLevel = 3).toDomain()

        assertEquals(3, user.unlockedProfileLevel)
    }

    @Test
    fun newUserIsSavedWithUnlockedProfileLevelZero() {
        val dto = User.create().toDto()

        assertEquals(0, dto.unlockedProfileLevel)
    }

    @Test
    fun missingPotTypeFieldsMapToEmpty() {
        val user = UserDto(ownedPotTypes = null, unlockedProfileLevels = null).toDomain()

        assertEquals(emptyList<String>(), user.ownedPotTypes)
        assertEquals(emptyMap<String, Int>(), user.unlockedProfileLevels)
    }

    @Test
    fun storedPotTypeFieldsArePreserved() {
        val user = UserDto(
            ownedPotTypes = listOf("cactus1"),
            unlockedProfileLevels = mapOf("cactus1" to 2)
        ).toDomain()

        assertEquals(listOf("cactus1"), user.ownedPotTypes)
        assertEquals(mapOf("cactus1" to 2), user.unlockedProfileLevels)
    }

    @Test
    fun newUserIsSavedWithoutServerOnlyPotTypeFields() {
        // 회원가입 규칙(isInitialUser)은 서버만 쓰는 두 필드를 없음·null·빈 값으로만 받는다 (#889)
        val dto = User.create().copy(
            ownedPotTypes = listOf("xmas1"),
            unlockedProfileLevels = mapOf("xmas1" to 1)
        ).toDto()

        assertNull(dto.ownedPotTypes)
        assertNull(dto.unlockedProfileLevels)
    }

    @Test
    fun dailyGoldClaimedDateIsReadButNeverSaved() {
        // 받은 날은 서버(claimDailyGold)만 쓴다. 회원가입 규칙은 없음·null만 받는다 (#890)
        assertEquals("2026-12-18", UserDto(dailyGoldClaimedDate = "2026-12-18").toDomain().dailyGoldClaimedDate)
        assertNull(UserDto().toDomain().dailyGoldClaimedDate)
        assertNull(User.create().copy(dailyGoldClaimedDate = "2026-12-18").toDto().dailyGoldClaimedDate)
    }

    @Test
    fun updatedUserUnlockedProfileLevelIsPreservedWhenSaved() {
        val dto = User.create().copy(unlockedProfileLevel = 3).toDto()

        assertEquals(3, dto.unlockedProfileLevel)
    }
}
