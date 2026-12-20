package com.a32b.plant.domain.util

import com.a32b.plant.domain.model.StudyLog

/** 게시글에서 욕설이 발견된 부분. [label]은 안내 문구에 쓴다 */
enum class PostProfanityPart(val label: String) {
    TITLE("제목"),
    POT_NAME("제목으로 가져온 화분 이름"),
    CONTENT("본문"),
    EXTRA_CONTENT("추가 내용"),
    STUDY_GOAL("공유 기록의 목표")
}

/** 게시글을 올리기 전에 욕설이 있는 부분을 찾는다 (#891) */
object PostProfanityRule {

    /**
     * 욕설이 있는 첫 부분을 화면 순서(제목 → 공유 기록 → 본문·추가 내용)로 찾고, 없으면 null.
     *
     * 화분 이름은 기록에 저장되지 않고 제목에 자동으로 채워질 때만 글에 들어간다.
     * 그래서 제목이 [autoTitle] 그대로일 때 [PostProfanityPart.POT_NAME]으로 알린다.
     * 기록의 제목([StudyLog.title])은 앱이 만든 시각이라 검사하지 않는다.
     */
    fun findProfanePart(
        title: String,
        autoTitle: String?,
        content: String?,
        isShared: Boolean,
        studyLogs: List<StudyLog>?
    ): PostProfanityPart? = when {
        ProfanityRule.containsProfanity(title) ->
            if (title == autoTitle) PostProfanityPart.POT_NAME else PostProfanityPart.TITLE
        studyLogs.orEmpty().any { log -> log.contents.any(ProfanityRule::containsProfanity) } ->
            PostProfanityPart.STUDY_GOAL
        ProfanityRule.containsProfanity(content) ->
            if (isShared) PostProfanityPart.EXTRA_CONTENT else PostProfanityPart.CONTENT
        else -> null
    }
}
