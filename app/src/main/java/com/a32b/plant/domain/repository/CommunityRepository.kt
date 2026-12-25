package com.a32b.plant.domain.repository

import com.a32b.plant.domain.model.AllPosts
import com.a32b.plant.domain.model.Comment
import com.a32b.plant.domain.model.CommunityActivity
import com.a32b.plant.domain.model.HiddenPostContent
import com.a32b.plant.domain.model.Post
import com.a32b.plant.domain.model.PostCreateResult
import com.a32b.plant.domain.model.PostPage
import com.a32b.plant.domain.model.SaveResult
import com.a32b.plant.domain.model.Tag
import com.a32b.plant.domain.result.Result
import kotlinx.coroutines.flow.Flow

interface CommunityRepository {

    // 글 목록은 커서 기반 페이지네이션 (단건 조회 + pull-to-refresh로 정책 통일)
    suspend fun loadPostPage(
        cursor: Long?,
        pageSize: Int,
        tagIds: List<String>,
        sharedOnly: Boolean
    ): Result<PostPage>

    // 검색용: 전체 로드 (클라이언트 contains 필터 전용)
    suspend fun getAllPosts(
        tagIds: List<String>,
        sharedOnly: Boolean
    ): Result<AllPosts>

    // 상세/댓글은 단건 조회 (pull-to-refresh로 갱신, read 비용/복잡도 절감)
    suspend fun getPostDetail(postId: String): Result<Post?>
    suspend fun getComments(postId: String): Result<List<Comment>>
    /** 내 숨긴 게시글의 원래 내용 (#635). 작성자 본인만 받을 수 있다 */
    suspend fun getMyHiddenPost(postId: String): Result<HiddenPostContent?>
    /** 이 게시글에 내가 남긴 숨긴 댓글의 원래 내용 (#635). commentId → 내용 */
    suspend fun getMyHiddenComments(postId: String): Result<Map<String, String>>

    // 등록·수정은 서버 응답을 제한 시간만큼만 기다린다. 시간 안에 응답이 없으면 SaveResult.Pending (#641)
    suspend fun savePost(post: Post, activity: CommunityActivity): Result<PostCreateResult>
    suspend fun updatePost(isShared: Boolean, postId: String, title: String, content: String?, tag: Tag?): Result<SaveResult>
    suspend fun deletePost(postId: String, activityId: String): Result<Unit>

    suspend fun toggleLike(postId: String, uid: String, title: String): Result<Boolean>
    suspend fun toggleBookmark(postId: String, uid: String, title: String): Result<Boolean>
    /**
     * '내 활동' 삭제용 해제 — 이미 해제된 상태여도 activity만 정리하고 성공. activity 삭제 실패도 Failure로 반환
     * 성공 값은 해제 후 좋아요/북마크 수 (이미 해제돼 있었으면 지금 값). 게시글 문서가 없으면 null
     */
    suspend fun removeLike(postId: String, uid: String): Result<Int?>
    suspend fun removeBookmark(postId: String, uid: String): Result<Int?>

    /** 새 댓글 ID (기기에서 만듦, 네트워크 없음). 등록 중 댓글과 저장되는 댓글을 같은 ID로 맞추는 데 쓴다 (#624) */
    fun newCommentId(postId: String): String
    /** [comment]의 commentId로 댓글을 만든다 (비어 있으면 새 ID) */
    suspend fun addComment(postId: String, comment: Comment, activity: CommunityActivity): Result<Unit>
    suspend fun updateComment(postId: String, commentId: String, newContent: String, activityId: String): Result<SaveResult>
    /** 성공 시 이번 호출이 실제로 댓글을 지웠으면 true, 이미 없던 댓글(다른 곳에서 먼저 삭제)이면 false */
    suspend fun deleteComment(postId: String, commentId: String): Result<Boolean>

    /**
     * 내 활동 목록 구독. 예외는 보내지 않는다 (#873):
     * 목록을 한 번도 받지 못하고 실패하면(로그인 정보 없음 포함) [Result.Failure]를 한 번 보내고 끝나며, 받은 뒤 끊기면 그대로 끝난다
     */
    fun observeActivity(selected: String): Flow<Result<List<CommunityActivity>>>
    suspend fun deleteActivity(activityId : String): Result<Unit>
    /** 연결된 댓글이 이미 없는 activity 정리용 — 이미 지워진 문서라 거절돼도 목적(activity 제거)이 달성된 것으로 보고 성공 처리 */
    suspend fun deleteOrphanedActivity(activityId: String): Result<Unit>

    suspend fun findCommentItByActivityId(postId : String, activityId: String) : Result<String?>
    suspend fun isPostExist(postId: String) : Result<Boolean>
}
