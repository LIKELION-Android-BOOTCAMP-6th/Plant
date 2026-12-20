// 메일 요청 처리용 운영자 스크립트(scripts/deleteAccountByEmail.js) 통합 테스트 (#778)
// 에뮬레이터에서 실행된다: npm --prefix functions test
// 스크립트의 deleteAccountByEmail을 에뮬레이터 Firestore·Auth로 직접 부른다
// (명령줄 입력 대신 confirm 함수로 uid 입력을 흉내 낸다)
const {describe, it, before} = require("node:test");
const assert = require("node:assert");
const {
  auth, clearAuth, clearFirestore, db, uniqueId,
} = require("../helpers/emulator");
const {deleteAccountByEmail} = require("../../scripts/deleteAccountByEmail");
const {DELETED_COMMENT_CONTENT} = require("../../accountDeletion");
const {
  assertAllDeleted, assertAuthDeleted, assertCompletedUserDeleted,
  seedCompletedUser,
} = require("../helpers/accountSeed");

const users = db.collection("users");

/**
 * 입력 확인에 대상 uid를 그대로 넣는 confirm (실제 삭제 진행).
 * @param {Object} account
 * @return {Promise<string>}
 */
async function typeUid(account) {
  return account.uid;
}

/**
 * 호출되면 실패하는 confirm (dry-run·계정 없음에서는 입력을 받지 않아야 한다).
 * @return {Promise<string>}
 */
async function mustNotConfirm() {
  throw new Error("confirm이 호출되면 안 됨");
}

/**
 * 스크립트를 부르고 출력 줄도 함께 돌려준다.
 * @param {string} email
 * @param {Object} [options] dryRun, confirm
 * @return {Promise<{result: Object, lines: string[]}>}
 */
async function run(email, {dryRun = false, confirm = typeUid} = {}) {
  const lines = [];
  const result = await deleteAccountByEmail({
    db, auth, email, dryRun, confirm, print: (line) => lines.push(line),
  });
  return {result, lines};
}

/**
 * Auth 계정을 만든다 (Google 로그인 계정처럼 이메일이 있는 계정).
 * @param {string} uid
 * @return {Promise<string>} email
 */
async function createAuthUser(uid) {
  const email = `${uid}@example.com`;
  await auth.createUser({uid, email});
  return email;
}

describe("deleteAccountByEmail 운영자 스크립트 (#778)", () => {
  before(async () => {
    await Promise.all([clearFirestore(), clearAuth()]);
  });

  it("가입을 마친 계정은 앱 탈퇴와 같은 범위로 지우고 Auth 계정도 지운다", async () => {
    const uid = uniqueId("user");
    const other = uniqueId("other");
    const email = await createAuthUser(uid);
    const otherEmail = await createAuthUser(other);
    await users.doc(other).set({nickname: "남", isFirstLogin: false});
    const refs = await seedCompletedUser(uid, other);

    const {result, lines} = await run(email);

    assert.deepStrictEqual(result, {status: "deleted", uid});
    // 출력에 확인용 정보(uid·이메일·닉네임·가입 상태)가 있다
    const output = lines.join("\n");
    assert.ok(output.includes(uid));
    assert.ok(output.includes(email));
    assert.ok(output.includes(`nick-${uid}`));
    assert.ok(output.includes("가입 완료"));

    await assertCompletedUserDeleted(uid, other, refs);

    // 남의 데이터는 그대로
    assert.ok((await refs.otherOwnActivityRef.get()).exists);
    assert.ok((await users.doc(other).get()).exists);
    assert.strictEqual((await auth.getUserByEmail(otherEmail)).uid, other);
  });

  it("users 문서가 없는 계정(가입 전)은 Auth 계정만 지우고 오류 없이 끝난다", async () => {
    const uid = uniqueId("user");
    const email = await createAuthUser(uid);

    const {result, lines} = await run(email);

    assert.deepStrictEqual(result, {status: "deleted", uid});
    assert.ok(lines.join("\n").includes("users 문서 없음"));
    await assertAuthDeleted(uid);
  });

  it("users 문서만 일부 있는 계정(닉네임 설정 전)도 지운다", async () => {
    const uid = uniqueId("user");
    const email = await createAuthUser(uid);
    // 첫 로그인 직후 상태: 닉네임 설정·동의 전 (nicknames 문서 없음)
    const userRef = users.doc(uid);
    await userRef.set({nickname: "", isFirstLogin: true});

    const {result, lines} = await run(email);

    assert.deepStrictEqual(result, {status: "deleted", uid});
    assert.ok(lines.join("\n").includes("닉네임 설정 전"));
    await assertAllDeleted([userRef]);
    await assertAuthDeleted(uid);
  });

  it("이메일로 찾은 계정이 없으면 아무것도 지우지 않고 계정 없음을 알린다", async () => {
    const other = uniqueId("other");
    const otherEmail = await createAuthUser(other);
    await users.doc(other).set({nickname: "남", isFirstLogin: false});

    const {result, lines} = await run(`${uniqueId("nobody")}@example.com`, {
      confirm: mustNotConfirm,
    });

    assert.deepStrictEqual(result, {status: "not-found", uid: undefined});
    assert.ok(lines.join("\n").includes("계정 없음"));
    assert.ok((await users.doc(other).get()).exists);
    assert.strictEqual((await auth.getUserByEmail(otherEmail)).uid, other);
  });

  it("dry-run은 대상만 보여 주고 아무것도 지우지 않는다", async () => {
    const uid = uniqueId("user");
    const other = uniqueId("other");
    const email = await createAuthUser(uid);
    const refs = await seedCompletedUser(uid, other);

    const {result, lines} = await run(email, {
      dryRun: true, confirm: mustNotConfirm,
    });

    assert.deepStrictEqual(result, {status: "dry-run", uid});
    const output = lines.join("\n");
    assert.ok(output.includes(uid));
    assert.ok(output.includes("화분 1개 · 게시글 1개 · 댓글 1개"));
    assert.ok((await refs.userRef.get()).exists);
    assert.strictEqual(
        (await refs.myCommentRef.get()).get("content"), "내 댓글",
    );
    assert.strictEqual((await auth.getUser(uid)).uid, uid);
  });

  it("확인 입력이 uid와 다르면 취소하고 아무것도 지우지 않는다", async () => {
    const uid = uniqueId("user");
    const email = await createAuthUser(uid);
    const userRef = users.doc(uid);
    await userRef.set({nickname: `nick-${uid}`, isFirstLogin: false});

    // 이메일·닉네임 등 uid가 아닌 값, 앞부분만 맞는 값은 모두 취소
    for (const typed of [email, `nick-${uid}`, uid.slice(0, -1), "", "yes"]) {
      const {result} = await run(email, {confirm: async () => typed});
      assert.deepStrictEqual(result, {status: "cancelled", uid}, typed);
    }

    assert.ok((await userRef.get()).exists);
    assert.strictEqual((await auth.getUser(uid)).uid, uid);
  });

  it("users 문서가 먼저 없어진 상태에서 재실행해도 남은 데이터를 지우고, 그 뒤엔 계정 없음", async () => {
    const uid = uniqueId("user");
    const other = uniqueId("other");
    const email = await createAuthUser(uid);
    const refs = await seedCompletedUser(uid, other);
    // users 문서만 먼저 없어진 상태에서도 나머지를 이어서 지우는지 확인한다
    // (deleteUserData는 users 문서를 읽지 않고 uid로 찾는다)
    await refs.userRef.delete();

    const retried = await run(email);

    assert.deepStrictEqual(retried.result, {status: "deleted", uid});
    await assertAllDeleted([
      refs.potRef, refs.logRef, refs.blockRef, refs.nicknameRef,
      refs.myPostRef, refs.myActivityRef, refs.studyingRef, refs.reportRef,
    ]);
    assert.strictEqual(
        (await refs.myCommentRef.get()).get("content"), DELETED_COMMENT_CONTENT,
    );
    await assertAuthDeleted(uid);

    const again = await run(email, {confirm: mustNotConfirm});

    assert.deepStrictEqual(again.result, {status: "not-found", uid: undefined});
  });
});
