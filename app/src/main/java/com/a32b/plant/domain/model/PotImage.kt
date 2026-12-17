package com.a32b.plant.domain.model

import com.a32b.plant.domain.type.PotType

/**
 * 화분 그림 한 장: 종류 + 레벨 (#889)
 *
 * 프로필 이미지(users.profileImg)는 이 값을 문자열로 저장한다 (docs/POT_TYPES.md "profileImg 형식")
 * - 기본 종류: 레벨 숫자 한 자리 (예: "3") — 배포된 앱과 같은 형식
 * - 그 외: "<종류 id>:<레벨>" (예: "cactus1:3")
 * 글·댓글·공부 중 목록·차단 목록은 이 문자열을 그대로 복사하므로, 그리는 곳은 모두 [parse]로 읽는다
 */
data class PotImage(val type: PotType, val level: Int) {

    /** users.profileImg에 저장할 값 */
    fun toProfileImg(): String = if (type == PotType.DEFAULT) "$level" else "${type.id}:$level"

    companion object {
        private val LEVEL_RANGE = 0..PotLevelConditions.MAX_LEVEL

        /**
         * 저장된 프로필 이미지 값을 읽는다. 어떤 값이 와도 실패하지 않는다
         * 1. ":"가 있으면 "<종류 id>:<한 자리 레벨>"로 읽는다. 형식이 맞지 않으면 기본 lv0
         *    앱이 모르는 id(앱보다 새 종류)는 기본 화분의 같은 레벨로 그린다
         * 2. ":"가 없으면 예전처럼 숫자만 뽑아 기본 종류의 레벨로 읽는다 ("3", 예전 형식 "lv.3", 화분 화면의 "Lv.3")
         *    숫자가 없거나(가입 직후 "") 레벨 범위 밖이면 lv0
         */
        fun parse(value: String): PotImage {
            if (value.contains(':')) {
                val parts = value.split(':')
                val id = parts[0]
                // 숫자는 ASCII만 본다 (digitToInt는 다른 문자의 숫자도 받는다)
                val level = parts.getOrNull(1)?.singleOrNull()?.takeIf { it in '0'..'9' }?.minus('0')
                if (parts.size != 2 || !PotType.isTypeId(id) || level == null || level !in LEVEL_RANGE) {
                    return PotImage(PotType.DEFAULT, 0)
                }
                return PotImage(PotType.fromId(id), level)
            }
            val level = value.filter { it in '0'..'9' }.toIntOrNull()
            return PotImage(PotType.DEFAULT, if (level != null && level in LEVEL_RANGE) level else 0)
        }
    }
}
