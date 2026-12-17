package com.a32b.plant.data.mapper

import com.a32b.plant.core.extension.toLong
import com.a32b.plant.core.extension.toTimestamp
import com.a32b.plant.data.model.DailyCheckThisMonthDto
import com.a32b.plant.data.model.ItemDto
import com.a32b.plant.data.model.UserDto
import com.a32b.plant.domain.model.DailyCheckThisMonth
import com.a32b.plant.domain.model.Item
import com.a32b.plant.domain.model.User

/**
 User <-> UserDto
 */
fun DailyCheckThisMonthDto.toDomain() : DailyCheckThisMonth = DailyCheckThisMonth(
    count = count,
    // Firestore에 값이 없어도 0L로 들어옴 (진짜 null이 아님).
    // "출석한 적 있는지" 판단할 땐 이 필드로 null 비교하지 말 것.
    lastCheckedAt = lastCheckedAt.toLong(),
    lastCheckedDate = lastCheckedDate
)
fun DailyCheckThisMonth.toDto() : DailyCheckThisMonthDto = DailyCheckThisMonthDto(
    count = count,
    lastCheckedAt = lastCheckedAt?.toTimestamp(),
    lastCheckedDate = lastCheckedDate
)

fun ItemDto.toDomain() : Item = Item(
    heart, sun, water, fertilizer, nutrient, box
)
fun Item.toDto() : ItemDto = ItemDto(
    heart, sun, water, fertilizer, nutrient, box
)

fun UserDto.toDomain() : User = User(
    uid = uid,
    nickname = nickname,
    profileImg = profileImg,
    lastSelectedPotId = lastSelectedPotId,
    isFirstLogin = isFirstLogin,
    totalStudyTime = totalStudyTime,
    gold = gold,
    monthCheck = monthCheck.toDomain(),
    item = item.toDomain(),
    activeSessionToken = activeSessionToken,
    unlockedProfileLevel = unlockedProfileLevel ?: 0,
    ownedPotTypes = ownedPotTypes.orEmpty(),
    unlockedProfileLevels = unlockedProfileLevels.orEmpty(),
    dailyGoldClaimedDate = dailyGoldClaimedDate
)

fun User.toDto(): UserDto = UserDto(
    uid = uid,
    nickname = nickname,
    profileImg = profileImg,
    lastSelectedPotId = lastSelectedPotId,
    isFirstLogin = isFirstLogin,
    totalStudyTime = totalStudyTime,
    gold = gold,
    monthCheck = monthCheck.toDto(),
    item = item.toDto(),
    activeSessionToken = activeSessionToken,
    unlockedProfileLevel = unlockedProfileLevel,
    // 서버만 쓰는 필드라 앱이 값을 보내지 않는다 (이 변환은 회원가입에서만 쓴다)
    ownedPotTypes = null,
    unlockedProfileLevels = null,
    dailyGoldClaimedDate = null
)
