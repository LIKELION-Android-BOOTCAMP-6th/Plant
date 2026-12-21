package com.a32b.plant.domain.usecase.community

import com.a32b.plant.domain.model.Comment
import com.a32b.plant.domain.model.CommentUser
import com.a32b.plant.domain.model.CommunityActivity
import com.a32b.plant.domain.repository.CommunityRepository
import com.a32b.plant.domain.result.Result
import com.a32b.plant.domain.usecase.session.EnsureCurrentUserUseCase
import javax.inject.Inject

class AddCommentUseCase @Inject constructor(
    private val repository: CommunityRepository,
    private val ensureCurrentUserUseCase: EnsureCurrentUserUseCase
) {

    /** [commentId]: 저장할 댓글 문서 ID — 화면의 등록 중 댓글과 같은 ID로 저장한다 (CommunityRepository.newCommentId, #624) */
    suspend operator fun invoke(postId: String, commentId: String, title: String, content: String): Result<Unit> {
        val user = when (val result = ensureCurrentUserUseCase()) {
            is Result.Success -> result.data
            is Result.Failure -> return Result.Failure(result.error)
        }

        return repository.addComment(
            postId = postId,
            comment = Comment(
                commentId = commentId,
                user = CommentUser(user.uid, user.nickname, user.profileImg),
                content = content,
                activityId = "",
                // 작성 시각은 서버 시각으로 저장된다 (CommentDto @ServerTimestamp, #624)
                createdAt = null,
                reportCount = 0,
                isHidden = false,
                isPending = false
            ),
            activity = CommunityActivity.comment(
                uid = user.uid, title = title, targetId = postId, content = content, commentId = ""
            )
        )
    }
}
