package com.a32b.plant.domain.util

import java.text.Normalizer

/**
 * 닉네임 입력 규칙 — 로그인(닉네임 설정)과 마이페이지(프로필 편집)가 함께 사용한다.
 *
 * 닉네임은 Firestore 문서 ID(`nicknames/{키}`, 키는 [toDuplicateKey])로 쓰이므로,
 * 문서 ID로 사용할 수 없는 값은 입력 단계에서 걸러 입력칸 에러로 안내한다.
 * (걸러지지 않으면 저장 단계에서 예외가 나 상황 에러(토스트)로 오인된다)
 */
object NicknameRule {
    const val MIN_LENGTH = 2
    const val MAX_LENGTH = 10
    const val LENGTH_MESSAGE = "${MIN_LENGTH}~${MAX_LENGTH}자로 입력해주세요."
    const val UNUSABLE_MESSAGE = "사용할 수 없는 닉네임이에요."
    const val BANNED_WORD_MESSAGE = "사용할 수 없는 단어가 포함되어 있어요."
    const val EMOJI_MESSAGE = "닉네임에는 이모지나 ★, ♥ 같은 기호를 쓸 수 없어요."
    const val NO_LETTER_OR_DIGIT_MESSAGE = "글자나 숫자를 하나 이상 넣어주세요."

    fun isValidLength(nickname: String): Boolean =
        nickname.length in MIN_LENGTH..MAX_LENGTH

    /**
     * 입력칸에서 [MAX_LENGTH]를 넘는 입력을 막는다.
     * - 이미 꽉 찬 상태에서 더 입력하면 이전 값 유지
     *   (한글 조합 중 `각`+`ㅏ` → `가가`처럼 넘칠 때 잘라내면 받침이 사라지므로 잘라내지 않음)
     * - 여유가 있을 때 붙여넣기 등으로 넘치면 통째로 무시하지 않고 앞에서부터 [MAX_LENGTH]자까지 반영
     */
    fun limitInput(previous: String, input: String): String {
        if (input.length <= MAX_LENGTH) return input
        if (previous.length >= MAX_LENGTH) return previous

        // 이모지 같은 2칸짜리 문자가 경계에 걸리면 반쪽만 남지 않게 그 앞에서 자른다
        val end = if (input[MAX_LENGTH - 1].isHighSurrogate()) MAX_LENGTH - 1 else MAX_LENGTH
        return input.take(end)
    }

    private val reservedIdPattern = Regex("^__.*__$")

    /**
     * 입력값을 검사·저장할 형태로 바꾼다. 검사([validate], [isValidLength], [isUsable]) 전에 반드시 이 값으로 바꿔서 넘긴다.
     * - 앞뒤 공백 제거
     * - NFC 정규화: 자모로 나뉜 한글(맥에서 복사한 글 등, 예: U+1109 U+1162 U+110A U+1161 U+11A8)을
     *   완성형("새싹", U+C0C8 U+C2F9)으로 합쳐, 같은 모습의 닉네임이 다른 값으로 등록되지 않게 한다.
     *   (NFKC는 쓰지 않는다. 키보드로 입력한 "ㅋ"(U+314B) 같은 자모까지 분리형 자모로 바꿔 [hasLookAlikeChar]에 걸림)
     */
    fun normalize(input: String): String = Normalizer.normalize(input.trim(), Normalizer.Form.NFC)

    /**
     * 중복 확인용 키: 영문 대문자(A–Z)만 소문자로 바꾸고 나머지 글자는 그대로 둔다 (#875).
     * `nicknames/{키}` 문서 ID로 써서, 영문 대소문자만 다른 닉네임("Tester001"과 "tester001")을 같은 닉네임으로 본다.
     * [normalize]한 값을 넘긴다. 저장·표시하는 닉네임은 바꾸지 않는다.
     *
     * 보안 규칙(firestore.rules의 asciiLower)과 기존 문서 이전 스크립트(functions/scripts/migrateNicknameKeys.js)도
     * 같은 방식으로 바꾸므로 셋을 함께 고쳐야 한다.
     * String.lowercase()를 쓰지 않는 이유: 규칙 에뮬레이터의 lower()는 A–Z만 바꿨고(É는 그대로), 운영 규칙 엔진은 확인할 수 없어
     * 규칙에서 A–Z를 하나씩 바꾸는 방식에 맞춘다.
     *
     * 알려진 한계: 영문이 아닌 대소문자(É/é, Σ/σ 등)와 전각 영문(Ａ/ａ)은 다른 닉네임으로 본다.
     */
    fun toDuplicateKey(nickname: String): String =
        nickname.map { if (it in 'A'..'Z') it + ('a' - 'A') else it }.joinToString("")

    /**
     * 닉네임 형식을 검사하고, 통과하지 못하면 입력칸에 보여줄 메시지를, 통과하면 null을 돌려준다.
     * 로그인(닉네임 설정)과 마이페이지(프로필 편집) UseCase가 함께 쓴다.
     * - 길이 → 이모지 → 사용 가능 여부 → 글자·숫자 유무 → 금칙어 순서로 검사해, 여러 개가 함께 걸리면 앞의 메시지를 돌려준다.
     *   (길이와 금칙어가 함께 걸리면 [LENGTH_MESSAGE], 이모지와 금칙어가 함께 걸리면(`시🌱발`) [EMOJI_MESSAGE])
     * - 이모지를 사용 가능 여부보다 먼저 본다. 이모지를 잇는 결합 문자(`👨‍👩‍👧`의 U+200D)는 보이지 않는 문자라
     *   [isUsable]에서도 걸리는데, 그때 [UNUSABLE_MESSAGE]를 보여주면 이유를 알 수 없기 때문이다 (#738)
     * - 글자·숫자가 하나도 없는 값(`!!`, `^^`)은 [NO_LETTER_OR_DIGIT_MESSAGE]. 이 검사가 없으면 비교용 값이 빈 문자열이라
     *   [consistsOfReservedTokens]에 걸려 [BANNED_WORD_MESSAGE]가 나온다 (#738)
     * - [normalize]한 값을 넘긴다. 정규화하지 않은 값을 넘기면 정규화 전 길이로 판정해 결과가 달라질 수 있다.
     *   예: 자모로 나뉜 받침 있는 5글자는 15칸이라 [LENGTH_MESSAGE] (정규화하면 5글자라 통과할 값),
     *       `" a"`는 정규화하면 1글자인데 2칸이라 길이를 통과하고, 정규화 전후가 달라 [isUsable]에서 걸려 [UNUSABLE_MESSAGE]
     */
    fun validate(nickname: String): String? = when {
        !isValidLength(nickname) -> LENGTH_MESSAGE
        containsEmoji(nickname) -> EMOJI_MESSAGE
        !isUsable(nickname) -> UNUSABLE_MESSAGE
        !hasLetterOrDigit(nickname) -> NO_LETTER_OR_DIGIT_MESSAGE
        containsBannedWord(nickname) || consistsOfReservedTokens(nickname) -> BANNED_WORD_MESSAGE
        else -> null
    }

    /**
     * 이모지나 그림 기호가 들어 있는지 확인한다. 닉네임에는 이모지를 쓸 수 없다 (#738, 섞여 있어도 거부).
     * 이모지로 보는 문자 ([isEmoji]):
     * - 기타 기호(Character.OTHER_SYMBOL): `❤`(U+2764), `☀`처럼 예전 영역에 있는 이모지와 `♥ ★ © ™ ° ㉠ ⓐ` 같은 기호.
     *   예전 영역의 이모지만 골라내려면 문자별 이모지 속성 목록이 필요해, 기타 기호 전체를 막는다.
     *   보안 규칙도 같은 범위(`\p{So}`)로 막는다.
     * - 그림 이모지 영역(U+1F000~1FAFF): 국기 문자, 피부색 변경 문자(U+1F3FB~1F3FF, 기타 기호가 아님)도 여기 포함
     * - 키캡 문자(U+20E3)
     * - 이모지 모양 선택 문자(U+FE0F): `‼`(문장 부호)·`ℹ`(글자)·`↔`(수학 기호)처럼 기타 기호가 아닌 예전 이모지에
     *   이 문자가 붙은 경우(`‼️`)도 [UNUSABLE_MESSAGE] 대신 이모지 문구가 나오게 넣는다
     *
     * 결합 문자(ZWJ)·다른 모양 선택 문자·태그 문자는 여기서 보지 않는다. 위치와 상관없이 [isUsable]에서 막히고,
     * 이모지와 함께 쓰이면 이모지에 먼저 걸려 [EMOJI_MESSAGE], 이모지 없이 쓰이면 [UNUSABLE_MESSAGE]가 나온다.
     *
     * 알려진 한계 (받아들임)
     * - 기타 기호가 아닌 예전 이모지를 U+FE0F 없이 쓰면(`‼새싹`, `ℹ새싹`) 통과한다. 보안 규칙도 통과시킨다.
     * - 문자 종류는 기기의 유니코드 버전으로 판단한다. 기기보다 새 버전에 추가된 기호는 앱이 통과시키고 보안 규칙이 거부할 수 있다.
     */
    fun containsEmoji(nickname: String): Boolean = nickname.toCodePoints().any { it.isEmoji() }

    /**
     * 비교용 값([toComparisonKey])에 글자나 숫자가 하나라도 있는지 확인한다.
     * 기호만으로 된 닉네임(`!!`, `^^`, `_._`)을 막는다. 숫자만(`123`)이나 키보드 자모만(`ㅋㅋ`)은 통과한다.
     * 알려진 한계: 비교용 값은 UTF-16 한 칸씩 거르므로, 보조 평면 글자(`𠀀` 같은 한자 확장)만 있는 닉네임도 글자가 없다고 판정한다.
     */
    fun hasLetterOrDigit(nickname: String): Boolean = nickname.toComparisonKey().isNotEmpty()

    private val bannedWordKeys = NicknameBannedWords.words.map { it.toComparisonKey() }
    private val allowedWordKeys = NicknameBannedWords.allowedWords.map { it.toComparisonKey() }

    // 긴 토큰부터 지운다. 짧은 토큰이 긴 토큰의 일부일 때 짧은 것을 먼저 지우면 긴 토큰의 나머지가 남는다.
    private val reservedTokenKeys = NicknameBannedWords.reservedTokens.map { it.toComparisonKey() }
        .sortedByDescending { it.length }

    /**
     * 비교용 값([toComparisonKey])에서 [NicknameBannedWords.reservedTokens]를 모두 지웠을 때 아무것도 남지 않는지 확인한다.
     * 서비스명·직책·공식 표시만으로 이루어진 닉네임(사칭)을 막고, 다른 글자가 붙은 정상 닉네임은 통과시킨다.
     * (예: "Plant", "플랜트공식", "공식계정", "Plant관리자", "관리자님"은 거부 / "plantlover", "공부관리자", "bigmac"은 통과)
     *
     * 알려진 한계 (받아들임)
     * - 토큰이 아닌 글자가 붙으면 통과한다. (예: "관리자다", "진짜관리자" — "공부관리자" 같은 정상 닉네임을 살리기 위한 대가)
     * - 토큰끼리 글자가 겹쳐 붙으면(예: "PlanTeam" = plant + team이 t를 같이 씀) 지운 뒤 글자가 남아 통과한다.
     * - 토큰마다 한 번씩만 지우므로, 짧은 토큰을 긴 토큰 사이에 끼워 넣으면(예: "pl팀ant", "플공식랜트") 통과한다.
     */
    fun consistsOfReservedTokens(nickname: String): Boolean =
        reservedTokenKeys.fold(nickname.toComparisonKey()) { acc, token -> acc.replace(token, "") }.isEmpty()

    /**
     * [NicknameBannedWords.words]의 단어가 들어 있는지 확인한다.
     * - 닉네임과 금칙어를 둘 다 비교용 값([toComparisonKey])으로 바꿔, 공백·특수문자·이모지를 끼우거나
     *   대소문자·전각·수학용 굵은 글자·원 문자를 섞어도 걸리게 한다. (예: "씨.발", "FuCk", "ｆｕｃｋ", "𝐟𝐮𝐜𝐤", "ⓕⓤⓒⓚ")
     *   ([validate]에서는 이모지가 든 "시🌱발"과 기타 기호인 원 문자 "ⓕⓤⓒⓚ"가 먼저 [containsEmoji]에 걸린다.
     *   이 함수만 따로 불러도 걸리도록 비교용 값 처리는 그대로 둔다)
     * - 숫자를 뺀 비교용 값으로도 한 번 더 찾는다. 숫자를 끼운 변형("씨2발", "개1새끼", NFKC로 숫자가 되는 "개①새끼", "시²발")을
     *   목록에 하나씩 적지 않고 막기 위해서다. (사칭 토큰 검사는 숫자를 빼지 않는다. 빼면 "Plant_01"이 "plant"만 남아 거부됨)
     * - [NicknameBannedWords.allowedWords]의 단어는 두 값 모두에서 먼저 지운 뒤 찾는다 (오탐 예외).
     *
     * 알려진 한계: 목록에 없는 변형(글자를 더 늘인 "씨이이발", 비슷한 글자로 바꾼 "^ㅂ", 숫자로 글자를 대신한 "f4ck"·"s3x" 등)은 통과한다.
     */
    fun containsBannedWord(nickname: String): Boolean {
        val key = nickname.toComparisonKey()
        return listOf(key, key.filterNot { it.isDigit() }).any { candidate ->
            val remaining = allowedWordKeys.fold(candidate) { acc, allowed -> acc.replace(allowed, "") }
            bannedWordKeys.any { it in remaining }
        }
    }

    /**
     * 비교용 값: NFKC로 바꾸고, 소문자로 맞춘 뒤, 글자·숫자(한글 자모 포함)만 남긴다. 검사에만 쓰고 저장하지 않는다.
     * - NFKC: 전각("ｆ"), 수학용 굵은 글자("𝐟"), 원 문자("ⓕ"), 위 첨자("¹")를 보통 글자로 바꾼다.
     *   키보드 자모("ㅅ", U+3145)도 분리형 자모(U+1109)로 바뀌지만, 목록 단어도 같은 방식으로 바꿔 비교하므로 결과는 같다.
     *   ([normalize]가 NFKC를 쓰지 않는 이유는 키보드 자모가 분리형 자모로 바뀌어 [hasLookAlikeChar]에 걸리기 때문인데,
     *   이 값은 [hasLookAlikeChar]에 넘기지 않고 저장하지도 않으므로 해당하지 않는다)
     * - 소문자를 먼저 바꾼다. 거른 뒤 바꾸면 "İ"(U+0130)가 "i"+결합 점(U+0307)이 되어 "ADMİN"이 "admin"과 달라진다.
     */
    private fun String.toComparisonKey(): String =
        Normalizer.normalize(this, Normalizer.Form.NFKC).lowercase().filter { it.isLetterOrDigit() }

    /**
     * 사용할 수 있는 닉네임인지 확인한다.
     * - [normalize]를 거치지 않은 값 (호출하는 쪽에서 정규화를 빠뜨려도 걸러지도록 여기서도 확인)
     * - Firestore 문서 ID로 쓸 수 없는 값
     * - 화면에 보이지 않는 문자가 섞여 다른 닉네임과 똑같아 보이는 값 ([hasLookAlikeChar])
     */
    fun isUsable(nickname: String): Boolean =
        nickname == normalize(nickname) &&
                '/' !in nickname &&
                nickname != "." &&
                nickname != ".." &&
                !reservedIdPattern.matches(nickname) &&
                !hasLookAlikeChar(nickname)

    private const val SPACE = ' '.code
    private const val COMBINING_KEYCAP = 0x20E3
    private const val EMOJI_PRESENTATION_SELECTOR = 0xFE0F
    private const val BRAILLE_BLANK = 0x2800

    // 유니코드 표준이 '기본적으로 화면에 표시하지 않는 문자'로 정한 범위 (Default_Ignorable_Code_Point)
    // 한글 채움 문자(U+115F, U+1160, U+3164, U+FFA0), 폭 없는 공백(U+200B), 방향 제어 문자(U+202A~202E),
    // 결합 문자(U+200D), 모양 선택 문자(U+FE00~FE0F), 태그 문자(U+E0000~E007F), 아직 배정되지 않은 예약 문자 등
    private val defaultIgnorables = listOf(
        0x00AD..0x00AD, 0x034F..0x034F, 0x061C..0x061C, 0x115F..0x1160, 0x17B4..0x17B5,
        0x180B..0x180F, 0x200B..0x200F, 0x202A..0x202E, 0x2060..0x206F, 0x3164..0x3164,
        0xFE00..0xFE0F, 0xFEFF..0xFEFF, 0xFFA0..0xFFA0, 0xFFF0..0xFFF8, 0x1BCA0..0x1BCA3,
        0x1D173..0x1D17A, 0xE0000..0xE0FFF
    )

    // 분리형 한글 자모 (초성·중성·종성, 옛한글 확장 포함)
    // [normalize] 후에도 남아 있다면 완성형으로 합쳐지지 않는 조각이다.
    // 혼자 있는 초성 U+1100은 키보드로 입력하는 "ㄱ"(U+3131)과 거의 똑같이 보이므로 거부한다.
    // (한국어 키보드는 완성형 글자와 U+3131~318E 자모만 입력하므로 일반 입력에는 영향 없음)
    private val conjoiningJamo = listOf(0x1100..0x11FF, 0xA960..0xA97F, 0xD7B0..0xD7FF)

    // 서식·제어 문자, 짝이 맞지 않는 반쪽 문자(서로게이트), 기기 글꼴마다 다르게 보이는 사용자 정의 영역 문자
    private val blockedTypes = setOf(
        Character.FORMAT, Character.CONTROL, Character.SURROGATE, Character.PRIVATE_USE
    )

    /**
     * 보이지 않는 문자나 다른 공백 문자가 섞여, 다른 닉네임과 똑같아 보일 수 있는지 확인한다.
     * 예: "새"+U+200B+"싹", U+3164+"새싹" → "새싹"처럼 보임 / "새"+U+00A0+"싹", "새"+공백 2칸+"싹" → "새 싹"처럼 보임
     *     / "새"+U+1100 → "새ㄱ"처럼 보임 (정규화 후에도 남은 분리형 자모)
     *
     * 결합 문자(ZWJ, U+200D)·모양 선택 문자(U+FE00~FE0F, U+E0100~E01EF)도 위치와 상관없이 막는다 ([defaultIgnorables]).
     * 예전에는 이모지 닉네임을 위해 이모지 조합 안(ZWJ는 이모지 사이, VS는 이모지 뒤나 키캡 안)에서만 허용했지만, 이모지를 쓸 수 없게 되어 허용할 이유가 없어졌다 (#738).
     */
    private fun hasLookAlikeChar(nickname: String): Boolean {
        val codePoints = nickname.toCodePoints()
        return codePoints.indices.any { i ->
            val cp = codePoints[i]
            val prev = codePoints.getOrNull(i - 1)
            when {
                cp == SPACE -> prev == SPACE
                cp.isSpace() -> true
                cp == BRAILLE_BLANK -> true
                defaultIgnorables.any { cp in it } -> true
                conjoiningJamo.any { cp in it } -> true
                else -> Character.getType(cp).toByte() in blockedTypes
            }
        }
    }

    private fun String.toCodePoints(): List<Int> {
        val result = mutableListOf<Int>()
        var index = 0
        while (index < length) {
            val cp = codePointAt(index)
            result += cp
            index += Character.charCount(cp)
        }
        return result
    }

    private fun Int.isSpace(): Boolean = Character.isWhitespace(this) || Character.isSpaceChar(this)

    // 그림 이모지 전용 영역. 피부색 변경 문자(U+1F3FB~1F3FF)도 여기 포함된다.
    // 기기의 유니코드 버전보다 새로 나온 이모지는 '미지정 문자'로 판정되므로, 문자 종류 대신 영역으로 확인한다.
    private val emojiBlocks = 0x1F000..0x1FAFF

    // [containsEmoji]가 이모지로 보는 문자: 기타 기호, 그림 이모지 영역, 키캡 문자, 이모지 모양 선택 문자
    // (수학 기호(`+ <`)·수식 기호(`^`)·문장 부호(`! _`)는 넣지 않는다. `Plant_01`·`^^하하` 같은 ASCII 기호가 이모지 문구로 거부되지 않게)
    private fun Int.isEmoji(): Boolean =
        Character.getType(this) == Character.OTHER_SYMBOL.toInt() || this in emojiBlocks ||
                this == COMBINING_KEYCAP || this == EMOJI_PRESENTATION_SELECTOR
}
