package com.a32b.plant.domain.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 닉네임 규칙 테스트.
 *
 * 보안 규칙(firestore.rules의 isValidNickname)은 "앱이 허용하는 닉네임은 거부하지 않는다"는 전제로 작성되어 있다 (#535).
 * 그래서 허용·거부 값은 규칙 테스트(rules-test/test/others.test.js의 nicknames)와 **같은 값**을 쓴다.
 * 한쪽 값을 바꾸면 다른 쪽도 함께 바꿀 것.
 *
 * 유닛 테스트는 JVM(JDK)의 유니코드 데이터로, 실제 앱은 기기(Android ICU)의 유니코드 데이터로 문자 종류를 판단한다.
 * 버전에 따라 분류가 바뀌는 최근 추가 문자는 테스트 값에 넣지 않는다.
 */
class NicknameRuleTest {

    // rules-test: "정상 닉네임(공백 1칸, 키보드 자모, 숫자만, ASCII 기호 포함)은 선점할 수 있다"와 같은 값
    private val allowed = listOf(
        "새싹",
        "새 싹",
        "ㅋㅋ", // 키보드 자모 U+3131–318E
        "Plant_01",
        "123", // 숫자만
        "^^하하", // ^는 수식 기호(MODIFIER_SYMBOL)라 이모지로 보지 않음
    )

    // rules-test: "이모지·기타 기호가 하나라도 있으면 거부 (#738)"와 같은 값
    private val emojiNicknames = listOf(
        "🌱🌱", // 이모지만
        "🌱새싹", // 글자와 섞인 이모지
        "1🌱",
        "❤️하트", // 기타 기호 + 모양 선택 문자 U+FE0F
        "❤하트", // 모양 선택 문자 없는 기타 기호
        "1️⃣번", // 키캡 (숫자 + U+FE0F + U+20E3)
        "1⃣번", // 모양 선택 문자 없는 키캡
        "👍🏻좋아", // 피부색 변경 문자
        "👨‍👩‍👧가족", // 결합 문자 ZWJ U+200D
        "❤️‍🔥불꽃", // 모양 선택 문자 뒤 ZWJ
        "🇰🇷한국", // 국기 (지역 표시 문자 2개)
        "별★", "하트♥", "©하나", "36.5°", "㉠하나", // 기타 기호
        "‼️새싹", // 기타 기호가 아닌 이모지(문장 부호 U+203C) + 모양 선택 문자 U+FE0F
    )

    @Test
    fun `nicknames allowed by the security rules are usable`() {
        allowed.forEach { nickname ->
            assertTrue("허용되어야 함: ${nickname.codePointsHex()}", NicknameRule.isUsable(nickname))
            assertFalse("이모지가 아님: ${nickname.codePointsHex()}", NicknameRule.containsEmoji(nickname))
        }
    }

    @Test
    fun `nicknames with emoji or other symbols contain emoji`() {
        emojiNicknames.forEach { nickname ->
            assertTrue("이모지로 걸려야 함: ${nickname.codePointsHex()}", NicknameRule.containsEmoji(nickname))
        }
    }

    // 이모지 검사가 먼저라 validate로는 드러나지 않으므로, 이모지 조합에 쓰이는 결합 문자·모양 선택 문자를
    // isUsable이 위치와 상관없이 막는지 따로 확인한다 (이모지 조합 안에서만 허용하던 예외가 되살아나면 실패)
    @Test
    fun `emoji sequences with joiner or variation selector are not usable`() {
        listOf("👨‍👩‍👧가족", "❤️하트", "❤️‍🔥불꽃", "1️⃣번").forEach { nickname ->
            assertFalse("거부되어야 함: ${nickname.codePointsHex()}", NicknameRule.isUsable(nickname))
        }
    }

    @Test
    fun `validate returns emoji message for nickname with emoji`() {
        (emojiNicknames + listOf("ㅋㅋ🌱", "a🌱", "❤️❤️")).forEach { nickname ->
            assertEquals("거부되어야 함: ${nickname.codePointsHex()}", NicknameRule.EMOJI_MESSAGE, NicknameRule.validate(nickname))
        }
    }

    @Test
    fun `validate returns no letter or digit message for symbol only nickname`() {
        listOf("!!", "^^", "_._", "!?!?").forEach { nickname ->
            assertEquals("거부되어야 함: $nickname", NicknameRule.NO_LETTER_OR_DIGIT_MESSAGE, NicknameRule.validate(nickname))
        }
    }

    @Test
    fun `validate checks emoji before usability and banned word`() {
        // 금칙어 + 이모지 → 이모지 메시지
        assertEquals(NicknameRule.EMOJI_MESSAGE, NicknameRule.validate("시🌱발"))
        // 사칭 토큰 + 이모지 → 이모지 메시지
        assertEquals(NicknameRule.EMOJI_MESSAGE, NicknameRule.validate("Plant🌱"))
        // 이모지 + "/" → 이모지 메시지
        assertEquals(NicknameRule.EMOJI_MESSAGE, NicknameRule.validate("🌱/새싹"))
        // 이모지 + 길이 초과 → 길이 메시지 (길이가 가장 먼저, 🌱는 2칸)
        assertEquals(NicknameRule.LENGTH_MESSAGE, NicknameRule.validate("🌱새싹새싹새싹새싹새"))
    }

    @Test
    fun `validate checks usability before letter or digit`() {
        // 글자·숫자가 없어도 사용할 수 없는 문자(보이지 않는 문자 U+200B, "/")가 있으면 사용 가능 여부를 먼저 봐서 UNUSABLE_MESSAGE
        assertEquals(NicknameRule.UNUSABLE_MESSAGE, NicknameRule.validate("!\u200B!"))
        assertEquals(NicknameRule.UNUSABLE_MESSAGE, NicknameRule.validate("!/!"))
    }

    // rules-test: "앞뒤 공백·연속 공백이 있으면 거부"와 같은 값
    @Test
    fun `leading, trailing and double spaces are not usable`() {
        listOf("새싹 ", " 새싹", "새  싹", "\t새싹").forEach { nickname ->
            assertFalse("거부되어야 함: ${nickname.codePointsHex()}", NicknameRule.isUsable(nickname))
        }
    }

    // rules-test: "보이지 않는 문자·일반 공백 외 공백 문자가 있으면 거부"와 같은 값
    @Test
    fun `invisible characters and non-ascii spaces are not usable`() {
        listOf(
            "ㅤ새싹", // 한글 채움 문자
            "ᅟ새싹", // 한글 초성 채움 문자
            "새​싹", // 폭 없는 공백
            "새⁠싹", // 단어 결합 문자
            "‮새싹", // 방향 제어 문자
            "﻿새싹", // BOM
            "새­싹", // 소프트 하이픈
            "새 싹", // 줄바꿈 없는 공백
            "새　싹", // 전각 공백
            "새⠀싹", // 점자 공백
            "새\n싹", // 제어 문자
            "새\u0007싹", // 제어 문자
            "새싹", // 사용자 정의 영역
            "새${String(Character.toChars(0xF0000))}싹", // 보조 사용자 정의 영역
            "새${String(Character.toChars(0xE0041))}싹", // 태그 문자
            "새${String(Character.toChars(0x1D173))}싹", // 음악 서식 문자
        ).forEach { nickname ->
            assertFalse("거부되어야 함: ${nickname.codePointsHex()}", NicknameRule.isUsable(nickname))
        }
    }

    // rules-test: "분리형 한글 자모가 있으면 거부"와 같은 값
    @Test
    fun `conjoining jamo left after normalization are not usable`() {
        listOf(
            "새싹", // 자모로 나뉜 "새싹" (normalize를 거치지 않은 값)
            "새ᄀ", // 혼자 있는 초성 — "새ㄱ"처럼 보임
            "새ꥠ싹", // 옛한글 초성 확장
            "새ힰ싹", // 옛한글 중성 확장
        ).forEach { nickname ->
            assertFalse("거부되어야 함: ${nickname.codePointsHex()}", NicknameRule.isUsable(nickname))
        }
    }

    // rules-test: "글자 사이의 결합 문자(ZWJ)·모양 선택 문자(VS)가 있으면 거부"와 같은 값
    @Test
    fun `joiner and variation selector between letters are not usable`() {
        listOf("새‍싹", "새️싹", "새${String(Character.toChars(0xE0100))}싹").forEach { nickname ->
            assertFalse("거부되어야 함: ${nickname.codePointsHex()}", NicknameRule.isUsable(nickname))
        }
    }

    @Test
    fun `normalize trims and composes conjoining jamo but keeps keyboard jamo`() {
        assertEquals("새싹", NicknameRule.normalize(" 새싹 "))
        assertEquals("새싹", NicknameRule.normalize("새싹"))
        // NFKC를 쓰면 키보드 자모 "ㅋ"(U+314B)가 분리형 자모로 바뀌어 거부되므로 그대로 남아야 한다
        assertEquals("ㅋㅋ", NicknameRule.normalize("ㅋㅋ"))
    }

    @Test
    fun `normalized decomposed hangul becomes usable`() {
        assertTrue(NicknameRule.isUsable(NicknameRule.normalize("새싹")))
    }

    @Test
    fun `validate returns length message for too short or too long nickname`() {
        listOf("a", "가나다라마바사아자차카", "").forEach { nickname ->
            assertEquals(NicknameRule.LENGTH_MESSAGE, NicknameRule.validate(nickname))
        }
    }

    @Test
    fun `validate returns unusable message for unusable nickname`() {
        // 길이는 맞지만 문서 ID로 쓸 수 없거나(`/`, `..`, `__xx__`), 보이지 않는 문자(U+200B)가 섞인 값
        listOf("새/싹", "..", "__ab__", "새​싹").forEach { nickname ->
            assertEquals(NicknameRule.UNUSABLE_MESSAGE, NicknameRule.validate(nickname))
        }
    }

    @Test
    fun `validate returns null for valid nickname`() {
        allowed.forEach { nickname ->
            assertNull("통과해야 함: ${nickname.codePointsHex()}", NicknameRule.validate(nickname))
        }
    }

    @Test
    fun `validate checks length before usability`() {
        // "/"는 사용할 수 없는 값이면서 1글자라 길이에도 걸린다 → 길이 메시지가 먼저
        assertEquals(NicknameRule.LENGTH_MESSAGE, NicknameRule.validate("/"))
        // "."도 마찬가지
        assertEquals(NicknameRule.LENGTH_MESSAGE, NicknameRule.validate("."))
    }

    // 금칙어 검사는 앱에서만 한다 (보안 규칙은 형식만 검사). 그래서 아래 값은 rules-test와 맞출 필요가 없다.

    @Test
    fun `validate rejects banned word as is`() {
        listOf("씨발", "개새끼야", "나는병신", "fuck", "ㅅㅂ", "ㅄ임", "tlqkf").forEach { nickname ->
            assertEquals("거부되어야 함: $nickname", NicknameRule.BANNED_WORD_MESSAGE, NicknameRule.validate(nickname))
        }
    }

    @Test
    fun `validate rejects banned word mixed with spaces, symbols and emoji`() {
        // 이모지가 섞인 "시🌱발"은 validate에서 이모지 메시지가 먼저 나오므로 containsBannedWord로 따로 확인한다
        assertTrue(NicknameRule.containsBannedWord("시🌱발"))
        listOf("씨 발", "씨.발", "씨_발!", "f u c k", "f.u.c.k", "ㅅ_ㅂ").forEach { nickname ->
            assertEquals("거부되어야 함: $nickname", NicknameRule.BANNED_WORD_MESSAGE, NicknameRule.validate(nickname))
        }
    }

    @Test
    fun `validate rejects banned word with mixed letter case`() {
        listOf("FUCK", "FuCk", "SiBaL", "TlqKf").forEach { nickname ->
            assertEquals("거부되어야 함: $nickname", NicknameRule.BANNED_WORD_MESSAGE, NicknameRule.validate(nickname))
        }
    }

    // 비교용 값에 NFKC를 쓰고, 소문자를 거르기 전에 바꾸는지 확인한다
    @Test
    fun `validate rejects banned word written with look-alike letter forms`() {
        listOf(
            "ｆｕｃｋ", // 전각
            "𝐟𝐮𝐜𝐤", // 수학용 굵은 글자 𝐟𝐮𝐜𝐤
            "ADMİN", // 터키어 İ — 거른 뒤 소문자로 바꾸면 "i"+결합 점이 되어 빠져나감
            "ｐｌａｎｔ", // 전각 사칭 토큰
        ).forEach { nickname ->
            assertEquals("거부되어야 함: ${nickname.codePointsHex()}", NicknameRule.BANNED_WORD_MESSAGE, NicknameRule.validate(nickname))
        }
        // 원 문자는 기타 기호라 validate에서는 이모지 메시지가 먼저 나온다. 금칙어 비교 자체가 되는지는 따로 확인한다
        assertTrue(NicknameRule.containsBannedWord("ⓕⓤⓒⓚ"))
        assertEquals(NicknameRule.EMOJI_MESSAGE, NicknameRule.validate("ⓕⓤⓒⓚ"))
    }

    @Test
    fun `validate rejects banned word mixing jamo, syllables and digits`() {
        listOf(
            "ㅅ발", "시ㅂ", "병ㅅ",
            "시1발", "ㅅ1ㅂ", "씨2발", "개1새끼", // 숫자를 뺀 값으로도 찾음 (목록에 숫자 변형을 적지 않음)
            "개①새끼", "시²발", // NFKC로 숫자가 되는 동그라미·위 첨자 숫자
        ).forEach { nickname ->
            assertEquals("거부되어야 함: $nickname", NicknameRule.BANNED_WORD_MESSAGE, NicknameRule.validate(nickname))
        }
    }

    @Test
    fun `validate rejects variants, compounds, hate, sexual and threat words`() {
        listOf(
            "시이발", "쒸펄", "병1신", // 발음·숫자 변형
            "이새끼", "개자식", // 합성 욕설
            "느개비", // 부모 욕
            "조센징", "짱깨", // 혐오 표현
            "후장", // 성적 표현
            "뒤져라", // 위협
            "asshole",
        ).forEach { nickname ->
            assertEquals("거부되어야 함: $nickname", NicknameRule.BANNED_WORD_MESSAGE, NicknameRule.validate(nickname))
        }
    }

    @Test
    fun `validate rejects impersonation words anywhere in nickname`() {
        listOf("Plant운영자", "운영진입니다", "고객센터", "ADMIN", "a.d.m.i.n").forEach { nickname ->
            assertEquals("거부되어야 함: $nickname", NicknameRule.BANNED_WORD_MESSAGE, NicknameRule.validate(nickname))
        }
    }

    @Test
    fun `validate rejects nickname made only of reserved tokens`() {
        listOf(
            "Plant", "PLANT", "P.L.A.N.T", "플랜트", "공식", "GM", "g m", // 토큰 하나
            "플랜트공식", "공식플랜트", "Plant팀", "PlantTeam", "공식official", "공식계정", // 서비스명 + 공식 표시
            "Plant관리자", "관리자님", "관리자입니다", "teamplant", // 직책·호칭, 순서 바꿈
            "Plant매니저", "플랜트스태프", "PlantStaff", "플랜트공지", "매니저", // 매니저·스태프·공지
        ).forEach { nickname ->
            assertEquals("거부되어야 함: $nickname", NicknameRule.BANNED_WORD_MESSAGE, NicknameRule.validate(nickname))
        }
    }

    @Test
    fun `validate allows nickname with reserved token and other letters`() {
        listOf(
            "plantlover", "플랜트러버", "공식처럼", "Plant_01",
            "bigmac", // "gm"이 들어 있음
            "시간관리자", "공부관리자", "자기관리자", "독서관리자", // 학습 앱에서 자연스러운 "OO관리자"
            "공부님", "팀장", "운영체제",
            "공지영", "공지천", "매니저꿈나무", "스태프롤", // 토큰 + 이름·지명 등
            "관리자다", "진짜관리자", // 토큰이 아닌 글자가 붙으면 통과 (받아들인 한계, consistsOfReservedTokens KDoc 참고)
        ).forEach { nickname ->
            assertNull("통과해야 함: $nickname", NicknameRule.validate(nickname))
        }
    }

    // 금칙어 일부가 들어가거나 비슷하지만 정상적인 단어 (오탐 목록)
    // 넣지 않기로 한 단어(보지·자지·좇·졸라·rape·cock·pussy·토토·애자·니미 등)의 이유가 되는 닉네임도 함께 둔다.
    // 목록에 단어를 더했을 때 이 테스트가 깨지면 그 단어는 넣지 않거나 예외 목록에 추가할 것.
    @Test
    fun `validate allows normal words that look like banned words`() {
        listOf(
            "시발점", "시발역", "십팔번", "팔등신", "등신대", "등신불", "짱깨끗", "badminton", // 예외 목록
            "공부씹어먹기", "영어씹어먹자", "수학씹어먹는중", // 예외 목록 "씹어먹"
            "5개년계획", "공시발표", // 예외 목록 "개년계획", "공시발표"
            "고3수험생", "수학1등급", "Plant_01", // 숫자를 뺀 값으로 찾아도 정상 닉네임은 통과
            "엄창호", // "엄창"은 실명과 겹쳐 넣지 않음
            "애미", "애비로드", "애비뉴", // 단독 "애미"·"애비"는 영어 이름 표기와 겹쳐 넣지 않음
            "ㅋㅋ", // NFKC로 바꿔도 정상 닉네임은 그대로 통과
            "시바견", // "시발"과 한 글자 다름
            "새끼고양이", // "새끼"만으로는 막지 않음
            "class", // "ass"는 목록에 넣지 않음
            "병아리",
            "씨앗발아",
            "ㅅㅅ",
            "디저트", // "디져"와 한 글자 다름
            "초보지존", // "보지"는 넣지 않음
            "감자지킴이", // "자지"는 넣지 않음
            "꿈을좇는", // "좇"은 넣지 않음 (목록의 "좆"과 다른 글자)
            "졸라맨", // "졸라"는 넣지 않음
            "grape", // "rape"는 넣지 않음
            "peacock", // "cock"은 넣지 않음
            "pussycat", // "pussy"는 넣지 않음
            "토토로", // "토토"는 넣지 않음
            "애자일", // "애자"는 넣지 않음
            "미니미", // "니미"는 넣지 않음
            "홍어회", // "홍어"는 넣지 않음
        ).forEach { nickname ->
            assertNull("통과해야 함: $nickname", NicknameRule.validate(nickname))
        }
    }

    @Test
    fun `validate rejects banned word outside allowed word`() {
        // 예외 단어를 지운 뒤에도 금칙어가 남으면 거부
        listOf("시발점씨발", "시발역ㅅㅂ", "씹어먹기씹").forEach { nickname ->
            assertEquals("거부되어야 함: $nickname", NicknameRule.BANNED_WORD_MESSAGE, NicknameRule.validate(nickname))
        }
    }

    @Test
    fun `validate checks length and usability before banned word`() {
        // 길이 + 금칙어 → 길이 메시지 (1글자 / 11글자)
        assertEquals(NicknameRule.LENGTH_MESSAGE, NicknameRule.validate("씹"))
        assertEquals(NicknameRule.LENGTH_MESSAGE, NicknameRule.validate("씨발씨발씨발씨발씨발씨"))
        // 사용할 수 없는 값 + 금칙어 → 사용할 수 없는 닉네임 메시지 ("/" 포함, U+200B 포함)
        assertEquals(NicknameRule.UNUSABLE_MESSAGE, NicknameRule.validate("씨/발"))
        assertEquals(NicknameRule.UNUSABLE_MESSAGE, NicknameRule.validate("씨​발"))
    }

    @Test
    fun `every banned word is rejected by itself`() {
        // 목록에 새 단어를 넣을 때 비교용 값으로 바꾸면 빈 값이 되는 등의 실수를 잡는다
        NicknameBannedWords.words.forEach { word ->
            assertTrue("금칙어로 걸려야 함: $word", NicknameRule.containsBannedWord(word))
        }
        NicknameBannedWords.reservedTokens.forEach { token ->
            assertTrue("사칭 토큰으로 걸려야 함: $token", NicknameRule.consistsOfReservedTokens(token))
        }
    }

    @Test
    fun `every allowed word passes by itself`() {
        // 예외 단어 안에 다른 금칙어가 들어 있거나 사칭 토큰으로만 이루어져 있으면 예외로 둔 의미가 없으므로 확인한다
        NicknameBannedWords.allowedWords.forEach { word ->
            assertNull("통과해야 함: $word", NicknameRule.validate(word))
        }
    }

    // 중복 확인용 키 (#875). 규칙 테스트(others.test.js의 "#875" 테스트)·rules-test/helpers.js의 nicknameKey와 같은 값
    @Test
    fun `duplicate key lowercases only ASCII letters`() {
        assertEquals("tester001", NicknameRule.toDuplicateKey("Tester001"))
        assertEquals("tester001", NicknameRule.toDuplicateKey("TESTER001"))
        assertEquals("plant_01", NicknameRule.toDuplicateKey("Plant_01"))
        assertEquals("새싹 ab", NicknameRule.toDuplicateKey("새싹 AB"))
    }

    @Test
    fun `duplicate key keeps non ASCII letters as typed`() {
        // 알려진 한계: 영문이 아닌 대소문자·전각 영문은 바꾸지 않는다
        assertEquals("École", NicknameRule.toDuplicateKey("École"))
        assertEquals("straße", NicknameRule.toDuplicateKey("STRAßE"))
        assertEquals("ΟΔΟΣ", NicknameRule.toDuplicateKey("ΟΔΟΣ"))
        assertEquals("Ａb", NicknameRule.toDuplicateKey("ＡB"))
        // 터키어 İ(U+0130)는 lowercase()처럼 두 글자로 늘지 않는다
        assertEquals("İstanbul", NicknameRule.toDuplicateKey("İSTANBUL"))
    }

    @Test
    fun `duplicate key keeps allowed nicknames usable as document id`() {
        allowed.forEach { assertTrue(it, NicknameRule.isUsable(NicknameRule.toDuplicateKey(it))) }
    }

    private fun String.codePointsHex(): String =
        codePoints().toArray().joinToString(" ") { "U+%04X".format(it) }
}
