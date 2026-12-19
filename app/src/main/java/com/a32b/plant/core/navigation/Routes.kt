package com.a32b.plant.core.navigation

import com.a32b.plant.domain.type.PotType
import kotlinx.serialization.Serializable

@Serializable
sealed interface Routes {
    @Serializable data object SignIn: Routes
    @Serializable data object HomeMain: Routes
    @Serializable data object NewBornTree: Routes
    @Serializable data object CommunityList: Routes
    @Serializable data object Mypage: Routes
    @Serializable data object FeedbackMenu : Routes
    @Serializable data object TermsAndPolicies : Routes
    @Serializable data object AccountManage : Routes
    @Serializable data object OpenSourceLicense : Routes
    @Serializable data object BlockedUsers : Routes
    @Serializable data object CommunityActivity: Routes
    // 상점 (#890) — 홈 상단 상점 아이콘
    @Serializable data object Shop : Routes

    @Serializable data class StudyPlanDetail(val potId: String) : Routes
    // 자주 쓰는 목표 (#895) — 화분 상세 상단바 아이콘
    @Serializable data class GoalPresets(val potId: String) : Routes
    // potType: 화분 종류 id (#889). 기본값은 업데이트 전에 저장된 SavedStateHandle(프로세스 복원)에 이 필드가 없어도 읽히게 하려는 것
    @Serializable data class Studying(val potId: String, val tagId: String, val tagName: String, val title: String, val level: String, val potType: String = PotType.DEFAULT_ID): Routes
    // completed 기본값은 의도적으로 유지: 구버전에서 저장된 SavedStateHandle(프로세스 복원)에는 이 필드가 없어서,
    // 기본값을 빼면 앱 업데이트 직후 역직렬화 실패로 크래시할 수 있음
    // sessionId: 보상 지급 상태를 구독할 학습 기록 ID, isSavePending: 오프라인 등으로 서버 반영을 확인하지 못함 (#453)
    @Serializable data class StudyResult(val timestamp: String, val tag: String,val title: String, val log: List<String>, val completed: List<Boolean> = emptyList(), val time: Long, val potId: String, val level: String, val sessionId: String = "", val isSavePending: Boolean = false, val potType: String = PotType.DEFAULT_ID ) : Routes

    @Serializable data class CommunityPost(val postId: String? = null, val potId: String? = null, val tagId: String? = null, val tagName: String? = null, val title: String? = null, val studyLogIds: List<String>? = emptyList()) : Routes
    @Serializable data class CommunityDetail(val postId: String) : Routes
    @Serializable data object PotList : Routes

    @Serializable data object Report : Routes
    @Serializable data object BugReport : Routes
    @Serializable data object ImprovementSuggestion : Routes

}
