package com.a32b.plant.domain.model

/**
 * 숨긴 게시글의 원래 내용 (#635). 공개 문서([Post])에서는 비워져 있고, 작성자 본인만 받을 수 있다.
 * 블라인드 판정·검색·수정 차단이 그대로 동작하도록 [Post]에 합치지 않고 따로 둔다
 */
data class HiddenPostContent(
    val title: String,
    val content: String?,
    val studyLogs: List<StudyLog>?
)
