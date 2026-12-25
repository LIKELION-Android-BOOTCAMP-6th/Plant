package com.a32b.plant.data.model

import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.PropertyName
import com.google.firebase.firestore.ServerTimestamp

data class PotDto(
    @DocumentId
    var id: String = "",
    @get:PropertyName("tag_id") @set:PropertyName("tag_id")
    var tagId: String = "",
    @get:PropertyName("tag_name") @set:PropertyName("tag_name")
    var tagName: String = "",
    @get:PropertyName("name") @set:PropertyName("name")
    var name: String = "",
    @get:PropertyName("potTotalStudyingTime") @set:PropertyName("potTotalStudyingTime")
    var potTotalStudyingTime: Long = 0L,
    @ServerTimestamp
    @get:PropertyName("createdAt") @set:PropertyName("createdAt")
    var createdAt: Timestamp? = null,
    @get:PropertyName("completedAt") @set:PropertyName("completedAt")
    var completedAt: Timestamp? = null,
    @get:PropertyName("isCompleted") @set:PropertyName("isCompleted")
    var isCompleted: Boolean = false,
    @get:PropertyName("lastStudiedAt") @set:PropertyName("lastStudiedAt")
    var lastStudiedAt: Timestamp? = null,
    @get:PropertyName("potLevel") @set:PropertyName("potLevel")
    var potLevel: Int = 0,
    // 화분 종류 id (#889). 없거나 "default"면 기본 화분 (배포된 1.0.2 이하 앱이 만든 화분은 필드가 없다)
    // 새 화분은 항상 값을 넣는다. 만든 뒤에는 보안 규칙이 바꾸지 못하게 막는다
    @get:PropertyName("potType") @set:PropertyName("potType")
    var potType: String? = null,
    // 자주 쓰는 학습 목표 (#895). 필드가 없는 예전 화분은 빈 목록으로 읽는다
    // null이면 보안 규칙이 화분 생성을 거부하므로 nullable로 바꾸지 않는다
    @get:PropertyName("goalPresets") @set:PropertyName("goalPresets")
    var goalPresets: List<String> = emptyList()
)
