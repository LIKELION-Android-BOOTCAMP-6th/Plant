// 신고 누적·운영진 숨김 처리 통합 테스트 (#635)
// 에뮬레이터에서 실행된다: npm --prefix functions test
// 트리거 연결은 (default) DB에서 확인하고, 중복 실행처럼 트리거로는 끝난 때를 알 수 없는 것은
// 트리거가 붙지 않는 DB에서 트리거가 부르는 함수(moderation.js)를 직접 불러 확인한다
const {describe, it, before} = require("node:test");
const assert = require("node:assert");
const {
  ANONYMOUS_COMMENT_USER, DELETED_COMMENT_CONTENT, deleteUserData,
} = require("../../accountDeletion");
const {
  HIDDEN_COMMENT, HIDDEN_TITLE, deletePostModeration, handleReportWritten,
  moderationRef, syncModeration,
} = require("../../moderation");
const {
  TRIGGER_FREE_DATABASE_ID, clearFirestore, db, getTriggerFreeDb, uniqueId,
  waitForDoc,
} = require("../helpers/emulator");

const STUDY_LOGS = [{title: "학습", contents: ["목표"], studyingTime: 1000}];

/**
 * 공유 글 하나와 댓글 하나, 그 글·댓글을 가리키는 activity를 만든다.
 * @param {FirebaseFirestore.Firestore} firestore
 * @param {Object} [postFields] 게시글에 덮어쓸 값
 * @param {string} [postId]
 * @return {Promise<Object>} 확인에 쓸 문서 참조와 ID
 */
async function seedPost(firestore, postFields = {}, postId = uniqueId("post")) {
  const author = uniqueId("author");
  const commenter = uniqueId("commenter");
  const postRef = firestore.collection("posts").doc(postId);
  const commentRef = postRef.collection("comments").doc(uniqueId("comment"));
  const activities = firestore.collection("activities");
  const likeActivityRef = activities.doc(uniqueId("activity"));
  const commentActivityRef = activities.doc(uniqueId("activity"));
  await Promise.all([
    postRef.set({
      author: {id: author}, title: "원래 제목", content: "원래 본문",
      studyLogs: STUDY_LOGS, isShared: true, likeCount: 1,
      reportCount: 0, isHidden: false, ...postFields,
    }),
    commentRef.set({
      user: {uid: commenter}, content: "원래 댓글",
      reportCount: 0, isHidden: false,
    }),
    likeActivityRef.set({
      uid: uniqueId("liker"), type: "좋아요", title: "원래 제목",
      targetId: postRef.id, comment: null, commentId: null,
    }),
    commentActivityRef.set({
      uid: commenter, type: "댓글", title: "원래 제목",
      targetId: postRef.id, comment: "원래 댓글", commentId: commentRef.id,
    }),
  ]);
  return {
    author, commenter, postRef, commentRef, likeActivityRef,
    commentActivityRef,
    postTarget: {postId: postRef.id, commentId: null},
    commentTarget: {postId: postRef.id, commentId: commentRef.id},
    savedPostRef: moderationRef(firestore, postRef.id, null),
    savedCommentRef: moderationRef(firestore, postRef.id, commentRef.id),
  };
}

/**
 * 서로 다른 신고자의 신고 문서를 count개 만든다.
 * @param {FirebaseFirestore.Firestore} firestore
 * @param {{postId: string, commentId: (string|null)}} target
 * @param {number} count
 * @param {Object} [fields]
 * @return {Promise<FirebaseFirestore.DocumentReference[]>}
 */
async function addReports(firestore, target, count, fields = {}) {
  const isPost = target.commentId === null;
  const targetId = isPost ? target.postId : target.commentId;
  const refs = [];
  for (let i = 0; i < count; i++) {
    const reporterId = uniqueId("reporter");
    const ref = firestore.collection("reports")
        .doc(`${reporterId}_${targetId}`);
    refs.push(ref);
    await ref.set({
      targetType: isPost ? "post" : "comment", targetId,
      parentPostId: target.postId, reporterId, reason: "spam",
      status: "pending", ...fields,
    });
  }
  return refs;
}

const read = async (ref) => (await ref.get()).data();

/**
 * 게시글이 비워지고 원래 내용이 보관됐는지 확인한다.
 * @param {Object} seeded seedPost 결과
 * @param {number} reportCount
 * @param {string} hiddenBy
 * @return {Promise<void>}
 */
async function assertPostHidden(seeded, reportCount, hiddenBy) {
  const post = await read(seeded.postRef);
  assert.strictEqual(post.title, "");
  assert.strictEqual(post.content, "");
  assert.deepStrictEqual(post.studyLogs, []);
  assert.strictEqual(post.isHidden, true);
  assert.strictEqual(post.reportCount, reportCount);
  assert.strictEqual(post.likeCount, 1);
  const saved = await read(seeded.savedPostRef);
  assert.deepStrictEqual(saved.original, {
    title: "원래 제목", content: "원래 본문", studyLogs: STUDY_LOGS,
  });
  assert.strictEqual(saved.hiddenBy, hiddenBy);
  assert.strictEqual(saved.authorId, seeded.author);
  // 내 활동에 복사된 제목에도 남지 않는다
  assert.strictEqual((await read(seeded.likeActivityRef)).title, HIDDEN_TITLE);
  assert.strictEqual(
      (await read(seeded.commentActivityRef)).title, HIDDEN_TITLE,
  );
}

/**
 * 게시글이 원래대로 돌아왔는지 확인한다.
 * @param {Object} seeded seedPost 결과
 * @param {number} reportCount
 * @return {Promise<void>}
 */
async function assertPostRestored(seeded, reportCount) {
  const post = await read(seeded.postRef);
  assert.strictEqual(post.title, "원래 제목");
  assert.strictEqual(post.content, "원래 본문");
  assert.deepStrictEqual(post.studyLogs, STUDY_LOGS);
  assert.strictEqual(post.isHidden, false);
  assert.strictEqual(post.reportCount, reportCount);
  assert.strictEqual((await seeded.savedPostRef.get()).exists, false);
  assert.strictEqual((await read(seeded.likeActivityRef)).title, "원래 제목");
}

describe("신고 누적·운영진 숨김 (트리거)", () => {
  before(async () => {
    await clearFirestore();
    await clearFirestore(TRIGGER_FREE_DATABASE_ID);
  });

  it("게시글 신고 5건째에 숨기고, 신고를 지워 4건이 되면 되돌린다", async () => {
    const seeded = await seedPost(db);
    const reports = await addReports(db, seeded.postTarget, 4);
    await waitForDoc(seeded.postRef, (post) => post.reportCount === 4);
    assert.strictEqual((await read(seeded.postRef)).title, "원래 제목");

    await addReports(db, seeded.postTarget, 1);
    await waitForDoc(seeded.postRef, (post) => post.isHidden);
    await assertPostHidden(seeded, 5, "reports");

    await reports[0].delete();
    await waitForDoc(seeded.postRef, (post) => !post.isHidden);
    await assertPostRestored(seeded, 4);
  });

  it("운영진이 게시글 isHidden을 바꾸면 숨기고, 되돌리면 복원한다", async () => {
    const seeded = await seedPost(db);

    await seeded.postRef.update({isHidden: true});
    await waitForDoc(seeded.savedPostRef, (saved) => saved !== undefined);
    await assertPostHidden(seeded, 0, "operator");

    await seeded.postRef.update({isHidden: false});
    await waitForDoc(seeded.savedPostRef, (saved) => saved === undefined);
    await assertPostRestored(seeded, 0);
  });

  it("댓글도 운영진 숨김·해제가 되고, 숨긴 댓글을 지우면 보관 문서도 지워진다", async () => {
    const {commentRef, savedCommentRef} = await seedPost(db);

    await commentRef.update({isHidden: true});
    await waitForDoc(savedCommentRef, (saved) => saved !== undefined);
    assert.strictEqual((await read(commentRef)).content, "");
    await commentRef.update({isHidden: false});
    await waitForDoc(savedCommentRef, (saved) => saved === undefined);
    assert.strictEqual((await read(commentRef)).content, "원래 댓글");

    await commentRef.update({isHidden: true});
    await waitForDoc(savedCommentRef, (saved) => saved !== undefined);
    await commentRef.delete();
    await waitForDoc(savedCommentRef, (saved) => saved === undefined);
  });

  it("숨긴 게시글을 지우면 게시글·댓글 보관 문서가 모두 지워진다", async () => {
    const seeded = await seedPost(db);
    await seeded.postRef.update({isHidden: true});
    await seeded.commentRef.update({isHidden: true});
    await waitForDoc(seeded.savedPostRef, (saved) => saved !== undefined);
    await waitForDoc(seeded.savedCommentRef, (saved) => saved !== undefined);

    // 앱(deletePost)처럼 댓글과 게시글을 batch 하나로 지운다
    const batch = db.batch();
    batch.delete(seeded.commentRef);
    batch.delete(seeded.postRef);
    await batch.commit();

    await waitForDoc(seeded.savedPostRef, (saved) => saved === undefined);
    await waitForDoc(seeded.savedCommentRef, (saved) => saved === undefined);
  });
});

describe("syncModeration", () => {
  const firestore = getTriggerFreeDb();

  it("여러 번 실행해도 보관한 원래 내용이 빈 값으로 덮이지 않는다", async () => {
    const seeded = await seedPost(firestore);
    await addReports(firestore, seeded.postTarget, 5);

    const results = [];
    for (let i = 0; i < 3; i++) {
      results.push(await syncModeration(firestore, seeded.postTarget));
    }

    assert.deepStrictEqual(results, ["hidden", "none", "none"]);
    await assertPostHidden(seeded, 5, "reports");
  });

  it("동시에 실행돼도 한 번만 숨긴다", async () => {
    const seeded = await seedPost(firestore);
    await addReports(firestore, seeded.postTarget, 5);

    const results = await Promise.all([1, 2, 3].map(() =>
      syncModeration(firestore, seeded.postTarget)));

    assert.deepStrictEqual(results.sort(), ["hidden", "none", "none"]);
    await assertPostHidden(seeded, 5, "reports");
  });

  it("댓글 신고 5건이면 댓글만 숨기고 내 활동의 댓글도 가린다", async () => {
    const seeded = await seedPost(firestore);
    await addReports(firestore, seeded.commentTarget, 5);

    const result = await syncModeration(firestore, seeded.commentTarget);

    assert.strictEqual(result, "hidden");
    const comment = await read(seeded.commentRef);
    assert.strictEqual(comment.content, "");
    assert.strictEqual(comment.isHidden, true);
    assert.strictEqual(comment.reportCount, 5);
    const saved = await read(seeded.savedCommentRef);
    assert.deepStrictEqual(saved.original, {content: "원래 댓글"});
    assert.strictEqual(saved.authorId, seeded.commenter);
    const activity = await read(seeded.commentActivityRef);
    assert.strictEqual(activity.comment, HIDDEN_COMMENT);
    assert.strictEqual(activity.title, "원래 제목");
    assert.strictEqual((await read(seeded.postRef)).title, "원래 제목");
  });

  it("신고 5건으로 숨긴 글을 운영진이 풀면 남은 신고를 기각하고 신고 수가 0이 된다", async () => {
    const seeded = await seedPost(firestore);
    const reports = await addReports(firestore, seeded.postTarget, 5);
    await syncModeration(firestore, seeded.postTarget);

    await seeded.postRef.update({isHidden: false});
    const results = [
      await syncModeration(firestore, seeded.postTarget),
      await syncModeration(firestore, seeded.postTarget),
    ];

    assert.deepStrictEqual(results, ["restored", "none"]);
    await assertPostRestored(seeded, 0);
    for (const report of reports) {
      assert.strictEqual((await read(report)).status, "dismissed");
    }
  });

  it("신고를 기각하면 자동 숨김은 풀리고, 운영진 숨김은 그대로다", async () => {
    const auto = await seedPost(firestore);
    const autoReports = await addReports(firestore, auto.postTarget, 5);
    await syncModeration(firestore, auto.postTarget);
    await autoReports[0].update({status: "dismissed"});
    assert.strictEqual(
        await syncModeration(firestore, auto.postTarget), "restored",
    );
    await assertPostRestored(auto, 4);

    const manual = await seedPost(firestore, {isHidden: true});
    const [report] = await addReports(firestore, manual.postTarget, 1);
    await syncModeration(firestore, manual.postTarget);
    await report.update({status: "dismissed"});
    assert.strictEqual(
        await syncModeration(firestore, manual.postTarget), "none",
    );
    await assertPostHidden(manual, 0, "operator");
  });

  it("다른 게시글의 댓글·다른 종류를 가리키는 신고는 세지 않는다", async () => {
    const seeded = await seedPost(firestore);
    await addReports(firestore, seeded.commentTarget, 2);
    await addReports(firestore, seeded.commentTarget, 2, {parentPostId: "x"});
    await addReports(firestore, seeded.commentTarget, 2, {targetType: "post"});

    await syncModeration(firestore, seeded.commentTarget);

    const comment = await read(seeded.commentRef);
    assert.strictEqual(comment.reportCount, 2);
    assert.strictEqual(comment.isHidden, false);
  });

  it("본문·학습 기록이 없는 글은 없는 필드를 만들지 않고 숨기고 되돌린다", async () => {
    const seeded = await seedPost(firestore, {
      content: null, studyLogs: null, isHidden: true,
    });
    await syncModeration(firestore, seeded.postTarget);
    const hidden = await read(seeded.postRef);
    assert.strictEqual(hidden.title, "");
    assert.strictEqual(hidden.content, null);
    assert.strictEqual(hidden.studyLogs, null);

    await seeded.postRef.update({isHidden: false});
    await syncModeration(firestore, seeded.postTarget);
    const restored = await read(seeded.postRef);
    assert.strictEqual(restored.title, "원래 제목");
    assert.strictEqual(restored.content, null);
  });

  it("대상이 없거나 경로를 만들 수 없는 신고는 오류 없이 끝낸다", async () => {
    const report = {targetType: "comment", targetId: "c1", status: "pending"};
    // 맨 앞 "none"은 형식은 맞지만 없는 게시글
    for (const parentPostId of [
      "none", null, undefined, 1, "", "a/b", "__a__", ".", "..",
      // 글자 수는 한도 안이지만 UTF-8로 1500바이트를 넘는다
      "가".repeat(501),
    ]) {
      await handleReportWritten(firestore, "r", {...report, parentPostId});
    }
    await handleReportWritten(
        firestore, "r", {...report, targetType: "user", parentPostId: "p"},
    );
    // 문서 ID로는 쓸 수 있어도 조회 값으로는 너무 길다 (1500바이트)
    await handleReportWritten(
        firestore, "r",
        {...report, targetType: "post", targetId: "가".repeat(500)},
    );
  });

  it("자동 ID와 다른 형식의 문서 ID도 신고 5건이면 숨긴다", async () => {
    // 규칙은 게시글 ID 형식을 길이(128자)만 검사한다
    for (const postId of ["my.post", "한글 글", "가".repeat(128)]) {
      const seeded = await seedPost(firestore, {}, postId);
      const report = {targetType: "post", targetId: postId, status: "pending"};
      for (let i = 0; i < 5; i++) {
        await firestore.collection("reports").doc(uniqueId("report"))
            .set(report);
      }
      await handleReportWritten(firestore, "r", report);
      await assertPostHidden(seeded, 5, "reports");
    }
  });

  it("게시글이 있으면 보관 문서를 지우지 않는다", async () => {
    const seeded = await seedPost(firestore, {isHidden: true});
    await syncModeration(firestore, seeded.postTarget);
    await deletePostModeration(firestore, seeded.postRef.id);
    assert.strictEqual((await seeded.savedPostRef.get()).exists, true);
  });
});

describe("회원탈퇴와 숨긴 글", () => {
  const firestore = getTriggerFreeDb();

  it("내 숨긴 게시글의 보관 문서를 댓글 것까지 지운다", async () => {
    const seeded = await seedPost(firestore, {isHidden: true});
    await seeded.commentRef.update({isHidden: true});
    await syncModeration(firestore, seeded.postTarget);
    await syncModeration(firestore, seeded.commentTarget);

    await deleteUserData(firestore, seeded.author);

    assert.strictEqual((await seeded.savedPostRef.get()).exists, false);
    assert.strictEqual((await seeded.savedCommentRef.get()).exists, false);
  });

  it("남의 글에 남긴 숨긴 댓글은 보관한 내용도 익명화되고, 숨김을 풀어도 되살아나지 않는다", async () => {
    const seeded = await seedPost(firestore);
    await seeded.commentRef.update({isHidden: true});
    await syncModeration(firestore, seeded.commentTarget);

    await deleteUserData(firestore, seeded.commenter);

    const saved = await read(seeded.savedCommentRef);
    assert.deepStrictEqual(saved.original, {content: DELETED_COMMENT_CONTENT});
    assert.strictEqual(saved.authorId, "");
    const hidden = await read(seeded.commentRef);
    assert.strictEqual(hidden.isHidden, true);
    assert.deepStrictEqual(hidden.user, ANONYMOUS_COMMENT_USER);

    await seeded.commentRef.update({isHidden: false});
    await syncModeration(firestore, seeded.commentTarget);
    assert.strictEqual(
        (await read(seeded.commentRef)).content, DELETED_COMMENT_CONTENT,
    );
  });
});
