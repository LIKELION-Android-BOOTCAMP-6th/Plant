// deleteAccount Callable(회원탈퇴) 전체 범위 통합 테스트 (#620)
// 에뮬레이터에서 실행된다: npm --prefix functions test
// 신고·제보 익명화의 자세한 경우는 deleteAccountReportFeedback.test.js,
// 남의 차단 목록은 deleteAccountBlocks.test.js에서 확인한다
// ⚠️ deleteAccount는 Auth 계정을 지우므로 callFunction에 uid 대신 signIn으로 받은 idToken을 넘긴다
const {describe, it, before} = require("node:test");
const assert = require("node:assert");
const {deleteUserData} = require("../../accountDeletion");
const {
  CallableError, auth, callFunction, clearAuth, clearFirestore, db, signIn,
  uniqueId,
} = require("../helpers/emulator");
const {
  assertCompletedUserDeleted, seedCompletedUser,
} = require("../helpers/accountSeed");

/**
 * 토큰의 auth_time(마지막 로그인·재인증 시각)만 바꾼 서명 없는 토큰을 만든다.
 * signIn으로 받는 토큰의 auth_time은 항상 지금이라 "5분 지남"을 만들 수 없다.
 * 함수 에뮬레이터는 로그인 토큰의 서명을 검증하지 않아 이 토큰을 받는다
 * @param {string} idToken
 * @param {number | undefined} authTime 초 단위. undefined면 값을 뺀다
 * @return {string}
 */
function withAuthTime(idToken, authTime) {
  const [header, payload] = idToken.split(".");
  const claims = JSON.parse(Buffer.from(payload, "base64url").toString());
  claims.auth_time = authTime;
  const changed = Buffer.from(JSON.stringify(claims)).toString("base64url");
  return `${header}.${changed}.`;
}

const nowSeconds = () => Math.floor(Date.now() / 1000);

/**
 * 탈퇴할 사용자와 남의 데이터를 만들고 로그인한다.
 * @return {Promise<{uid: string, other: string, refs: Object,
 *     idToken: string}>}
 */
async function prepareCompletedUser() {
  const uid = uniqueId("user");
  const other = uniqueId("other");
  const refs = await seedCompletedUser(uid, other);
  return {uid, other, refs, idToken: await signIn(uid)};
}

/**
 * 문서들의 현재 데이터를 경로별로 읽는다 (없으면 undefined).
 * @param {Object<string, FirebaseFirestore.DocumentReference>} refs
 * @return {Promise<Object>}
 */
async function readAll(refs) {
  const snapshots =
      await Promise.all(Object.values(refs).map((ref) => ref.get()));
  return Object.fromEntries(snapshots.map((s) => [s.ref.path, s.data()]));
}

/**
 * name 컬렉션을 쓰려는 순간 실패하는 db. 탈퇴가 중간에 실패한 상태를 만들 때 쓴다.
 * @param {string} name
 * @return {FirebaseFirestore.Firestore}
 */
function dbFailingAt(name) {
  return new Proxy(db, {
    get(target, property) {
      if (property === "collection") {
        return (path) => {
          if (path === name) throw new Error(`${name}에서 실패(테스트)`);
          return target.collection(path);
        };
      }
      const value = target[property];
      return typeof value === "function" ? value.bind(target) : value;
    },
  });
}

describe("deleteAccount", () => {
  before(async () => {
    await Promise.all([clearFirestore(), clearAuth()]);
  });

  it("내 데이터·Auth 계정을 지우고, 관계없는 다른 유저의 데이터는 그대로 둔다", async () => {
    const {uid, other, refs, idToken} = await prepareCompletedUser();
    const bystander = await prepareCompletedUser();
    const bystanderBefore = await readAll(bystander.refs);

    const result = await callFunction("deleteAccount", {}, {idToken});

    assert.deepStrictEqual(result, {deleted: true});
    await assertCompletedUserDeleted(uid, other, refs);
    // 남이 자기 글로 남긴 activity
    assert.ok((await refs.otherOwnActivityRef.get()).exists);
    assert.deepStrictEqual(await readAll(bystander.refs), bystanderBefore);
    assert.strictEqual(
        (await auth.getUser(bystander.uid)).uid, bystander.uid,
    );
  });

  it("중간에 실패한 뒤 다시 부르면 남은 단계만 처리하고 좋아요·북마크 수는 한 번만 준다", async () => {
    const {uid, other, refs, idToken} = await prepareCompletedUser();

    // 좋아요·북마크까지 처리하고 studying 단계에서 실패한 상태를 만든다
    await assert.rejects(
        deleteUserData(dbFailingAt("studying"), uid), /studying에서 실패/,
    );
    const halfway = (await refs.otherPostRef.get()).data();
    assert.strictEqual(halfway.likeCount, 1);
    assert.strictEqual(halfway.bookmarkCount, 0);
    assert.strictEqual((await refs.potRef.get()).exists, false);
    // 아직 남은 단계
    assert.strictEqual((await refs.studyingRef.get()).exists, true);
    assert.strictEqual((await refs.nicknameRef.get()).exists, true);
    assert.strictEqual((await refs.userRef.get()).exists, true);

    const retried = await callFunction("deleteAccount", {}, {idToken});

    assert.deepStrictEqual(retried, {deleted: true});
    await assertCompletedUserDeleted(uid, other, refs);

    // 모두 끝난 뒤 한 번 더 불러도 결과가 같다
    const again = await callFunction("deleteAccount", {}, {idToken});

    assert.deepStrictEqual(again, {deleted: true});
    await assertCompletedUserDeleted(uid, other, refs);
  });

  it("재인증 후 5분이 지났거나 시각이 없으면 failed-precondition이고 아무것도 지우지 않는다", async () => {
    const {uid, refs, idToken} = await prepareCompletedUser();
    const before = await readAll(refs);

    for (const authTime of [nowSeconds() - 5 * 60 - 1, undefined]) {
      await assert.rejects(
          callFunction(
              "deleteAccount", {}, {idToken: withAuthTime(idToken, authTime)},
          ),
          (error) => {
            assert.ok(error instanceof CallableError, String(error));
            assert.strictEqual(error.code, "failed-precondition");
            return true;
          },
      );
    }

    assert.deepStrictEqual(await readAll(refs), before);
    assert.strictEqual((await auth.getUser(uid)).uid, uid);
  });

  it("재인증 후 4분이면 탈퇴된다", async () => {
    const {uid, other, refs, idToken} = await prepareCompletedUser();

    const result = await callFunction(
        "deleteAccount", {},
        {idToken: withAuthTime(idToken, nowSeconds() - 4 * 60)},
    );

    assert.deepStrictEqual(result, {deleted: true});
    await assertCompletedUserDeleted(uid, other, refs);
  });

  it("로그인하지 않으면 unauthenticated", async () => {
    await assert.rejects(
        callFunction("deleteAccount"),
        (error) => error instanceof CallableError &&
          error.code === "unauthenticated",
    );
  });
});
