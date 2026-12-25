package com.a32b.plant.domain.util

import java.text.Normalizer

/**
 * 일반 문장(게시글 제목·본문 등)의 욕설 검사 (#891).
 *
 * 전각·대소문자·기호·숫자를 섞은 변형도 거르지만, [NicknameRule.containsBannedWord]처럼
 * 공백과 기호를 모두 지우고 비교하지는 않는다. 닉네임과 달리 문장에서는 이웃한 단어가 붙어
 * "다시 발표", "push/it" 같은 정상 문장이 걸리기 때문이다. 그래서 문장을 글자·숫자가 이어진 단어로 나눠 비교한다.
 *
 * 알려진 한계 (정상 글을 막지 않는 쪽을 택함)
 * - 기호나 공백으로 나눈 욕설은 나뉜 조각이 욕설로 딱 끝날 때만 걸린다. ("씨.발"은 걸리고 "씨.발놈"은 통과)
 *   영문은 조각이 모두 한 글자일 때만 걸린다. ("f.u.c.k"는 걸리고 "fu ck"는 통과 — "let's hit", "who're"가 걸리지 않게)
 * - 초성 욕설은 붙여 쓴 것만 걸린다. ("ㅅ.ㅂ", "ㅅ1ㅂ"은 통과 — "ㅂ, ㅅ" 같은 자음 나열이 걸리지 않게)
 * - [ProfanityWords.wordStart]의 욕설은 목록에 없는 말 뒤에 붙여 쓰면 통과한다. ("오늘시발")
 * - 목록에 없는 변형("씨이이발", "f4ck")은 통과한다.
 */
object ProfanityRule {

    private val anywhereKeys = ProfanityWords.anywhere.map { it.toKey() }
    private val wordStartKeys = ProfanityWords.wordStart.map { it.toKey() }
    private val allowedKeys = ProfanityWords.allowed.map { it.toKey() }
    private val splitKeys = (ProfanityWords.anywhere + ProfanityWords.wordStart + ProfanityWords.wholeEnglish)
        .filterNot { it in ProfanityWords.joinedOnly }
        .map { it.toKey() }
        .toSet()
    private val maxSplitLength = splitKeys.maxOf { it.length }

    private val wholeEnglishPattern =
        Regex("(?<![a-z])(?:${ProfanityWords.wholeEnglish.joinToString("|")})(?![a-z])")

    // 키보드 자모(U+3131~3163)를 그대로 비교한다. NFKC로 바꾸면 "ㅂㅠ"가 "뷰"로 합쳐져 "ㅅㅂㅠㅠ"를 찾지 못한다
    private val initialsPattern =
        Regex("(?<![ㄱ-ㅣ])[ㅋㅎㅠㅜㅡ]*(?:${ProfanityWords.initials.joinToString("|")})+[ㅋㅎㅠㅜㅡ]*(?![ㄱ-ㅣ])")

    // 글자 사이에 낀 숫자만 지운다 ("씨2발"). 앞에 붙은 숫자는 남겨 "3시발 열차"가 "시발"이 되지 않게 한다
    private val digitsBetweenLetters = Regex("(?<=\\p{L})\\p{Nd}+(?=\\p{L})")

    // 웃음·울음 표시는 공백처럼 다룬다. 단어에 붙여 두면 "ㅋㅋ시발"이 [ProfanityWords.wordStart]에 걸리지 않는다
    private val reactionJamo = Regex("[ㅋㅎㅠㅜㅡ]+")

    fun containsProfanity(text: String?): Boolean {
        if (text.isNullOrBlank()) return false
        if (initialsPattern.containsMatchIn(text)) return true
        val words = text.replace(reactionJamo, " ").toKey().toWords()
        return words.any(::isProfaneWord) || hasSplitProfanity(words)
    }

    private fun isProfaneWord(word: String): Boolean =
        listOf(word, word.replace(digitsBetweenLetters, "")).distinct().any { candidate ->
            // 지운 자리를 공백으로 남겨 앞뒤 글자가 새로 붙지 않게 한다
            allowedKeys.fold(candidate) { acc, allowed -> acc.replace(allowed, " ") }.toWords().any { part ->
                anywhereKeys.any { it in part } ||
                        wordStartKeys.any { part.startsWith(it) } ||
                        wholeEnglishPattern.containsMatchIn(part)
            }
        }

    /** 이어진 단어 여러 개를 붙인 값이 욕설과 똑같은지 확인한다 ("시 발", "f.u.c.k") */
    private fun hasSplitProfanity(words: List<String>): Boolean =
        words.indices.any { start ->
            var joined = words[start]
            var next = start + 1
            var found = false
            while (!found && next < words.size && joined.length < maxSplitLength) {
                joined += words[next++]
                found = joined in splitKeys &&
                        (joined.any { it !in 'a'..'z' } || (start until next).all { words[it].length == 1 })
            }
            found
        }

    private fun String.toWords(): List<String> = split(' ').filter { it.isNotEmpty() }

    /**
     * 비교용 값: NFKC로 바꾸고 소문자로 맞춘 뒤, 글자·숫자가 아닌 문자는 공백으로 바꾼다.
     * 보이지 않는 문자와 결합 문자는 단어를 나누지 않도록 공백 없이 지운다.
     */
    private fun String.toKey(): String = buildString {
        Normalizer.normalize(this@toKey, Normalizer.Form.NFKC).lowercase().forEach { char ->
            when {
                char.isIgnorable() -> Unit
                char.isLetterOrDigit() -> append(char)
                else -> append(' ')
            }
        }
    }

    // U+115F, U+1160: 화면에 보이지 않는 한글 채움 문자 (문자 종류는 글자라 따로 적는다)
    private fun Char.isIgnorable(): Boolean =
        code == 0x115F || code == 0x1160 ||
                category == CharCategory.FORMAT ||
                category == CharCategory.NON_SPACING_MARK ||
                category == CharCategory.ENCLOSING_MARK
}
