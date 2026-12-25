package com.a32b.plant.data.model

import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.PropertyName
import com.google.firebase.firestore.ServerTimestamp

data class PostAuthorDto(
    @get:PropertyName("id") @set:PropertyName("id")
    var id: String = "",
    @get:PropertyName("nickname") @set:PropertyName("nickname")
    var nickname: String = "",
    @get:PropertyName("profileImg") @set:PropertyName("profileImg")
    var profileImg: String = ""
)

// ▼▼▼ 추가: ERD의 comments 서브컬렉션 → user 중첩 맵에 맞추기
data class CommentUserDto(
    @get:PropertyName("uid") @set:PropertyName("uid")
    var uid: String = "",
    @get:PropertyName("nickname") @set:PropertyName("nickname")
    var nickname: String = "",
    @get:PropertyName("profileImg") @set:PropertyName("profileImg")
    var profileImg: String = ""
)

data class CommentDto(
    @DocumentId
    var commentId: String = "",
    @get:PropertyName("user") @set:PropertyName("user")
    var user: CommentUserDto = CommentUserDto(),      // ERD: user { id, nickname, profileImg }
    @get:PropertyName("content") @set:PropertyName("content")
    var content: String = "",
    @get:PropertyName("activityId") @set:PropertyName("activityId")
    var activityId: String = "",
    // 작성 시각은 서버 시각 (#624): null로 쓰면 SDK가 serverTimestamp로 채우고, 보안 규칙은 request.time만 허용한다
    // 서버 반영 전 로컬 값은 null이므로 읽을 때 ServerTimestampBehavior.ESTIMATE로 기기 추정 시각을 받는다
    @ServerTimestamp
    @get:PropertyName("createdAt") @set:PropertyName("createdAt")
    var createdAt: Timestamp? = null,
    @get:PropertyName("reportCount") @set:PropertyName("reportCount")
    var reportCount: Int = 0,
    @get:PropertyName("isHidden") @set:PropertyName("isHidden")
    var isHidden: Boolean = false,
)
data class PostDto(
    @DocumentId
    var postId : String = "",
    // ▼▼▼ 수정: authorId/authorNickname/authorProfileImg → 중첩 맵
    @get:PropertyName("author") @set:PropertyName("author")
    var author: PostAuthorDto = PostAuthorDto(),
    @get:PropertyName("title") @set:PropertyName("title")
    var title: String = "",
    @get:PropertyName("content") @set:PropertyName("content")
    var content: String? = null,
    @get:PropertyName("tag") @set:PropertyName("tag")
    var tag: TagDto = TagDto(),
    @get:PropertyName("commentCount") @set:PropertyName("commentCount")
    var commentCount: Int = 0,
    @get:PropertyName("likeCount") @set:PropertyName("likeCount")
    var likeCount: Int = 0,
    // 작성 시각은 서버 시각 (#624) — CommentDto.createdAt과 같은 방식
    @ServerTimestamp
    @get:PropertyName("createdAt") @set:PropertyName("createdAt")
    var createdAt: Timestamp? = null,
    @get:PropertyName("activityId") @set:PropertyName("activityId")
    var activityId: String = "",
    @get:PropertyName("likedBy") @set:PropertyName("likedBy")
    var likedBy: List<String> = emptyList(),
    @get:PropertyName("bookmarkedBy") @set:PropertyName("bookmarkedBy")
    var bookmarkedBy: List<String> = emptyList(),
    @get:PropertyName("bookmarkCount") @set:PropertyName("bookmarkCount")
    var bookmarkCount: Int = 0,
    @get:PropertyName("studyLogs") @set:PropertyName("studyLogs")
    var studyLogs: List<StudyLogEmbedDto>? = null,
    @get:PropertyName("isShared") @set:PropertyName("isShared")
    var isShared: Boolean? = false,
    @get:PropertyName("updatedAt") @set:PropertyName("updatedAt")
    var updatedAt: Timestamp? = null,
    @get:PropertyName("reportCount") @set:PropertyName("reportCount")
    var reportCount: Int = 0,
    @get:PropertyName("isHidden") @set:PropertyName("isHidden")
    var isHidden: Boolean = false,
)
