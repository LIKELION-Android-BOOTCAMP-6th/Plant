// 프로필 변경 반영 통합 테스트 (#670)
// 에뮬레이터에서 실행된다: npm --prefix functions test
// - 트리거 연결은 (default) DB에서, 다른 쓰기와 겹치는 상황은 트리거가 붙지 않는 DB에서
//   syncProfile을 직접 불러 확인한다 (트리거로는 겹치는 시점을 정할 수 없다)
const {describe, it, before} = require("node:test");
const assert = require("node:assert");
const {
  TRIGGER_FREE_DATABASE_ID, clearFirestore, db, getTriggerFreeDb, uniqueId,
  waitForDoc,
} = require("../helpers/emulator");
const {
  MAX_PASSES, findOutdatedDocs, syncProfile, updateOutdatedDocs,
} = require("../../profileSync");
const {ANONYMOUS_COMMENT_USER} = require("../../accountDeletion");

const OLD = {nickname: "옛이름", profileImg: "1"};
const NEW = {nickname: "새이름", profileImg: "cactus1:3"};

/**
 * 유저와 그 유저의 글, 남의 글에 쓴 댓글, 공부 중 표시를 만든다.
 * @param {FirebaseFirestore.Firestore} store
 * @param {Object} user users 문서에 넣을 프로필
 * @param {Object} [options]
 * @param {boolean} [options.studying] false면 공부 중 표시를 만들지 않는다
 * @return {Promise<Object>} uid와 문서 참조들
 */
async function seed(store, user, {studying = true} = {}) {
  const uid = uniqueId("user");
  const otherUid = uniqueId("other");
  const other = {nickname: "다른사람", profileImg: "0"};
  const refs = {
    uid,
    userRef: store.collection("users").doc(uid),
    postRef: store.collection("posts").doc(uniqueId("post")),
    otherPostRef: store.collection("posts").doc(uniqueId("post")),
    studyingRef: store.collection("studying").doc(uid),
  };
  refs.commentRef = refs.otherPostRef.collection("comments").doc("mine");
  refs.otherCommentRef = refs.postRef.collection("comments").doc("other");
  // 트리거(댓글 수 집계)가 글을 고치지 않도록 실제 댓글 수와 같은 값을 넣는다
  await refs.postRef.set({
    author: {id: uid, ...OLD}, title: "내 글", content: "본문",
    likeCount: 0, commentCount: 1,
  });
  await refs.otherPostRef.set({
    author: {id: otherUid, ...other}, title: "남의 글", commentCount: 1,
  });
  await refs.commentRef.set({user: {uid, ...OLD}, content: "내 댓글"});
  await refs.otherCommentRef.set(
      {user: {uid: otherUid, ...other}, content: "남의 댓글"});
  if (studying) {
    await refs.studyingRef.set({...OLD, tag: "고등·입시", studyingTime: 1000});
  }
  await refs.userRef.set({...user, totalStudyTime: 0});
  return refs;
}

/**
 * 문서 데이터를 읽는다.
 * @param {FirebaseFirestore.DocumentReference} ref
 * @return {Promise<Object | undefined>}
 */
async function read(ref) {
  return (await ref.get()).data();
}

/**
 * 조회가 끝나고 쓰기를 보내기 직전에 sideEffect를 실행하는 db를 만든다.
 * @param {FirebaseFirestore.Firestore} store
 * @param {function(number): Promise<*>} sideEffect 몇 번째 쓰기 묶음인지(1부터)를 받는다
 * @return {Object} syncProfile에 넘길 db
 */
function withWriteRace(store, sideEffect) {
  let passes = 0;
  return {
    collection: (path) => store.collection(path),
    collectionGroup: (id) => store.collectionGroup(id),
    bulkWriter: () => {
      const writer = store.bulkWriter();
      const raced = sideEffect(++passes);
      return {
        update: (...args) => raced.then(() => writer.update(...args)),
        close: () => raced.then(() => writer.close()),
      };
    },
  };
}

describe("syncProfileOnUserUpdate 트리거", () => {
  before(async () => {
    await clearFirestore();
  });

  it("닉네임·이미지를 바꾸면 내 글·댓글·공부 중 표시가 모두 바뀐다", async () => {
    const refs = await seed(db, OLD);

    await refs.userRef.update(NEW);

    const post = await waitForDoc(
        refs.postRef, (data) => data.author.nickname === NEW.nickname);
    const comment = await waitForDoc(
        refs.commentRef, (data) => data.user.nickname === NEW.nickname);
    const studying = await waitForDoc(
        refs.studyingRef, (data) => data.nickname === NEW.nickname);
    // 프로필 외 필드는 그대로
    assert.deepStrictEqual(post, {
      author: {id: refs.uid, ...NEW}, title: "내 글", content: "본문",
      likeCount: 0, commentCount: 1,
    });
    assert.deepStrictEqual(
        comment, {user: {uid: refs.uid, ...NEW}, content: "내 댓글"});
    assert.deepStrictEqual(
        studying, {...NEW, tag: "고등·입시", studyingTime: 1000});
    // 남의 글·댓글은 그대로
    assert.strictEqual(
        (await read(refs.otherPostRef)).author.nickname, "다른사람");
    assert.strictEqual(
        (await read(refs.otherCommentRef)).user.nickname, "다른사람");
  });

  it("이미지만 바꾸면 닉네임은 그대로다", async () => {
    const refs = await seed(db, OLD);

    await refs.userRef.update({profileImg: "5"});

    const post = await waitForDoc(
        refs.postRef, (data) => data.author.profileImg === "5");
    assert.strictEqual(post.author.nickname, OLD.nickname);
  });

  it("다른 필드만 바꾸면 반영하지 않는다", async () => {
    // 사본이 프로필과 다른 상태로 만들어, 트리거가 반영을 시작하면 값이 바뀌게 한다
    const refs = await seed(db, NEW);

    await refs.userRef.update({totalStudyTime: 1000, activeSessionToken: "t"});
    // 끝난 표시가 없으므로 뒤에 바꾼 다른 유저의 반영이 끝날 때까지 기다린 뒤 조금 더 둔다
    const fence = await seed(db, OLD);
    await fence.userRef.update(NEW);
    await waitForDoc(
        fence.postRef, (data) => data.author.nickname === NEW.nickname);
    await new Promise((resolve) => setTimeout(resolve, 1000));

    assert.deepStrictEqual(
        (await read(refs.postRef)).author, {id: refs.uid, ...OLD});
    assert.deepStrictEqual(
        (await read(refs.commentRef)).user, {uid: refs.uid, ...OLD});
  });
});

describe("syncProfile", () => {
  const store = getTriggerFreeDb();

  before(async () => {
    await clearFirestore(TRIGGER_FREE_DATABASE_ID);
  });

  it("다시 실행하면 아무것도 쓰지 않는다", async () => {
    const refs = await seed(store, NEW);

    assert.deepStrictEqual(await syncProfile(store, refs.uid), {updated: 3});
    const firstUpdateTime = (await refs.postRef.get()).updateTime;
    assert.deepStrictEqual(await syncProfile(store, refs.uid), {updated: 0});
    assert.ok((await refs.postRef.get()).updateTime.isEqual(firstUpdateTime));
  });

  it("공부 중 표시가 없으면 새로 만들지 않는다", async () => {
    const refs = await seed(store, NEW, {studying: false});

    assert.deepStrictEqual(await syncProfile(store, refs.uid), {updated: 2});
    assert.strictEqual((await refs.studyingRef.get()).exists, false);
  });

  it("유저 문서가 없으면(탈퇴) 쓰지 않는다", async () => {
    const refs = await seed(store, NEW);
    await refs.userRef.delete();

    assert.deepStrictEqual(await syncProfile(store, refs.uid), {updated: 0});
    assert.strictEqual(
        (await read(refs.postRef)).author.nickname, OLD.nickname);
  });

  it("댓글이 500건을 넘어도 모두 반영한다", async () => {
    const refs = await seed(store, NEW, {studying: false});
    const count = 520;
    const writer = store.bulkWriter();
    for (let i = 0; i < count; i++) {
      writer.set(refs.otherPostRef.collection("comments").doc(`c${i}`),
          {user: {uid: refs.uid, ...OLD}, content: "댓글"});
    }
    await writer.close();

    // seed의 글 1개·댓글 1개 포함
    assert.deepStrictEqual(
        await syncProfile(store, refs.uid), {updated: count + 2});
    const comments = await refs.otherPostRef.collection("comments")
        .where("user.nickname", "==", NEW.nickname).get();
    assert.strictEqual(comments.size, count + 1);
  });

  it("조회한 뒤 탈퇴로 익명화된 댓글에는 닉네임을 다시 넣지 않는다", async () => {
    const refs = await seed(store, NEW);
    const racing = withWriteRace(store, async (pass) => {
      if (pass === 1) {
        await refs.commentRef.update(
            {user: ANONYMOUS_COMMENT_USER, content: "- 삭제된 댓글입니다. -"});
      }
    });

    await syncProfile(racing, refs.uid);

    assert.deepStrictEqual(
        (await read(refs.commentRef)).user, ANONYMOUS_COMMENT_USER);
    assert.strictEqual(
        (await read(refs.postRef)).author.nickname, NEW.nickname);
  });

  it("조회한 뒤 글이 지워지고 공부가 끝나도 오류 없이 나머지를 반영한다", async () => {
    const refs = await seed(store, NEW);
    const racing = withWriteRace(store, async (pass) => {
      if (pass === 1) {
        await Promise.all([refs.postRef.delete(), refs.studyingRef.delete()]);
      }
    });

    await syncProfile(racing, refs.uid);

    assert.strictEqual((await refs.postRef.get()).exists, false);
    assert.strictEqual((await refs.studyingRef.get()).exists, false);
    assert.strictEqual(
        (await read(refs.commentRef)).user.nickname, NEW.nickname);
  });

  it("조회한 뒤 좋아요가 눌린 글은 다시 조회해 반영하고 좋아요도 남긴다", async () => {
    const refs = await seed(store, NEW);
    const racing = withWriteRace(store, async (pass) => {
      if (pass === 1) await refs.postRef.update({likeCount: 1});
    });

    await syncProfile(racing, refs.uid);

    const post = await read(refs.postRef);
    assert.strictEqual(post.author.nickname, NEW.nickname);
    assert.strictEqual(post.likeCount, 1);
  });

  it("쓰는 동안 프로필을 또 바꾸면 마지막 값으로 맞춘다", async () => {
    const refs = await seed(store, NEW);
    const racing = withWriteRace(store, async (pass) => {
      if (pass === 1) await refs.userRef.update({nickname: "마지막"});
    });

    await syncProfile(racing, refs.uid);

    const last = {...NEW, nickname: "마지막"};
    assert.deepStrictEqual(
        (await read(refs.postRef)).author, {id: refs.uid, ...last});
    assert.deepStrictEqual(
        (await read(refs.commentRef)).user, {uid: refs.uid, ...last});
    assert.strictEqual((await read(refs.studyingRef)).nickname, "마지막");
  });

  it("먼저 조회한 실행이 늦게 써도 새 값을 옛 값으로 되돌리지 않는다", async () => {
    const refs = await seed(store, OLD);
    // 앞 실행: 중간 이름으로 조회까지만 한 상태
    const middle = {...OLD, nickname: "중간"};
    const lateTargets = await findOutdatedDocs(store, refs.uid, middle);
    // 뒤 실행: 새 이름을 먼저 반영
    await refs.userRef.update(NEW);
    await syncProfile(store, refs.uid);

    assert.deepStrictEqual(
        await updateOutdatedDocs(store, lateTargets), {updated: 0, skipped: 3});
    assert.strictEqual(
        (await read(refs.postRef)).author.nickname, NEW.nickname);
  });

  it("계속 겹치면 오류로 끝내 재시도하게 한다", async () => {
    const refs = await seed(store, NEW);
    let passes = 0;
    const racing = withWriteRace(store, async (pass) => {
      passes = pass;
      await refs.postRef.update({likeCount: pass});
    });

    await assert.rejects(syncProfile(racing, refs.uid), /겹쳐/);
    assert.strictEqual(passes, MAX_PASSES);
  });
});
