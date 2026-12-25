// 댓글 수 집계 트리거(syncCommentCountOnCreate·OnDelete) 통합 테스트 (#620)
// 에뮬레이터에서 실행된다: npm --prefix functions test
// 두 번 실행·게시글 없음은 트리거로는 끝난 때를 알 수 없어
// 트리거가 부르는 함수(commentCount.js)를 직접 불러 확인한다
const {describe, it, before} = require("node:test");
const assert = require("node:assert");
const {syncCommentCount} = require("../../commentCount");
const {
  clearFirestore, db, getReadOnlyTransactionDb, uniqueId, waitForDoc,
} = require("../helpers/emulator");

const posts = db.collection("posts");

/**
 * 게시글을 만든다.
 * @param {number} commentCount 저장해 둘 댓글 수
 * @return {Promise<FirebaseFirestore.DocumentReference>}
 */
async function seedPost(commentCount) {
  const postRef = posts.doc(uniqueId("post"));
  await postRef.set({title: "글", commentCount});
  return postRef;
}

/**
 * 댓글 count개를 동시에 쓴다.
 * @param {FirebaseFirestore.DocumentReference} postRef
 * @param {number} count
 * @return {Promise<FirebaseFirestore.DocumentReference[]>}
 */
async function addComments(postRef, count) {
  return Promise.all(Array.from({length: count}, () =>
    postRef.collection("comments").add({content: "댓글"}),
  ));
}

describe("syncCommentCount", () => {
  before(async () => {
    await clearFirestore();
  });

  it("댓글이 동시에 생기고 지워져도 실제 개수와 같아진다", async () => {
    const postRef = await seedPost(0);

    const comments = await addComments(postRef, 5);
    await waitForDoc(postRef, (data) => data.commentCount === 5);

    await Promise.all(comments.slice(0, 3).map((ref) => ref.delete()));
    const post = await waitForDoc(postRef, (data) => data.commentCount === 2);
    assert.deepStrictEqual(post, {title: "글", commentCount: 2});
  });

  it("저장된 값이 틀려 있어도 더하고 빼지 않고 실제 개수로 맞춘다", async () => {
    const postRef = await seedPost(7);

    await addComments(postRef, 1);

    await waitForDoc(postRef, (data) => data.commentCount === 1);
  });

  it("두 번 실행해도 값이 같고 다시 쓰지 않는다", async () => {
    const postRef = await seedPost(0);
    await addComments(postRef, 2);
    await waitForDoc(postRef, (data) => data.commentCount === 2);

    // 쓰려고 하면 실패하는 db로 다시 실행한다
    await syncCommentCount(getReadOnlyTransactionDb(), postRef.id);

    assert.strictEqual((await postRef.get()).get("commentCount"), 2);
  });

  it("게시글이 없으면 오류 없이 끝나고 게시글을 만들지 않는다", async () => {
    const postRef = posts.doc(uniqueId("post"));
    // 게시글 문서 없이 댓글만 있는 상태
    await addComments(postRef, 1);

    await syncCommentCount(db, postRef.id);

    assert.strictEqual((await postRef.get()).exists, false);
  });
});
