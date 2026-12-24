package com.a32b.plant.data.repository

import android.util.Log
import com.a32b.plant.core.util.safeRunCatching
import com.a32b.plant.data.firestore.WriteResult
import com.a32b.plant.data.firestore.asLoadResult
import com.a32b.plant.data.firestore.awaitServerWrite
import com.a32b.plant.data.mapper.toDomain
import com.a32b.plant.data.mapper.toDto
import com.a32b.plant.data.source.remote.community.CommunityRemoteDataSource
import com.a32b.plant.data.source.remote.community.ReactionRemoval
import com.a32b.plant.domain.error.AppError
import com.a32b.plant.domain.error.COMMENT_ALREADY_DELETED_MESSAGE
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
import com.a32b.plant.domain.repository.UserRepository
import com.a32b.plant.domain.result.Result
import com.a32b.plant.domain.type.ActivityType
import com.a32b.plant.core.extension.toLong
import com.a32b.plant.core.extension.toTimestamp
import com.a32b.plant.di.qualifier.ApplicationScope
import com.google.android.gms.tasks.Task
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.seconds

@Singleton
class CommunityRepositoryImpl @Inject constructor(
    private val communityRemoteDataSource: CommunityRemoteDataSource,
    private val userRepository: UserRepository,
    // 화면을 나가도 이어서 해야 하는 후속 쓰기용 (게시글 수정 뒤 activity 제목 수정, #641)
    @ApplicationScope private val applicationScope: CoroutineScope
): CommunityRepository {

    private val currentUid: String get() = userRepository.currentUser.value?.uid ?: ""

    override suspend fun loadPostPage(
        cursor: Long?,
        pageSize: Int,
        tagIds: List<String>,
        sharedOnly: Boolean
    ): Result<PostPage> = safeRunCatching {
        val cursorTs = cursor?.toTimestamp()
        val fetched = communityRemoteDataSource.loadPostPage(cursorTs, pageSize, tagIds, sharedOnly)
        val hasMore = fetched.size > pageSize
        val visible = if (hasMore) fetched.take(pageSize) else fetched
        val items = visible.map { it.toDomain(currentUid, emptyList()) }
        val nextCursor = if (hasMore) visible.lastOrNull()?.createdAt.toLong().takeIf { it != 0L } else null
        PostPage(items = items, nextCursor = nextCursor, hasMore = hasMore)
    }.fold(
        onSuccess = { Result.Success(it) },
        onFailure = { e ->
            Log.e("Community", "게시글 페이지 조회 실패", e)
            Result.Failure(handleError(e, "게시글 목록을 불러오지 못했어요."))
        }
    )

    override suspend fun getAllPosts(
        tagIds: List<String>,
        sharedOnly: Boolean
    ): Result<AllPosts> = safeRunCatching {
        val loaded = communityRemoteDataSource.loadAllPosts(tagIds, sharedOnly)
        AllPosts(
            posts = loaded.posts.map { it.toDomain(currentUid, emptyList()) },
            isFromCache = loaded.isFromCache
        )
    }.fold(
        onSuccess = { Result.Success(it) },
        onFailure = { e ->
            Log.e("Community", "전체 게시글 조회 실패", e)
            Result.Failure(handleError(e, "게시글 검색에 실패했어요."))
        }
    )

    override suspend fun getPostDetail(postId: String): Result<Post?> = safeRunCatching {
        communityRemoteDataSource.getPostDetail(postId)?.toDomain(currentUid, emptyList())
    }.fold(
        onSuccess = { Result.Success(it) },
        onFailure = { e ->
            Log.e("Community", "게시글 상세 조회 실패", e)
            Result.Failure(handleError(e, "게시글을 불러오지 못했어요."))
        }
    )

    override suspend fun getComments(postId: String): Result<List<Comment>> = safeRunCatching {
        communityRemoteDataSource.getComments(postId).map { it.toDomain() }
    }.fold(
        onSuccess = { Result.Success(it) },
        onFailure = { e ->
            Log.e("Community", "댓글 목록 조회 실패", e)
            Result.Failure(handleError(e, "댓글을 불러오지 못했어요."))
        }
    )

    override suspend fun getMyHiddenPost(postId: String): Result<HiddenPostContent?> = safeRunCatching {
        communityRemoteDataSource.getHiddenPost(postId)?.toDomain()
    }.fold(
        onSuccess = { Result.Success(it) },
        onFailure = { e ->
            Log.e("Community", "숨긴 게시글 원문 조회 실패", e)
            Result.Failure(handleError(e, "게시글을 불러오지 못했어요."))
        }
    )

    override suspend fun getMyHiddenComments(postId: String): Result<Map<String, String>> = safeRunCatching {
        communityRemoteDataSource.getHiddenComments(postId, currentUid).associate { it.commentId to it.original.content }
    }.fold(
        onSuccess = { Result.Success(it) },
        onFailure = { e ->
            Log.e("Community", "숨긴 댓글 원문 조회 실패", e)
            Result.Failure(handleError(e, "댓글을 불러오지 못했어요."))
        }
    )

    override suspend fun savePost(post: Post, activity: CommunityActivity): Result<PostCreateResult> {
        val creation = safeRunCatching {
            communityRemoteDataSource.savePost(post.toDto(), activity.toDto())
        }.getOrElse { e ->
            Log.e("Community", "게시글 등록 실패", e)
            return Result.Failure(handleError(e, SAVE_POST_ERROR_MESSAGE, isWrite = true))
        }

        // 쓰기는 이미 대기열에 올라갔다. 시간 안에 응답이 없어도(Pending) 연결되면 전송되므로 다시 보내지 않는다 (#641)
        return when (val write = creation.write.awaitServerWrite(WRITE_TIMEOUT)) {
            WriteResult.Confirmed -> Result.Success(PostCreateResult(creation.postId, SaveResult.Saved))
            WriteResult.Pending -> Result.Success(PostCreateResult(creation.postId, SaveResult.Pending))
            is WriteResult.Rejected -> {
                Log.e("Community", "게시글 등록 거부", write.error)
                Result.Failure(handleError(write.error, SAVE_POST_ERROR_MESSAGE, isWrite = true))
            }
        }
    }

    override suspend fun updatePost(isShared: Boolean, postId: String, title: String, content: String?, tag: Tag?): Result<SaveResult> {
        val write = safeRunCatching {
            communityRemoteDataSource.updatePost(isShared, postId, title, content, tag?.toDto())
        }.getOrElse { e ->
            Log.e("Community", "게시글 수정 실패", e)
            return Result.Failure(handleError(e, UPDATE_POST_ERROR_MESSAGE, isWrite = true))
        }

        // 응답을 기다린 결과(Pending 포함)와 상관없이 activity 제목도 바뀌어야 하므로, 게시글 쓰기가 서버에 반영된 뒤 앱 범위에서 이어서 수정한다
        updateActivityTitleAfter(write, postId, title)

        return when (val result = write.awaitServerWrite(WRITE_TIMEOUT)) {
            WriteResult.Confirmed -> Result.Success(SaveResult.Saved)
            WriteResult.Pending -> Result.Success(SaveResult.Pending)
            is WriteResult.Rejected -> {
                Log.e("Community", "게시글 수정 거부", result.error)
                Result.Failure(handleError(result.error, UPDATE_POST_ERROR_MESSAGE, isWrite = true))
            }
        }
    }

    /**
     * [postWrite]가 서버에 반영되면 게시글 activity의 제목을 바꾼다.
     * 화면 코루틴이 아니라 앱 범위에서 기다리므로 Pending으로 화면을 나가도 연결되면 이어서 실행된다.
     * 게시글 수정이 거부되면 실행하지 않는다. 연결 전에 앱 프로세스가 종료되면 실행되지 않는다 (게시글 수정은 대기열에 남아 반영됨).
     */
    private fun updateActivityTitleAfter(postWrite: Task<Void>, postId: String, title: String) {
        applicationScope.launch {
            safeRunCatching { postWrite.await() }
                .onFailure { return@launch }
            safeRunCatching { communityRemoteDataSource.updateActivityTitle(postId, title) }
                .onFailure { Log.e("Community", "activity title 업데이트 실패 (게시글은 수정됨): postId=$postId", it) }
        }
    }

    override suspend fun deletePost(postId: String, activityId: String): Result<Unit> {
        val commentActivityIds = safeRunCatching {
            communityRemoteDataSource.deletePost(postId)
        }.fold(
            onSuccess = { it },
            onFailure = { e ->
                Log.e("Community", "게시글 삭제 실패", e)
                return Result.Failure(handleError(e, "게시글 삭제에 실패했어요.", isWrite = true))
            }
        )

        // 내 게시글·내 댓글 activity만 바로 지워 내 활동 목록에 바로 반영한다.
        // 다른 사용자의 activity는 게시글이 지워진 뒤 보안 규칙상 지울 수 없어 함수 onPostDeleted가 지운다 (#980).
        // 여기서 실패해도 그 함수가 다시 지우므로 게시글 삭제는 성공으로 둔다
        commentActivityIds.forEach { commentActivityId ->
            safeRunCatching { communityRemoteDataSource.deleteActivity(commentActivityId) }
                .onFailure { Log.e("Community", "댓글 activity 삭제 실패 (게시글은 삭제됨): $commentActivityId", it) }
        }

        if (activityId.isNotEmpty()) {
            safeRunCatching { communityRemoteDataSource.deleteActivity(activityId) }
                .onFailure { Log.e("Community", "activity 삭제 실패 (게시글은 삭제됨): $activityId", it) }
        }

        return Result.Success(Unit)
    }

    override suspend fun toggleLike(postId: String, uid: String, title: String): Result<Boolean> {
        val wasLiked = safeRunCatching {
            communityRemoteDataSource.toggleLike(postId, uid)
        }.fold(
            onSuccess = { Result.Success(it) },
            onFailure = { e ->
                Log.e("Community", "좋아요 처리 실패", e)
                return Result.Failure(handleError(e, "좋아요 처리에 실패했어요.", isWrite = true))
            }
        ).let { (it as Result.Success).data }

        if (wasLiked) {
            safeRunCatching { communityRemoteDataSource.deleteActivityByType(uid, postId, ActivityType.LIKE) }
                .onFailure { Log.e("Community", "좋아요 activity 삭제 실패 (좋아요는 취소됨): postId=$postId", it) }
        } else {
            safeRunCatching { createActivityIfAbsent(CommunityActivity.like(uid = uid, title = title, targetId = postId)) }
                .onFailure { Log.e("Community", "좋아요 activity 생성 실패 (좋아요는 추가됨): postId=$postId", it) }
        }

        return Result.Success(wasLiked)
    }

    override suspend fun toggleBookmark(postId: String, uid: String, title: String): Result<Boolean> {
        val wasBookmarked = safeRunCatching {
            communityRemoteDataSource.toggleBookmark(postId, uid)
        }.fold(
            onSuccess = { Result.Success(it) },
            onFailure = { e ->
                Log.e("Community", "북마크 처리 실패", e)
                return Result.Failure(handleError(e, "북마크 처리에 실패했어요.", isWrite = true))
            }
        ).let { (it as Result.Success).data }

        if (wasBookmarked) {
            safeRunCatching { communityRemoteDataSource.deleteActivityByType(uid, postId, ActivityType.BOOKMARK) }
                .onFailure { Log.e("Community", "북마크 activity 삭제 실패 (북마크는 취소됨): postId=$postId", it) }
        } else {
            safeRunCatching { createActivityIfAbsent(CommunityActivity.bookmark(uid = uid, title = title, targetId = postId)) }
                .onFailure { Log.e("Community", "북마크 activity 생성 실패 (북마크는 추가됨): postId=$postId", it) }
        }

        return Result.Success(wasBookmarked)
    }

    // 이전 취소 때 activity 삭제가 실패해 남아 있던 activity가 있으면 새로 만들지 않음 — 다시 누를 때마다 중복이 쌓이는 것 방지
    // (남아 있던 activity를 그대로 쓰므로 '내 활동'에는 처음 눌렀던 시각으로 표시됨)
    private suspend fun createActivityIfAbsent(activity: CommunityActivity) {
        if (communityRemoteDataSource.hasActivityByType(activity.uid, activity.targetId, activity.type)) {
            Log.w("Community", "이미 남아 있는 ${activity.type} activity가 있어 생성 생략: postId=${activity.targetId}")
            return
        }
        communityRemoteDataSource.createActivity(activity)
    }

    override suspend fun removeLike(postId: String, uid: String): Result<Int?> =
        removeReaction(postId, uid, ActivityType.LIKE, label = "좋아요") {
            communityRemoteDataSource.removeLike(postId, uid)
        }

    override suspend fun removeBookmark(postId: String, uid: String): Result<Int?> =
        removeReaction(postId, uid, ActivityType.BOOKMARK, label = "북마크") {
            communityRemoteDataSource.removeBookmark(postId, uid)
        }

    // 좋아요/북마크 해제 공통 흐름 — type은 remove가 해제하는 대상과 반드시 같아야 함 (다르면 엉뚱한 activity가 지워짐)
    private suspend fun removeReaction(
        postId: String,
        uid: String,
        type: String,
        label: String,
        remove: suspend () -> ReactionRemoval
    ): Result<Int?> {
        val removal = safeRunCatching { remove() }
            .fold(
                onSuccess = { removal ->
                    if (!removal.removed) Log.w("Community", "이미 ${label}가 해제된 상태라 activity만 정리: postId=$postId")
                    removal
                },
                onFailure = { e ->
                    Log.e("Community", "$label 취소 실패", e)
                    return Result.Failure(handleError(e, "$label 취소에 실패했어요.", isWrite = true))
                }
            )

        // 해제가 멱등이므로 activity 삭제 실패는 실패로 돌려 재시도하게 함 (재시도해도 다시 좋아요/북마크되지 않음)
        return safeRunCatching { communityRemoteDataSource.deleteActivityByType(uid, postId, type) }
            .fold(
                onSuccess = { Result.Success(removal.countAfter) },
                onFailure = { e ->
                    Log.e("Community", "$label activity 삭제 실패 (${label}는 해제됨): postId=$postId", e)
                    Result.Failure(handleError(e, "$label 취소에 실패했어요.", isWrite = true))
                }
            )
    }

    override fun newCommentId(postId: String): String = communityRemoteDataSource.newCommentId(postId)

    override suspend fun addComment(postId: String, comment: Comment, activity: CommunityActivity): Result<Unit> = safeRunCatching {
        communityRemoteDataSource.addComment(postId, comment, activity)
    }.fold(
        onSuccess = { Result.Success(Unit) },
        onFailure = { e ->
            Log.e("Community", "댓글 등록 실패", e)
            Result.Failure(handleError(e, "댓글 등록에 실패했어요.", isWrite = true))
        }
    )

    override suspend fun updateComment(postId: String, commentId: String, newContent: String, activityId: String): Result<SaveResult> {
        val hasActivityId = activityId.isNotBlank()
        // 모든 댓글은 activityId를 가진다는 전제 — 깨지면 '내 활동' 문구가 갱신되지 않으므로 원인 추적용으로 남김
        if (!hasActivityId) Log.w("Community", "activityId가 비어 있어 댓글 본문만 수정: commentId=$commentId")

        // 주의: 아래 호출 전에 suspend 지점을 추가하면 화면 이탈(코루틴 취소) 시 batch가 SDK에 적재되지 못한다
        var write = sendCommentUpdate(postId, commentId, newContent, activityId.takeIf { hasActivityId })
        // 재시도 전에 이미 댓글이 존재함을 확인했다면 실패 후 같은 확인을 반복하지 않기 위한 표시
        var commentExistenceChecked = false

        // activity 문서가 이미 없으면 batch 전체가 실패한다. 보안 규칙이 resource.data를 참조하므로
        // NOT_FOUND가 아니라 PERMISSION_DENIED로 거절될 수 있어 둘 다 보정 대상 — 댓글 본문만이라도 수정되도록 재시도
        // (진짜 권한 없음이면 재시도도 같은 이유로 실패해 그대로 에러가 반환됨)
        // 한계: 재시도는 서버의 거절 응답을 받아야 실행된다. 제한 시간 안에 응답이 없어(Pending) 그대로 끝났거나
        //       저장 후 화면을 이탈한 뒤 연결이 복구되어 서버가 batch를 거절하면 재시도가 실행되지 않아
        //       수정이 반영되지 않는다 (activity 문서가 없는 댓글에 한함)
        if (hasActivityId && (write as? WriteResult.Rejected)?.error.isMissingOrDenied()) {
            // 댓글 자체가 이미 지워진 경우에도 같은 코드로 거절되므로, 재시도 전에 구분 (읽기는 규칙상 문서가 없어도 허용됨)
            if (isCommentGone(postId, commentId)) return commentGoneFailure(commentId)
            commentExistenceChecked = true

            Log.w("Community", "수정할 activity가 없어 댓글 본문만 수정: commentId=$commentId, activityId=$activityId")
            write = sendCommentUpdate(postId, commentId, newContent, null)
        }

        return when (write) {
            WriteResult.Confirmed -> Result.Success(SaveResult.Saved)
            WriteResult.Pending -> Result.Success(SaveResult.Pending)
            is WriteResult.Rejected -> {
                val e = write.error
                if (!commentExistenceChecked && e.isMissingOrDenied() && isCommentGone(postId, commentId)) {
                    return commentGoneFailure(commentId)
                }
                Log.e("Community", "댓글 수정 실패", e)
                Result.Failure(handleError(e, "댓글 수정에 실패했어요.", isWrite = true))
            }
        }
    }

    // 쓰기를 대기열에 올린 뒤 서버 응답을 제한 시간만큼만 기다린다. 쓰기를 만드는 중 바로 실패하면 거절과 같이 처리
    private suspend fun sendCommentUpdate(postId: String, commentId: String, newContent: String, activityId: String?): WriteResult =
        safeRunCatching {
            communityRemoteDataSource.updateComment(postId, commentId, newContent, activityId)
        }.fold(
            onSuccess = { it.awaitServerWrite(WRITE_TIMEOUT) },
            onFailure = { WriteResult.Rejected(it) }
        )

    // 존재 여부 확인 자체가 실패하면(네트워크 등) "사라졌다"고 단정하지 않고 false로 둠
    private suspend fun isCommentGone(postId: String, commentId: String): Boolean =
        safeRunCatching { communityRemoteDataSource.isCommentExist(postId, commentId) }.getOrNull() == false

    private fun commentGoneFailure(commentId: String): Result.Failure {
        Log.w("Community", "수정하려는 댓글이 이미 삭제됨: commentId=$commentId")
        return Result.Failure(AppError.Custom(COMMENT_ALREADY_DELETED_MESSAGE))
    }

    private fun Throwable?.isMissingOrDenied() =
        this is FirebaseFirestoreException && (
            code == FirebaseFirestoreException.Code.NOT_FOUND ||
                code == FirebaseFirestoreException.Code.PERMISSION_DENIED
            )

    override suspend fun deleteComment(postId: String, commentId: String): Result<Boolean> {
        var result = safeRunCatching {
            communityRemoteDataSource.deleteComment(postId, commentId, deleteActivity = true)
        }

        // 지울 activity 문서가 이미 없으면 보안 규칙(resource.data 참조)에 걸려 트랜잭션 전체가 거절될 수 있음
        // → 댓글 삭제가 막히지 않도록 activity 없이 한 번 더 시도 (진짜 권한 없음이면 재시도도 실패해 에러 반환)
        if (result.exceptionOrNull().isMissingOrDenied()) {
            Log.w("Community", "activity 삭제 포함 트랜잭션 실패 — 댓글만 삭제 재시도: commentId=$commentId", result.exceptionOrNull())
            result = safeRunCatching {
                communityRemoteDataSource.deleteComment(postId, commentId, deleteActivity = false)
            }
        }

        return result.fold(
            onSuccess = { Result.Success(it) },
            onFailure = { e ->
                Log.e("Community", "댓글 삭제 실패", e)
                Result.Failure(handleError(e, "댓글 삭제에 실패했어요.", isWrite = true))
            }
        )
    }

    override fun observeActivity(selected: String): Flow<Result<List<CommunityActivity>>> {
        if (currentUid.isEmpty()) {
            Log.e("CommunityRepository", "UID가 비어있어 활동 구독을 시작하지 않습니다.")
            return flowOf(Result.Failure(AppError.UnknownUser()))
        }
        return communityRemoteDataSource.observeActivity(uid = currentUid, selected)
            .map { dtos -> dtos.map { it.toDomain() } }
            .asLoadResult { e ->
                Log.e("CommunityRepository", "활동 구독 실패: ${e.message}", e)
                handleError(e, "활동 내역을 불러오지 못했어요.")
            }
    }

    override suspend fun deleteActivity(activityId: String): Result<Unit> = safeRunCatching {
        communityRemoteDataSource.deleteActivity(activityId)
    }.fold(
        onSuccess = { Result.Success(Unit)},
        onFailure = { e ->
            Log.e("Community", "커뮤니티 활동 삭제 실패", e)
            Result.Failure(handleError(e, "오류가 발생했어요.\n잠시 후 다시 시도해주세요."))

        }
    )


    override suspend fun deleteOrphanedActivity(activityId: String): Result<Unit> = safeRunCatching {
        communityRemoteDataSource.deleteActivity(activityId)
    }.fold(
        onSuccess = { Result.Success(Unit) },
        onFailure = { e ->
            if (e.isMissingOrDenied()) {
                // 다른 기기에서 먼저 지운 경우 — 없는 문서의 삭제는 보안 규칙(resource.data 참조)에 의해 PERMISSION_DENIED로 거절될 수 있음
                Log.w("Community", "이미 없는 activity라 삭제를 성공으로 처리: $activityId", e)
                Result.Success(Unit)
            } else {
                Log.e("Community", "고아 activity 삭제 실패", e)
                Result.Failure(handleError(e, "오류가 발생했어요.\n잠시 후 다시 시도해주세요."))
            }
        }
    )

    override suspend fun isPostExist(postId: String): Result<Boolean> = safeRunCatching {
        communityRemoteDataSource.isPostExist(postId)
    }.fold(
        onSuccess = { Result.Success(it)},
        onFailure = { e ->
            Log.e("Community", "게시물 존재 여부 조회 실패", e)
            Result.Failure(handleError(e, "오류가 발생했어요.\n잠시 후 다시 시도해주세요."))
        }
    )

    override suspend fun findCommentItByActivityId(postId: String, activityId: String): Result<String?> = safeRunCatching {
        communityRemoteDataSource.findCommentIdByActivityId(postId, activityId)
    }.fold(
        onSuccess = { Result.Success(it)},
        onFailure = { e ->
            Log.e("Community", "commentId 조회 실패", e)
            Result.Failure(handleError(e, "알 수 없는 오류가 발생했어요."))
        }
    )

    private fun handleError(e: Throwable, defaultMessage: String, isWrite: Boolean = false): AppError = when (e) {
        is AppError -> e   // 이미 AppError면 타입 보존 (UnknownUser 등이 Custom으로 뭉개지는 것 방지)
        is FirebaseFirestoreException -> when (e.code) {
            FirebaseFirestoreException.Code.UNAVAILABLE,
            FirebaseFirestoreException.Code.DEADLINE_EXCEEDED -> AppError.Network()

            FirebaseFirestoreException.Code.PERMISSION_DENIED -> AppError.Permission()

            else -> if (isWrite) AppError.Upload() else AppError.Custom(defaultMessage)
        }
        is IllegalArgumentException -> AppError.Unknown()
        else -> if (isWrite) AppError.Upload() else AppError.Custom(defaultMessage)
    }

    companion object {
        /** 게시글 등록·수정, 댓글 수정 제한 시간 — 화분 쓰기(PotRepositoryImpl.WRITE_TIMEOUT)와 같은 5초 (#641) */
        private val WRITE_TIMEOUT = 5.seconds
        private const val SAVE_POST_ERROR_MESSAGE = "게시글 등록에 실패했어요."
        private const val UPDATE_POST_ERROR_MESSAGE = "게시글 수정에 실패했어요."
    }
}
