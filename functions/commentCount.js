// 게시글 댓글 수(commentCount) 집계 (#528)
// index.js의 syncCommentCountOnCreate·OnDelete 트리거가 쓴다.
// 같은 이벤트로 두 번 실행되는 상황을 테스트에서 직접 만들려고 따로 뺐다 (#620)
// → Firestore 인스턴스(db)는 인자로 받는다 (initializeApp 하지 않음)
const logger = require("firebase-functions/logger");

/**
 * 게시글의 comments 개수를 세어 commentCount에 저장한다.
 * @param {FirebaseFirestore.Firestore} db
 * @param {string} postId 게시글 문서 ID
 * @return {Promise<void>}
 */
async function syncCommentCount(db, postId) {
  const postRef = db.collection("posts").doc(postId);
  await db.runTransaction(async (transaction) => {
    const postSnapshot = await transaction.get(postRef);
    if (!postSnapshot.exists) {
      logger.info("게시글이 없어 댓글 수 갱신을 건너뜀", {postId});
      return;
    }
    const countSnapshot = await transaction.get(
        postRef.collection("comments").count(),
    );
    const count = countSnapshot.data().count;
    // 이미 같은 값이면 쓰지 않는다 (중복 실행 시 불필요한 쓰기 방지)
    if (postSnapshot.get("commentCount") === count) return;
    transaction.update(postRef, {commentCount: count});
  });
}

module.exports = {syncCommentCount};
