package com.a32b.plant.data.model

import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.PropertyName
import com.google.firebase.firestore.ServerTimestamp


data class CommunityActivityDto(
    @DocumentId
    var id: String = "",
    @get:PropertyName("uid") @set:PropertyName("uid")
    var uid: String = "",
    @get:PropertyName("type") @set:PropertyName("type")
    var type:String = "",
    @get:PropertyName("title") @set:PropertyName("title")
    var title:String = "",
    @get:PropertyName("targetId") @set:PropertyName("targetId")
    var targetId:String = "",
    @get:PropertyName("comment") @set:PropertyName("comment")
    var comment: String? = null,
    @get:PropertyName("commentId") @set:PropertyName("commentId")
    var commentId: String? = null,
    // 작성 시각은 서버 시각 (#625): null로 쓰면 SDK가 serverTimestamp로 채우고, 보안 규칙은 request.time만 허용한다
    // 서버 반영 전 로컬 값은 null이므로 읽을 때 ServerTimestampBehavior.ESTIMATE로 기기 추정 시각을 받는다 (observeActivity)
    @ServerTimestamp
    @get:PropertyName("createAt") @set:PropertyName("createAt")
    var createAt: Timestamp? = null

)
