// 탈퇴 테스트 공통 데이터와 확인 (#778, #620)
// 앱 탈퇴(deleteAccount)와 운영자용 스크립트(deleteAccountByEmail)가
// 같은 범위로 지우는지 같은 기준으로 확인하려고 함께 쓴다
const assert = require("node:assert");
const {Timestamp} = require("firebase-admin/firestore");
const {auth, db, uniqueId} = require("./emulator");
const {
  ANONYMOUS_COMMENT_USER,
  DELETED_COMMENT_CONTENT,
} = require("../../accountDeletion");

const users = db.collection("users");
const posts = db.collection("posts");
const activities = db.collection("activities");

/**
 * Auth 계정이 없는지 확인한다.
 * @param {string} uid
 * @return {Promise<void>}
 */
async function assertAuthDeleted(uid) {
  await assert.rejects(
      auth.getUser(uid),
      (error) => error.code === "auth/user-not-found",
  );
}

/**
 * 가입을 마친 사용자의 데이터를 앱과 같은 모양으로 만든다.
 * 남(other)의 게시글에 남긴 댓글·좋아요·북마크와, 남이 내 게시글에 남긴 댓글도 만든다.
 * @param {string} uid
 * @param {string} other
 * @return {Promise<Object>} 확인에 쓸 문서 참조들
 */
async function seedCompletedUser(uid, other) {
  const nickname = `nick-${uid}`;
  const userRef = users.doc(uid);
  const potRef = userRef.collection("pots").doc(uniqueId("pot"));
  const logRef = potRef.collection("logs").doc(uniqueId("log"));
  const blockRef = userRef.collection("blocks").doc(other);
  const nicknameRef = db.collection("nicknames").doc(nickname);

  // 내 게시글 + 남이 단 댓글 + 그 댓글의 activity(남의 것이지만 대상 글이 없어지므로 삭제)
  const myPostRef = posts.doc(uniqueId("post"));
  const otherCommentOnMyPostRef =
    myPostRef.collection("comments").doc(uniqueId("comment"));
  const otherActivityOnMyPostRef = activities.doc(uniqueId("activity"));

  // 남의 게시글 + 내 댓글·좋아요·북마크 + 내 activity
  const otherPostRef = posts.doc(uniqueId("post"));
  const myCommentRef =
    otherPostRef.collection("comments").doc(uniqueId("comment"));
  const myActivityRef = activities.doc(uniqueId("activity"));
  const otherOwnActivityRef = activities.doc(uniqueId("activity"));

  const reportRef = db.collection("reports").doc(`${uid}_${otherPostRef.id}`);
  const feedbackRef = db.collection("feedbacks").doc(uniqueId("feedback"));
  const studyingRef = db.collection("studying").doc(uid);

  await Promise.all([
    userRef.set({
      nickname, profileImg: "", isFirstLogin: false, totalStudyTime: 0,
      consentedAt: Timestamp.now(),
    }),
    nicknameRef.set({nickname, uid}),
    potRef.set({name: "화분", potTotalStudyingTime: 0}),
    logRef.set({title: "공부", studyingTime: 0}),
    blockRef.set({nickname: "남", profileImg: ""}),
    myPostRef.set({
      author: {id: uid, nickname}, title: "내 글", commentCount: 1,
      likeCount: 0, likedBy: [], bookmarkCount: 0, bookmarkedBy: [],
    }),
    otherCommentOnMyPostRef.set({
      user: {uid: other, nickname: "남", profileImg: ""}, content: "남의 댓글",
    }),
    otherActivityOnMyPostRef.set({
      uid: other, type: "COMMENT", targetId: myPostRef.id,
    }),
    otherPostRef.set({
      author: {id: other, nickname: "남"}, title: "남의 글", commentCount: 1,
      likeCount: 2, likedBy: [uid, other],
      bookmarkCount: 1, bookmarkedBy: [uid],
    }),
    myCommentRef.set({
      user: {uid, nickname, profileImg: ""}, content: "내 댓글",
    }),
    myActivityRef.set({uid, type: "COMMENT", targetId: otherPostRef.id}),
    otherOwnActivityRef.set(
        {uid: other, type: "POST", targetId: otherPostRef.id},
    ),
    reportRef.set({
      targetType: "post", targetId: otherPostRef.id, reporterId: uid,
      reason: "spam", detail: "", status: "pending",
    }),
    feedbackRef.set({
      type: "bug", reporterId: uid, description: "버그",
      deviceModel: "test-model", androidVersion: "34", appVersion: "1.0.0",
    }),
    studyingRef.set({nickname, updatedAt: Timestamp.now()}),
  ]);

  return {
    userRef, potRef, logRef, blockRef, nicknameRef, myPostRef,
    otherCommentOnMyPostRef, otherActivityOnMyPostRef, otherPostRef,
    myCommentRef, myActivityRef, otherOwnActivityRef, reportRef, feedbackRef,
    studyingRef,
  };
}

/**
 * 문서가 없는지 확인한다.
 * @param {FirebaseFirestore.DocumentReference[]} refs
 * @return {Promise<void>}
 */
async function assertAllDeleted(refs) {
  const snapshots = await Promise.all(refs.map((ref) => ref.get()));
  const remaining = snapshots.filter((s) => s.exists).map((s) => s.ref.path);
  assert.deepStrictEqual(remaining, [], "남아 있는 문서");
}

/**
 * seedCompletedUser로 만든 사용자의 탈퇴 결과를 확인한다.
 * 내 데이터는 삭제, 남의 글에 남긴 댓글은 익명화, 좋아요·북마크 수는 1씩만 감소.
 * @param {string} uid
 * @param {string} other
 * @param {Object} refs seedCompletedUser 결과
 * @return {Promise<void>}
 */
async function assertCompletedUserDeleted(uid, other, refs) {
  // 지워지는 문서
  await assertAllDeleted([
    refs.userRef, refs.potRef, refs.logRef, refs.blockRef, refs.nicknameRef,
    refs.myPostRef, refs.otherCommentOnMyPostRef,
    refs.otherActivityOnMyPostRef, refs.myActivityRef, refs.studyingRef,
    refs.reportRef,
  ]);
  await assertAuthDeleted(uid);

  // 남의 게시글에 남긴 댓글은 익명화
  assert.deepStrictEqual((await refs.myCommentRef.get()).data(), {
    user: ANONYMOUS_COMMENT_USER, content: DELETED_COMMENT_CONTENT,
  });
  // 남의 게시글의 좋아요·북마크에서 빠지고 개수가 준다
  const otherPost = (await refs.otherPostRef.get()).data();
  assert.deepStrictEqual(otherPost.likedBy, [other]);
  assert.strictEqual(otherPost.likeCount, 1);
  assert.deepStrictEqual(otherPost.bookmarkedBy, []);
  assert.strictEqual(otherPost.bookmarkCount, 0);
  // 신고는 익명 사본으로, 제보는 작성자·기기 정보만 지움
  const reportCopies = await db.collection("reports")
      .where("targetId", "==", refs.otherPostRef.id).get();
  assert.strictEqual(reportCopies.size, 1);
  assert.strictEqual(reportCopies.docs[0].get("reporterId"), "");
  assert.deepStrictEqual((await refs.feedbackRef.get()).data(), {
    type: "bug", reporterId: "", description: "버그", appVersion: "1.0.0",
  });
}

module.exports = {
  assertAllDeleted,
  assertAuthDeleted,
  assertCompletedUserDeleted,
  seedCompletedUser,
};
