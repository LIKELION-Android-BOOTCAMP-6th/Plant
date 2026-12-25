package com.a32b.plant.data.model

import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.PropertyName

// 함수(functions/moderation.js)가 만드는 숨긴 글의 보관 문서 (#635). 앱은 작성자 본인 것만 읽고 쓰지 않는다
// hiddenBy·hiddenAt·authorId는 화면에 쓰지 않아 받지 않는다

/** moderation/{postId} */
@IgnoreExtraProperties
data class HiddenPostDto(
    @get:PropertyName("original") @set:PropertyName("original")
    var original: HiddenPostOriginalDto = HiddenPostOriginalDto()
)

data class HiddenPostOriginalDto(
    @get:PropertyName("title") @set:PropertyName("title")
    var title: String = "",
    @get:PropertyName("content") @set:PropertyName("content")
    var content: String? = null,
    @get:PropertyName("studyLogs") @set:PropertyName("studyLogs")
    var studyLogs: List<StudyLogEmbedDto>? = null
)

/** moderation/{postId}/hiddenComments/{commentId} */
@IgnoreExtraProperties
data class HiddenCommentDto(
    @DocumentId
    var commentId: String = "",
    @get:PropertyName("original") @set:PropertyName("original")
    var original: HiddenCommentOriginalDto = HiddenCommentOriginalDto()
)

data class HiddenCommentOriginalDto(
    @get:PropertyName("content") @set:PropertyName("content")
    var content: String = ""
)
