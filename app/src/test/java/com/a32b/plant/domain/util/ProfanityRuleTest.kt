package com.a32b.plant.domain.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfanityRuleTest {

    private fun assertBlocked(vararg texts: String) = texts.forEach {
        assertTrue("걸려야 함: $it", ProfanityRule.containsProfanity(it))
    }

    private fun assertPassed(vararg texts: String) = texts.forEach {
        assertFalse("통과해야 함: $it", ProfanityRule.containsProfanity(it))
    }

    @Test
    fun `문장 속 욕설은 걸린다`() = assertBlocked(
        "오늘 공부 진짜 씨발 힘들다", "아시발 망했다", "존나 어려움", "이새끼가", "병신같은 문제", "개새끼야",
        "염병할", "씨부럴", "시부럴 진짜", "시부랄", "지랄하네", "개존나 힘들다", "what the fuck", "motherfucker", "shit이네", "Bullshit!", "tlqkf"
    )

    @Test
    fun `띄어쓰기와 특수문자와 숫자를 섞은 욕설은 걸린다`() = assertBlocked(
        "아 시 발 진짜", "시\n발", "씨.발", "씨_발!", "시🌱발", "씨2발", "개①새끼", "개 새끼", "미친 놈",
        "f u c k", "f.u.c.k", "FuCk", "ｆｕｃｋ", "ⓕⓤⓒⓚ", "s-h-i-t"
    )

    @Test
    fun `웃음이나 울음 표시가 붙은 욕설은 걸리고 정상 문장은 통과한다`() {
        assertBlocked("ㅋㅋ시발", "ㅠㅠ시발", "아ㅋㅋㅋ시발", "ㅎㅎ존나", "ㅡㅡ시발", "시ㅋㅋ발")
        assertPassed("수시ㅋㅋ발표", "다시ㅠㅠ 발표", "ㅋㅋ 발표")
    }

    @Test
    fun `영어 문장의 조각이 붙어 욕설처럼 보여도 통과한다`() = assertPassed(
        "Let's hit the books!", "Let’s hit the books!", "It's hit or miss", "who're you", "those who re-read the book",
        "16 bit CH 설정"
    )

    @Test
    fun `보이지 않는 문자를 끼운 욕설은 걸린다`() {
        // 폭 없는 공백, 소프트 하이픈, 한글 채움 문자, 모양 선택 문자
        listOf(0x200B, 0x00AD, 0x3164, 0xFE0F).forEach { assertBlocked("씨${it.toChar()}발놈") }
    }

    @Test
    fun `초성 욕설은 걸리고 자음 나열은 통과한다`() {
        assertBlocked("ㅅㅂ", "아 ㅅㅂ 진짜", "ㅅㅂㅋㅋ", "ㅅㅂㅠㅠ", "ㅅㅂㅡㅡ", "ㅅㅂㅅㅂ", "ㅅㅂㄹㅁ", "ㅇㅈㄹㅋㅋ", "ㅂㅅ아", "ㅅ발", "병ㅅ", "ㅂ신")
        assertPassed("ㄱㄴㄷㄹㅁㅂㅅㅇ", "ㅁ, ㅂ, ㅅ, ㅇ", "ㅁ ㅂ ㅅ", "받침 ㅄ", "ㅇㅈㅋㅋ", "ㅡ, ㅣ 발음", "ㅅ발음 연습", "ㅋㅋㅋ", "ㅠㅠ")
    }

    @Test
    fun `이웃한 단어가 붙어 욕설처럼 보이는 문장은 통과한다`() = assertPassed(
        "다시 발표 준비", "혹시 발음이", "필요시(발급)", "역시 빨리", "2시 발표", "3시 발 열차", "3시발 열차",
        "날씨 발표", "아저씨 팔", "기존 나의 계획", "스쿨존 내", "push/it", "push it", "this hit",
        "이 새끼 고양이", "질병 신고", "고등 신입생", "5 개년 계획",
        "8 등신 비율", "두 개 자식 노드"
    )

    @Test
    fun `욕설과 글자가 겹치는 정상 단어는 통과한다`() = assertPassed(
        "수시발표", "정시발표일", "다시발음", "시발점", "시발역", "날씨발표", "날씨발생", "글씨발달", "솜씨발휘",
        "기존내용", "기존나의", "전염병", "감염병 예방", "질병신고", "간병신청", "감염병신고", "합병신주", "합병신고", "합병신청서", "다시부랴부랴", "발병신호", "장병신체검사", "이미지랄까", "개시발표", "고등신입생", "등신대", "고양이새끼",
        "건강간식", "분야동향", "오후 장보기", "이십팔", "3개년", "가방을 뒤져 봤다", "꼭꼭 씹어 먹기", "자살 예방 교육",
        "mashita", "Scunthorpe", "Slutsky", "class", "grape"
    )

    @Test
    fun `욕설끼리 붙이거나 다른 말 뒤에 붙인 욕설은 걸린다`() = assertBlocked(
        "씨발병신", "시발병신아", "인간병신", "저질병신", "악질병신", "근데시발", "아니시발", "왜지랄이야", "돈지랄"
    )

    @Test
    fun `정상 단어 밖에 욕설이 있으면 걸린다`() = assertBlocked("시발점씨발", "시발점시발", "날씨씨발", "합병신주병신", "다시 발표 시발")

    @Test
    fun `글이 없으면 통과한다`() {
        listOf(null, "", "  ", "!!", "🌱").forEach { assertFalse(ProfanityRule.containsProfanity(it)) }
    }

    @Test
    fun `목록의 욕설은 모두 걸리고 정상 단어는 모두 통과한다`() {
        with(ProfanityWords) {
            assertBlocked(*(anywhere + wordStart + wholeEnglish + initials).toTypedArray())
            assertPassed(*allowed.toTypedArray())
            assertTrue((anywhere + wordStart).containsAll(joinedOnly))
        }
    }
}
