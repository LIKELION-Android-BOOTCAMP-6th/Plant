// onPostDeleted 트리거(게시글 삭제 후 activity 정리) 통합 테스트 (#980)
// 에뮬레이터에서 실행된다: npm --prefix functions test
// 게시글이 있음·두 번 실행·500건 초과는 트리거로는 끝난 때를 알 수 없거나 트리거가 먼저 지워 버려
// 트리거가 붙지 않는 DB에서 트리거가 부르는 함수(postActivityCleanup.js)를 직접 불러 확인한다.
// 조회와 삭제 사이에 지워지는 경우도 같은 DB를 쓰되, 조회 결과를 미리 받아 둔 db를 넘겨 순서를 만든다
const {describe, it, before} = require("node:test");
const assert = require("node:assert");
const {deletePostActivities} = require("../../postActivityCleanup");
const {
  TRIGGER_FREE_DATABASE_ID, clearFirestore, db, getTriggerFreeDb, uniqueId,
  waitFor,
} = require("../helpers/emulator");

/**
 * 게시글 하나와, 그 글을 가리키는 activity(작성자 게시물·댓글, 다른 사용자 댓글·좋아요·북마크)를 만든다.
 * @param {FirebaseFirestore.Firestore} firestore
 * @return {Promise<{postRef: FirebaseFirestore.DocumentReference,
 *   activityRefs: FirebaseFirestore.DocumentReference[]}>}
 */
async function seedPostWithActivities(firestore) {
  const author = uniqueId("author");
  const other = uniqueId("other");
  const postRef = firestore.collection("posts").doc(uniqueId("post"));
  await postRef.set({author: {id: author}, title: "글"});
  const activity = (uid, type) => ({
    uid, type, title: "글", targetId: postRef.id,
    comment: type === "댓글" ? "댓글" : null,
    commentId: type === "댓글" ? uniqueId("comment") : null,
  });
  const activityRefs = await Promise.all([
    activity(author, "게시물"),
    activity(author, "댓글"),
    activity(author, "북마크"),
    activity(other, "댓글"),
    activity(other, "좋아요"),
    activity(other, "북마크"),
  ].map((data) => firestore.collection("activities").add(data)));
  return {postRef, activityRefs};
}

/**
 * targetId로 남은 activity 수를 센다.
 * @param {FirebaseFirestore.Firestore} firestore
 * @param {string} postId
 * @return {Promise<number>}
 */
async function countActivities(firestore, postId) {
  const snapshot = await firestore.collection("activities")
      .where("targetId", "==", postId).get();
  return snapshot.size;
}

describe("onPostDeleted", () => {
  before(async () => {
    await clearFirestore();
    await clearFirestore(TRIGGER_FREE_DATABASE_ID);
  });

  it("게시글을 지우면 그 글을 가리키는 activity만 모두 지운다 (다른 사용자 것 포함)", async () => {
    const {postRef} = await seedPostWithActivities(db);
    const otherPost = await seedPostWithActivities(db);

    await postRef.delete();

    await waitFor(
        async () => (await countActivities(db, postRef.id)) === 0,
        {message: "activity 삭제"},
    );
    assert.strictEqual(await countActivities(db, otherPost.postRef.id), 6);
    assert.strictEqual((await otherPost.postRef.get()).exists, true);
  });

  it("게시글이 있으면 아무것도 지우지 않는다", async () => {
    const triggerFreeDb = getTriggerFreeDb();
    const {postRef} = await seedPostWithActivities(triggerFreeDb);

    const result = await deletePostActivities(triggerFreeDb, postRef.id);

    assert.deepStrictEqual(result, {deleted: 0, skipped: true});
    assert.strictEqual(await countActivities(triggerFreeDb, postRef.id), 6);
  });

  it("두 번 실행해도, 사용자가 activity 일부를 먼저 지웠어도 실패하지 않는다", async () => {
    const triggerFreeDb = getTriggerFreeDb();
    const {postRef, activityRefs} = await seedPostWithActivities(triggerFreeDb);
    await postRef.delete();
    // 사용자가 내 활동에서 자기 activity를 먼저 지운 경우
    await activityRefs[4].delete();

    const first = await deletePostActivities(triggerFreeDb, postRef.id);
    const second = await deletePostActivities(triggerFreeDb, postRef.id);

    assert.deepStrictEqual(first, {deleted: 5, skipped: false});
    assert.deepStrictEqual(second, {deleted: 0, skipped: false});
    assert.strictEqual(await countActivities(triggerFreeDb, postRef.id), 0);
  });

  it("조회한 뒤 지우기 전에 사용자가 activity를 지워도 실패하지 않는다", async () => {
    const triggerFreeDb = getTriggerFreeDb();
    const {postRef, activityRefs} = await seedPostWithActivities(triggerFreeDb);
    await postRef.delete();
    // 조회 결과를 받아 둔 뒤 하나를 지워, 조회와 삭제 사이에 지워진 상황을 만든다
    const staleSnapshot = await triggerFreeDb.collection("activities")
        .where("targetId", "==", postRef.id).get();
    await activityRefs[3].delete();
    const staleQueryDb = {
      collection: (path) => (path === "activities" ?
        {where: () => ({get: async () => staleSnapshot})} :
        triggerFreeDb.collection(path)),
      bulkWriter: () => triggerFreeDb.bulkWriter(),
    };

    const result = await deletePostActivities(staleQueryDb, postRef.id);

    assert.deepStrictEqual(result, {deleted: 6, skipped: false});
    assert.strictEqual(await countActivities(triggerFreeDb, postRef.id), 0);
  });

  it("activity가 500개를 넘어도 모두 지운다", async () => {
    const triggerFreeDb = getTriggerFreeDb();
    const postId = uniqueId("post");
    const count = 501;
    const writer = triggerFreeDb.bulkWriter();
    for (let i = 0; i < count; i++) {
      writer.create(triggerFreeDb.collection("activities").doc(), {
        uid: uniqueId("user"), type: "좋아요", targetId: postId,
      });
    }
    await writer.close();

    const result = await deletePostActivities(triggerFreeDb, postId);

    assert.deepStrictEqual(result, {deleted: count, skipped: false});
    assert.strictEqual(await countActivities(triggerFreeDb, postId), 0);
  });
});
