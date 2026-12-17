package com.a32b.plant.data.model

import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.PropertyName

// TODO: 화분 목록은 따로 받아온 후 매퍼로 변환 시 넣어주기

// 회원가입(createUser)은 이 DTO를 그대로 저장하고, 보안 규칙(firestore.rules isInitialUser)은 정해진 필드만 허용한다 (#532)
// UserDto·ItemDto·DailyCheckThisMonthDto에 필드를 추가하면 규칙 목록과 rules-test의 appNewUser()도 함께 수정해야 한다
// (수정하지 않으면 새 필드 때문에 회원가입이 거부된다)
data class UserDto(
    @DocumentId
    var uid: String = "",
    @get:PropertyName("nickname") @set:PropertyName("nickname")
    var nickname: String = "",
    @get:PropertyName("profileImg") @set:PropertyName("profileImg")
    var profileImg: String = "",
    // [추가] 마지막으로 공부를 시작했던 화분의 ID
    @get:PropertyName("lastSelectedPotId") @set:PropertyName("lastSelectedPotId")
    var lastSelectedPotId: String = "",
    @get:PropertyName("isFirstLogin") @set:PropertyName("isFirstLogin")
    var isFirstLogin: Boolean? = null, // 회원가입 시 true 유지 -> 첫 로그인 후 닉네임 재설정 하고 false 바꾸기
    @get:PropertyName("totalStudyTime") @set:PropertyName("totalStudyTime")
    var totalStudyTime: Long = 0L,
    @get:PropertyName("gold") @set:PropertyName("gold")
    var gold: Int = 0,
    @get:PropertyName("dailyCheckThisMonth") @set:PropertyName("dailyCheckThisMonth")
    var monthCheck: DailyCheckThisMonthDto = DailyCheckThisMonthDto(),
    @get:PropertyName("item") @set:PropertyName("item")
    var item: ItemDto = ItemDto(),
    @get:PropertyName("activeSessionToken") @set:PropertyName("activeSessionToken")
    var activeSessionToken: String? = null,
    @get:PropertyName("unlockedProfileLevel") @set:PropertyName("unlockedProfileLevel")
    var unlockedProfileLevel: Int? = null,
    // 서버만 쓰는 필드 (#889). 회원가입 때는 null로 보낸다 (규칙 isInitialUser는 없음·null·빈 값만 허용)
    @get:PropertyName("ownedPotTypes") @set:PropertyName("ownedPotTypes")
    var ownedPotTypes: List<String>? = null,
    @get:PropertyName("unlockedProfileLevels") @set:PropertyName("unlockedProfileLevels")
    var unlockedProfileLevels: Map<String, Int>? = null,
    // 상점 매일 골드를 마지막으로 받은 날, KST "yyyy-MM-dd" (#890, 서버 claimDailyGold만 씀). 회원가입 때는 null로 보낸다
    @get:PropertyName("dailyGoldClaimedDate") @set:PropertyName("dailyGoldClaimedDate")
    var dailyGoldClaimedDate: String? = null
)

data class DailyCheckThisMonthDto(
    @get:PropertyName("count") @set:PropertyName("count")
    var count: Int = 0,
    @get:PropertyName("lastCheckedAt") @set:PropertyName("lastCheckedAt")
    var lastCheckedAt: Timestamp? = null,
    // 서버(checkAttendance 함수)가 저장한 마지막 출석일, KST "yyyy-MM-dd" (#531)
    @get:PropertyName("lastCheckedDate") @set:PropertyName("lastCheckedDate")
    var lastCheckedDate: String? = null
)

data class ItemDto(
    @get:PropertyName("heart") @set:PropertyName("heart")
    var heart: Int = 0,
    @get:PropertyName("sun") @set:PropertyName("sun")
    var sun: Int = 0,
    @get:PropertyName("water") @set:PropertyName("water")
    var water: Int = 0,
    @get:PropertyName("fertilizer") @set:PropertyName("fertilizer")
    var fertilizer: Int = 0,
    @get:PropertyName("nutrient") @set:PropertyName("nutrient")
    var nutrient: Int = 0,
    @get:PropertyName("box") @set:PropertyName("box")
    var box: Int = 0,
)
