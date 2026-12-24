package com.a32b.plant.fake

import com.a32b.plant.domain.error.AppError
import com.a32b.plant.domain.model.AllPosts
import com.a32b.plant.domain.model.Comment
import com.a32b.plant.domain.model.CommunityActivity
import com.a32b.plant.domain.model.HiddenPostContent
import com.a32b.plant.domain.model.Post
import com.a32b.plant.domain.model.PostCreateResult
import com.a32b.plant.domain.model.PostPage
import com.a32b.plant.domain.model.SaveResult
import com.a32b.plant.domain.model.Tag
import com.a32b.plant.domain.repository.CommunityRepository
import com.a32b.plant.domain.result.Result
import com.a32b.plant.domain.result.map
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/**
 * 테스트 공용 [CommunityRepository]. '내 활동'의 조회와 게시글·좋아요·북마크 삭제에 쓰는 함수만 결과를 바꿀 수 있고,
 * 나머지 함수(내 활동의 댓글 삭제에 쓰는 함수 포함)는 호출되면 실패한다.
 * 게시글 상세·댓글 조회는 [postDetailResult]·[commentsResult]를 넣었을 때만 쓸 수 있다 (넣지 않으면 호출 시 실패).
 * [deletePostGate]를 넣으면 게시글 삭제는 게이트가 완료될 때까지 끝나지 않는다 (응답 대기 재현).
 * [pendingActivityTypes]에 넣은 유형은 내 활동 목록을 구독해도 목록이 오지 않는다 (탭 로딩 대기 재현).
 * [endedActivityTypes]에 넣은 유형은 구독하면 목록을 보내지 않고 바로 끝난다.
 * [failedActivityTypes]에 넣은 유형은 구독하면 실패를 한 번 보내고 끝난다 (첫 목록 전 구독 실패 재현, #873).
 * [activityDelayMillis]를 넣으면 내 활동 목록은 구독하고 그만큼 지난 뒤에 처음 온다 (느린 응답 재현, 테스트 시계 기준).
 * 커뮤니티 목록의 페이지·검색 전체 조회는 [postPageResult]·[allPostsResult]를 넣었을 때만 쓸 수 있다.
 * 페이지·검색 전체 조회를 부른 조건은 [postPageRequests]·[allPostsRequests]에 쌓인다.
 * [allPostsGate]·[postPageGate]를 넣으면 검색 전체 조회·페이지 조회는 게이트가 완료될 때까지 끝나지 않는다 (응답 대기 재현).
 * 새 댓글 ID는 "comment1", "comment2"… 순서로 만든다. 댓글 등록은 [addCommentResult]를 넣었을 때만 쓸 수 있고,
 * 보낸 댓글은 [addedComments]에 쌓인다. [addCommentGate]를 넣으면 등록은 게이트가 완료될 때까지 끝나지 않는다.
 */
class FakeCommunityRepository(
    var isPostExistResult: Result<Boolean> = Result.Success(true),
    var deletePostResult: Result<Unit> = Result.Success(Unit),
    var removeLikeResult: Result<Int?> = Result.Success(0),
    var removeBookmarkResult: Result<Int?> = Result.Success(0),
    var deleteActivityResult: Result<Unit> = Result.Success(Unit),
    var deletePostGate: CompletableDeferred<Unit>? = null,
    var postDetailResult: Result<Post?>? = null,
    var commentsResult: Result<List<Comment>>? = null,
    val activities: MutableStateFlow<List<CommunityActivity>> = MutableStateFlow(emptyList()),
    var pendingActivityTypes: Set<String> = emptySet(),
    var postPageResult: Result<PostPage>? = null,
    var allPostsResult: Result<List<Post>>? = null,
    var allPostsGate: CompletableDeferred<Unit>? = null,
    var postPageGate: CompletableDeferred<Unit>? = null,
    var activityDelayMillis: Long = 0L,
    var endedActivityTypes: Set<String> = emptySet(),
    var failedActivityTypes: Set<String> = emptySet()
) : CommunityRepository {

    val deletedPostIds = mutableListOf<String>()
    val removedLikePostIds = mutableListOf<String>()
    /** 게시글별 좋아요 해제 결과 (일부만 실패하는 경우 재현). 없는 게시글은 [removeLikeResult]를 쓴다 */
    var removeLikeResultByPostId: Map<String, Result<Int?>> = emptyMap()
    /** 넣으면 좋아요 해제는 게이트가 완료될 때까지 끝나지 않는다 (응답 대기 재현) */
    var removeLikeGate: CompletableDeferred<Unit>? = null
    val removedBookmarkPostIds = mutableListOf<String>()
    val deletedActivityIds = mutableListOf<String>()
    /** true면 검색 전체 조회가 서버 대신 기기에 저장된 글로 응답한 것으로 한다 (오프라인 재현, #837) */
    var allPostsFromCache = false
    /** 검색 전체 조회를 부른 조건 (부른 순서대로) */
    val allPostsRequests = mutableListOf<AllPostsRequest>()

    data class AllPostsRequest(val tagIds: List<String>, val sharedOnly: Boolean)
    /** 페이지 조회를 부른 조건 (부른 순서대로). 커뮤니티 목록은 Dispatchers.IO에서 부르므로 다른 스레드에서 쌓인다 */
    val postPageRequests: MutableList<PostPageRequest> = java.util.Collections.synchronizedList(mutableListOf())

    data class PostPageRequest(val cursor: Long?, val tagIds: List<String>, val sharedOnly: Boolean)

    override suspend fun isPostExist(postId: String): Result<Boolean> = isPostExistResult

    override suspend fun deletePost(postId: String, activityId: String): Result<Unit> {
        deletedPostIds += postId
        deletePostGate?.await()
        return deletePostResult
    }

    override suspend fun removeLike(postId: String, uid: String): Result<Int?> {
        removedLikePostIds += postId
        removeLikeGate?.await()
        return removeLikeResultByPostId[postId] ?: removeLikeResult
    }

    override suspend fun removeBookmark(postId: String, uid: String): Result<Int?> {
        removedBookmarkPostIds += postId
        return removeBookmarkResult
    }

    override suspend fun deleteActivity(activityId: String): Result<Unit> {
        deletedActivityIds += activityId
        return deleteActivityResult
    }

    override suspend fun loadPostPage(cursor: Long?, pageSize: Int, tagIds: List<String>, sharedOnly: Boolean): Result<PostPage> {
        postPageRequests += PostPageRequest(cursor, tagIds, sharedOnly)
        val result = postPageResult ?: unused()
        postPageGate?.await()
        return result
    }
    override suspend fun getAllPosts(tagIds: List<String>, sharedOnly: Boolean): Result<AllPosts> {
        allPostsRequests += AllPostsRequest(tagIds, sharedOnly)
        val result = allPostsResult ?: unused()
        val isFromCache = allPostsFromCache
        allPostsGate?.await()
        return result.map { AllPosts(posts = it, isFromCache = isFromCache) }
    }
    override suspend fun getPostDetail(postId: String): Result<Post?> = postDetailResult ?: unused()
    override suspend fun getComments(postId: String): Result<List<Comment>> = commentsResult ?: unused()

    /** 숨긴 내 글·댓글의 원래 내용 (#635) — 넣지 않으면 호출 시 실패 (숨긴 내 것이 없으면 부르지 않아야 한다) */
    var myHiddenPostResult: Result<HiddenPostContent?>? = null
    var myHiddenCommentsResult: Result<Map<String, String>>? = null
    override suspend fun getMyHiddenPost(postId: String): Result<HiddenPostContent?> = myHiddenPostResult ?: unused()
    override suspend fun getMyHiddenComments(postId: String): Result<Map<String, String>> = myHiddenCommentsResult ?: unused()
    /** savePost 결과 — 넣지 않으면 호출 시 실패 */
    var savePostResult: Result<PostCreateResult>? = null

    /** savePost로 보낸 글 (보낸 순서대로) */
    val savedPosts = mutableListOf<Post>()

    /** updatePost 결과 — 넣지 않으면 호출 시 실패 */
    var updatePostResult: Result<SaveResult>? = null

    /** updatePost로 보낸 제목 (보낸 순서대로) */
    val updatedPostTitles = mutableListOf<String>()

    override suspend fun savePost(post: Post, activity: CommunityActivity): Result<PostCreateResult> {
        val result = savePostResult ?: unused()
        savedPosts += post
        return result
    }
    override suspend fun updatePost(isShared: Boolean, postId: String, title: String, content: String?, tag: Tag?): Result<SaveResult> {
        val result = updatePostResult ?: unused()
        updatedPostTitles += title
        return result
    }
    // 좋아요·북마크할 때 내 활동에 남기려고 넘긴 제목 (#635)
    val reactionTitles = mutableListOf<String>()
    override suspend fun toggleLike(postId: String, uid: String, title: String): Result<Boolean> {
        reactionTitles += title
        return Result.Success(false)
    }
    override suspend fun toggleBookmark(postId: String, uid: String, title: String): Result<Boolean> {
        reactionTitles += title
        return Result.Success(false)
    }
    private var commentIdCount = 0
    override fun newCommentId(postId: String): String = "comment${++commentIdCount}"

    /** addComment 결과 — 넣지 않으면 호출 시 실패 */
    var addCommentResult: Result<Unit>? = null
    var addCommentGate: CompletableDeferred<Unit>? = null

    /** addComment로 보낸 댓글 (보낸 순서대로) */
    val addedComments = mutableListOf<Comment>()

    override suspend fun addComment(postId: String, comment: Comment, activity: CommunityActivity): Result<Unit> {
        val result = addCommentResult ?: unused()
        addedComments += comment
        addCommentGate?.await()
        return result
    }
    override suspend fun updateComment(postId: String, commentId: String, newContent: String, activityId: String): Result<SaveResult> = unused()
    override suspend fun deleteComment(postId: String, commentId: String): Result<Boolean> = unused()
    override fun observeActivity(selected: String): Flow<Result<List<CommunityActivity>>> =
        if (selected in pendingActivityTypes) flow { awaitCancellation() }
        else if (selected in endedActivityTypes) emptyFlow()
        else if (selected in failedActivityTypes) flowOf(Result.Failure(AppError.Permission()))
        else flow {
            delay(activityDelayMillis)
            emitAll(activities.map { list -> Result.Success(list.filter { it.type == selected }) })
        }
    override suspend fun deleteOrphanedActivity(activityId: String): Result<Unit> = unused()
    override suspend fun findCommentItByActivityId(postId: String, activityId: String): Result<String?> = unused()

    private fun unused(): Nothing = error("Unused")
}
