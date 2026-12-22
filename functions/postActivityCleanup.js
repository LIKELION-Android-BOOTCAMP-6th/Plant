// 게시글 삭제 후 그 글을 가리키는 activity 정리 (#980)
// index.js의 onPostDeleted 트리거와 운영자용 1회 정리 스크립트
// (scripts/cleanUpOrphanedPostActivities.js)가 같이 쓴다.
// → Firestore 인스턴스(db)는 인자로 받는다 (initializeApp 하지 않음)
//
// 앱은 남의 activity(내 글에 남이 단 댓글·좋아요·북마크)를 지울 수 없다.
// 보안 규칙이 남의 activity 삭제를 "게시글 작성자"일 때만 허용하는데,
// 게시글이 지워진 뒤에는 작성자를 확인할 게시글 문서가 없기 때문이다.
// Admin SDK는 보안 규칙의 영향을 받지 않으므로 함수가 지운다.
const logger = require("firebase-functions/logger");

/**
 * 지워진 게시글을 가리키는(targetId == postId) activity를 모두 지운다.
 * 게시글 작성자 본인 것과 다른 사용자의 댓글·좋아요·북마크 activity가 모두 대상이다.
 * - 게시글이 있으면 아무것도 지우지 않는다 (재시도가 늦게 실행되는 등 예외 상황 대비)
 * - 이미 지운 activity는 조회되지 않으므로 여러 번 실행해도 결과가 같다
 *   (회원탈퇴 deleteUserData는 activity를 먼저 지우고 게시글을 지우므로 보통 지울 것이 없다.
 *    그 사이 다른 사용자가 새로 만든 activity가 있으면 여기서 지운다)
 * - 조회와 삭제 사이에 사용자가 자기 activity를 먼저 지워도 실패하지 않는다
 *   (Admin SDK의 조건 없는 삭제는 없는 문서여도 성공한다)
 * - 조회 뒤에 새로 생겨 남는 activity: #625 activities 생성 규칙(좋아요·북마크는 게시글 존재 확인)이
 *   배포된 DB에서는 게시글이 지워진 뒤 만들 수 없어 없다. 그 규칙이 없는 DB에서는 앱이 좋아요·북마크
 *   activity를 반응과 따로 만들므로 조회 뒤에 도착한 것이 남을 수 있다 (정리 스크립트로 지운다)
 * @param {FirebaseFirestore.Firestore} db
 * @param {string} postId 지워진 게시글 문서 ID
 * @return {Promise<{deleted: number, skipped: boolean}>}
 *   deleted: 조회되어 삭제를 요청한 activity 수 (조회 뒤 사용자가 먼저 지운 것도 센다)
 *   skipped: 게시글이 있어 지우지 않았으면 true
 */
async function deletePostActivities(db, postId) {
  const post = await db.collection("posts").doc(postId).get();
  if (post.exists) {
    logger.info("게시글이 있어 activity 정리를 건너뜀", {postId});
    return {deleted: 0, skipped: true};
  }

  const activities = await db.collection("activities")
      .where("targetId", "==", postId).get();
  if (activities.empty) return {deleted: 0, skipped: false};

  // BulkWriter는 일시 오류를 자동으로 재시도하고, 많으면 여러 요청으로 나눠 보낸다
  const writer = db.bulkWriter();
  // allSettled: close를 기다리는 동안 한 건이 실패해도
  // 처리되지 않은 거부(unhandled rejection)로 남지 않는다
  const results = Promise.allSettled(
      activities.docs.map((doc) => writer.delete(doc.ref)),
  );
  await writer.close();
  const failures = (await results).filter((r) => r.status === "rejected");
  if (failures.length > 0) {
    logger.error(
        "게시글 activity 일부 삭제 실패 (재시도에서 남은 것을 지움)",
        failures[0].reason,
        {postId, failed: failures.length, total: activities.size},
    );
    throw failures[0].reason;
  }
  return {deleted: activities.size, skipped: false};
}

module.exports = {deletePostActivities};
