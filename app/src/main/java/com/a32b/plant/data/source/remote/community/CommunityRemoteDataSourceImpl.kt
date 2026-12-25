package com.a32b.plant.data.source.remote.community

import android.util.Log
import com.a32b.plant.core.util.safeRunCatching
import com.a32b.plant.data.mapper.toDto
import com.a32b.plant.data.model.CommentDto
import com.a32b.plant.data.model.CommunityActivityDto
import com.a32b.plant.data.model.HiddenCommentDto
import com.a32b.plant.data.model.HiddenPostDto
import com.a32b.plant.data.model.PostDto
import com.a32b.plant.data.model.TagDto
import com.a32b.plant.domain.error.AppError
import com.a32b.plant.domain.model.Comment
import com.a32b.plant.domain.model.CommunityActivity
import com.a32b.plant.domain.type.ActivityType
import com.google.android.gms.tasks.Task
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Source
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CommunityRemoteDataSourceImpl @Inject constructor(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth
): CommunityRemoteDataSource {

    override suspend fun loadPostPage(
        cursor: Timestamp?,
        pageSize: Int,
        tagIds: List<String>,
        sharedOnly: Boolean
    ): List<PostDto> {
        var query: com.google.firebase.firestore.Query = db.collection("posts")
            .orderBy("createdAt", Query.Direction.DESCENDING)

        if (sharedOnly) {
            query = query.whereEqualTo("isShared", true)
        }
        if (tagIds.isNotEmpty()) {
            query = query.whereIn("tag.id", tagIds)
        }
        if (cursor != null) {
            query = query.startAfter(cursor)
        }
        query = query.limit((pageSize + 1).toLong())

        val snapshot = query.get().await()
        // isFromCache=true이면서 비어있음 → 오프라인 상태라 빈 캐시를 즉시 반환한 것
        // (온라인이면 isFromCache=false, 오프라인+데이터 있으면 isFromCache=true but not empty)
        if (snapshot.metadata.isFromCache && snapshot.isEmpty) throw AppError.Network()

        return snapshot.documents.mapNotNull { doc ->
            safeRunCatching { doc.toObject(PostDto::class.java, SERVER_TIMESTAMP_BEHAVIOR) }
                .onFailure { e -> Log.e("CommunityRemoteDS", "게시글 파싱 실패: ${doc.id}", e) }
                .getOrNull()
        }
    }

    override suspend fun loadAllPosts(
        tagIds: List<String>,
        sharedOnly: Boolean
    ): LoadAllPostsResult {
        var query: com.google.firebase.firestore.Query = db.collection("posts")
            .orderBy("createdAt", Query.Direction.DESCENDING)

        if (sharedOnly) {
            query = query.whereEqualTo("isShared", true)
        }
        if (tagIds.isNotEmpty()) {
            query = query.whereIn("tag.id", tagIds)
        }
        // limit 없음 → 전체 fetch

        val snapshot = query.get().await()
        if (snapshot.metadata.isFromCache && snapshot.isEmpty) throw AppError.Network()

        val posts = snapshot.documents.mapNotNull { doc ->
            safeRunCatching { doc.toObject(PostDto::class.java, SERVER_TIMESTAMP_BEHAVIOR) }
                .onFailure { e -> Log.e("CommunityRemoteDS", "게시글 파싱 실패: ${doc.id}", e) }
                .getOrNull()
        }
        return LoadAllPostsResult(posts = posts, isFromCache = snapshot.metadata.isFromCache)
    }

    override suspend fun getPostDetail(postId: String): PostDto? {
        return db.collection("posts").document(postId)
            .get()
            .await()
            .toObject(PostDto::class.java, SERVER_TIMESTAMP_BEHAVIOR)
    }

    override suspend fun getComments(postId: String): List<CommentDto> {
        return db.collection("posts").document(postId)
            .collection("comments")
            // 정렬 방식 : 최신이 맨 아래로 가게
            .orderBy("createdAt", Query.Direction.ASCENDING)
            .get()
            .await()
            .documents.mapNotNull { doc -> doc.toObject(CommentDto::class.java, SERVER_TIMESTAMP_BEHAVIOR) }
    }

    override suspend fun getHiddenPost(postId: String): HiddenPostDto? =
        db.collection("moderation").document(postId)
            .get()
            .await()
            .toObject(HiddenPostDto::class.java)

    // authorId 조건이 없으면 규칙(본인 것만)이 조회 전체를 거부한다
    override suspend fun getHiddenComments(postId: String, uid: String): List<HiddenCommentDto> =
        db.collection("moderation").document(postId)
            .collection("hiddenComments")
            .whereEqualTo("authorId", uid)
            .get()
            .await()
            .documents.mapNotNull { doc -> doc.toObject(HiddenCommentDto::class.java) }

    override fun savePost(post: PostDto, activity: CommunityActivityDto): PostCreateWrite {
        val postRef = db.collection("posts").document()
        val activityRef = db.collection("activities").document()

        val postWithAct = post.copy(activityId = activityRef.id)
        val activityWithPost = activity.copy(targetId = postRef.id)

        val write = db.runBatch { batch ->
            batch.set(postRef, postWithAct)
            batch.set(activityRef, activityWithPost)
        }

        return PostCreateWrite(postId = postRef.id, write = write)
    }

    override fun updatePost(isShared: Boolean, postId: String, title: String, content: String?, tag: TagDto?): Task<Void> =
        if (isShared) {
            // 공유 글은 태그·학습 기록을 바꾸지 않고 제목과 추가 내용(content)만 수정한다 (#729)
            db.collection("posts").document(postId)
                .update(
                    "title", title,
                    "content", content,
                    "updatedAt", Timestamp.now()
                )
        } else {
            db.collection("posts").document(postId)
                .update(
                    "title", title,
                    "content", content,
                    "tag", tag,
                    "updatedAt", Timestamp.now() // createdAt은 최초 작성 시점 그대로 유지
                )
        }

    override suspend fun deletePost(postId: String): List<String> {
        val postRef = db.collection("posts").document(postId)
        val authorId = postRef.get().await().getString("author.id")
        val comments = postRef.collection("comments").get().await()

        // 작성자 본인 댓글의 activity만 돌려준다 (#980). 남의 댓글·좋아요·북마크 activity는 게시글이 지워진 뒤
        // 보안 규칙상 지울 수 없어(작성자 확인용 게시글 문서가 없음) 함수 onPostDeleted가 지운다
        val commentActivityIds = comments.documents
            .filter { authorId != null && it.getString("user.uid") == authorId }
            .mapNotNull { it.getString("activityId")?.takeIf { id -> id.isNotEmpty() } }

        // 댓글이 500개를 넘어도 나누지 않고 batch 하나로 지운다 (#983). Firestore의 쓰기 500건 한도는 2023-03에 없어졌고,
        // 나누면 중간에 실패했을 때 댓글만 일부 사라진 게시글이 남을 수 있다
        db.runBatch { batch ->
            comments.documents.forEach { commentDoc -> batch.delete(commentDoc.reference) }
            batch.delete(postRef)
        }.await()

        return commentActivityIds
    }

    override suspend fun toggleLike(postId: String, uid: String): Boolean {
        val postRef = db.collection("posts").document(postId)

        // 트랜잭션 안에서 likedBy를 직접 읽어 좋아요/취소 방향을 서버가 자체 결정
        // → 다른 기기에서 상태가 바뀌어도 잘못된 방향으로 flip되지 않음
        return db.runTransaction { txn ->
            val snapshot = txn.get(postRef)
            @Suppress("UNCHECKED_CAST")
            val likedBy = (snapshot.get("likedBy") as? List<String>) ?: emptyList()
            val already = uid in likedBy

            if (already) {
                txn.update(postRef, mapOf(
                    "likedBy" to FieldValue.arrayRemove(uid),
                    "likeCount" to FieldValue.increment(-1L)
                ))
            } else {
                txn.update(postRef, mapOf(
                    "likedBy" to FieldValue.arrayUnion(uid),
                    "likeCount" to FieldValue.increment(1L)
                ))
            }
            already
        }.await()
    }

    private fun commentsRef(postId: String) = db.collection("posts").document(postId).collection("comments")

    // document()는 서버에 묻지 않고 기기에서 무작위 ID를 만든다
    override fun newCommentId(postId: String): String = commentsRef(postId).document().id

    override suspend fun addComment(postId: String, comment: Comment, activity: CommunityActivity) {
        // 등록 중 표시와 같은 ID로 만든다 — 화면이 서버 시각을 기기 시각과 비교하지 않고 ID로 같은 댓글을 찾는다 (#624)
        val commentRef = if (comment.commentId.isBlank()) commentsRef(postId).document() else commentsRef(postId).document(comment.commentId)
        val activityRef = db.collection("activities").document()

        val commentWithAct = comment.copy(activityId = activityRef.id, commentId = commentRef.id)
        val activityWithCo = activity.copy(targetId = postId, commentId = commentRef.id)

        // commentCount는 쓰지 않는다 — 댓글 생성 트리거(functions)가 댓글 수를 세어 저장 (#528)
        // 삭제된 게시글에 댓글을 다는 것은 보안 규칙(게시글 exists 확인)이 거부한다
        db.runBatch { batch ->
            batch.set(commentRef, commentWithAct.toDto())
            batch.set(activityRef, activityWithCo.toDto())
        }.await()
    }

    override fun updateComment(postId: String, commentId: String, newContent: String, activityId: String?): Task<Void> {
        val commentRef = db.collection("posts").document(postId)
            .collection("comments").document(commentId)

        if (activityId == null) {
            return commentRef.update("content", newContent)
        }

        // 본문과 activity를 한 번의 batch로 묶음 — commit 시점에 SDK 로컬 큐에 원자적으로 적재되므로
        // 기다리는 도중 코루틴이 취소되거나(화면 이탈) 프로세스가 종료돼도 두 문서가 함께 반영된다
        // 주의: 호출부(Repository·ViewModel)는 이 함수 호출 전에 suspend 지점이 없다는 전제 위에서 이탈에 안전하다.
        //       앞에 withContext/조회/ensureCurrentUser 같은 중단점을 추가하면 이탈 시 쓰기가 통째로 누락될 수 있다
        return db.runBatch { batch ->
            batch.update(commentRef, "content", newContent)
            batch.update(db.collection("activities").document(activityId), "comment", newContent)
        }
    }

    override suspend fun deleteComment(postId: String, commentId: String, deleteActivity: Boolean): Boolean {
        val commentRef = db.collection("posts").document(postId)
            .collection("comments").document(commentId)
        // exists() 체크 → delete()를 트랜잭션으로 묶어 TOCTOU 방지 (이미 지워진 댓글이면 false)
        // commentCount는 쓰지 않는다 — 댓글 삭제 트리거(functions)가 댓글 수를 다시 세어 저장 (#528)
        // activity 삭제도 같은 트랜잭션에 포함 — 트랜잭션은 await() 취소와 무관하게 SDK에서 끝까지 실행되므로
        // 화면 이탈로 코루틴이 취소돼도 댓글만 지워지고 activity가 남는 상태가 생기지 않는다
        return db.runTransaction { txn ->
            val commentSnapshot = txn.get(commentRef)
            if (!commentSnapshot.exists()) return@runTransaction false

            val actId = commentSnapshot.getString("activityId")
            txn.delete(commentRef)
            if (deleteActivity && !actId.isNullOrEmpty()) {
                txn.delete(db.collection("activities").document(actId))
            }
            true
        }.await()
    }

    override suspend fun updateActivityTitle(postId: String, title: String) {
        // 게시글 문서에 저장된 activityId로 바로 수정한다 (#641)
        // 다시 연결된 직후에는 게시글 쓰기 응답이 먼저 오고 아직 오프라인 판정일 수 있어, activities 조회는 기기 캐시만 본다.
        // 캐시에 activity가 없으면 빈 결과로 끝나 제목이 바뀌지 않으므로 조회 대신 문서 ID를 쓴다.
        // 게시글 문서는 방금 수정해 기기에 있으므로 이 읽기는 오프라인 판정이어도 결과가 나온다
        val postSnapshot = db.collection("posts").document(postId).get().await()
        val activityId = postSnapshot.getString("activityId")
        // 제목도 넘겨받은 값보다 문서 값을 쓴다. 응답 지연 중 연달아 수정하면 이 함수가 수정마다 따로 실행되고
        // 실행 순서가 뒤바뀔 수 있는데, 문서 값(아직 보내지 않은 내 쓰기 포함)을 쓰면 어느 쪽이 나중에 끝나도 최신 제목으로 맞춰진다
        val latestTitle = postSnapshot.getString("title") ?: title
        val activityRef = if (!activityId.isNullOrEmpty()) {
            db.collection("activities").document(activityId)
        } else {
            // activityId가 없는 예전 게시글
            db.collection("activities")
                .whereEqualTo("targetId", postId)
                .whereEqualTo("type", ActivityType.POST)
                .get()
                .await()
                .documents
                .firstOrNull()?.reference
        }
        activityRef?.update("title", latestTitle)?.await()
    }

    override fun observeActivity(uid: String, selected: String): Flow<List<CommunityActivityDto>> = callbackFlow {
        val listener = db.collection("activities")
            .whereEqualTo("uid", uid)
            .whereEqualTo("type", selected)
            .orderBy("createAt", Query.Direction.DESCENDING)
            .addSnapshotListener { snapshots, exception ->
                if (exception != null){
                    Log.e("커뮤니티 활동", "구독 종료", exception)
                    close(exception)
                    return@addSnapshotListener
                }

                val activities = snapshots?.documents?.mapNotNull { doc ->
                    safeRunCatching { doc.toObject(CommunityActivityDto::class.java, SERVER_TIMESTAMP_BEHAVIOR) }.getOrNull()
                } ?: emptyList()

                trySend(activities)
            }

        awaitClose { listener.remove() }

    }

    override suspend fun deleteActivity(activityId: String) {
        db.collection("activities")
            .document(activityId)
            .delete()
            .await()
    }

    override suspend fun deleteActivityByType(uid: String, targetId: String, type: String) {
        db.collection("activities")
            .whereEqualTo("uid", uid)
            .whereEqualTo("targetId", targetId)
            .whereEqualTo("type", type)
            .get()
            .await()
            .documents
            .forEach { it.reference.delete().await() }
    }

    override suspend fun hasActivityByType(uid: String, targetId: String, type: String): Boolean =
        !db.collection("activities")
            .whereEqualTo("uid", uid)
            .whereEqualTo("targetId", targetId)
            .whereEqualTo("type", type)
            .limit(1)
            .get()
            .await()
            .isEmpty

    override suspend fun createActivity(activity: CommunityActivity) {
        db.collection("activities").add(activity.toDto()).await()
    }

    override suspend fun toggleBookmark(postId: String, uid: String): Boolean {
        val postRef = db.collection("posts").document(postId)

        return db.runTransaction { txn ->
            val snapshot = txn.get(postRef)
            @Suppress("UNCHECKED_CAST")
            val bookmarkedBy = (snapshot.get("bookmarkedBy") as? List<String>) ?: emptyList()
            val already = uid in bookmarkedBy

            if (already) {
                txn.update(postRef, mapOf(
                    "bookmarkedBy" to FieldValue.arrayRemove(uid),
                    "bookmarkCount" to FieldValue.increment(-1L)
                ))
            } else {
                txn.update(postRef, mapOf(
                    "bookmarkedBy" to FieldValue.arrayUnion(uid),
                    "bookmarkCount" to FieldValue.increment(1L)
                ))
            }
            already
        }.await()
    }

    override suspend fun removeLike(postId: String, uid: String): ReactionRemoval =
        removeUidFromPost(postId, uid, arrayField = "likedBy", countField = "likeCount")

    override suspend fun removeBookmark(postId: String, uid: String): ReactionRemoval =
        removeUidFromPost(postId, uid, arrayField = "bookmarkedBy", countField = "bookmarkCount")

    // 트랜잭션 안에서 배열을 읽어 uid가 있을 때만 배열 제거 + 카운트 감소를 함께 반영
    // → 이미 해제된 상태면 post 문서에 쓰지 않으므로 카운트가 어긋나거나 다시 추가되는 일이 없음
    // 트랜잭션이 읽은 카운트로 해제 후 값을 함께 돌려준다 — 목록 화면이 다시 불러오지 않고 바로 고칠 수 있게 (#712)
    private suspend fun removeUidFromPost(postId: String, uid: String, arrayField: String, countField: String): ReactionRemoval {
        val postRef = db.collection("posts").document(postId)

        return db.runTransaction { txn ->
            val snapshot = txn.get(postRef)
            if (!snapshot.exists()) return@runTransaction ReactionRemoval(removed = false, countAfter = null)
            val count = (snapshot.getLong(countField) ?: 0L).toInt()
            @Suppress("UNCHECKED_CAST")
            val uids = (snapshot.get(arrayField) as? List<String>) ?: emptyList()
            if (uid !in uids) return@runTransaction ReactionRemoval(removed = false, countAfter = count)

            txn.update(postRef, mapOf(
                arrayField to FieldValue.arrayRemove(uid),
                countField to FieldValue.increment(-1L)
            ))
            ReactionRemoval(removed = true, countAfter = (count - 1).coerceAtLeast(0))
        }.await()
    }

    override suspend fun findCommentIdByActivityId(postId: String, activityId: String): String? {
        val snapshot = db.collection("posts").document(postId)
            .collection("comments")
            .whereEqualTo("activityId", activityId)
            .limit(1)
            .get()
            .await()
        return snapshot.documents.firstOrNull()?.id
    }

    // 서버 조회 강제: 오프라인이면 UNAVAILABLE로 바로 실패시켜, 뒤이은 삭제(쓰기)가 서버 응답을 무한 대기하지 않게 함
    // (캐시 조회를 허용하면 오프라인에서도 통과 → 쓰기 await()가 온라인 복귀 전까지 끝나지 않아 로딩이 풀리지 않음)
    override suspend fun isPostExist(postId: String): Boolean = db.collection("posts").document(postId).get(Source.SERVER).await().exists()

    override suspend fun isCommentExist(postId: String, commentId: String): Boolean =
        db.collection("posts").document(postId).collection("comments").document(commentId).get().await().exists()

    private companion object {
        // 작성 시각(게시글·댓글 createdAt #624, 내 활동 createAt #625)은 서버 시각이라 서버 반영 전에는 로컬 값이 null이다
        // 반영 전 글·댓글·활동도 목록·상세에 시각이 보이도록 기기에서 추정한 값(쓰기를 만든 시각)으로 읽는다. 반영된 뒤에는 서버 값
        val SERVER_TIMESTAMP_BEHAVIOR = DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
    }
}
