// Callable App Check 강제 통합 테스트 (#608)
// 에뮬레이터에서 실행된다: npm --prefix functions test
// - App Check 토큰 없이 부르면 함수 본문 전에 SDK가 거부하는지 확인한다 (index.js CALLABLE_OPTIONS)
// - 토큰이 있으면 통과하는 경우는 openBonusBoxes만 여기서 확인한다.
//   checkAttendance·deleteAccount는 기존 테스트가 callFunction 기본값(가짜 토큰)으로 성공을 확인한다
// - 서명이 틀린 토큰 거부는 에뮬레이터가 토큰의 서명을 검증하지 않아 확인할 수 없다 (helpers/emulator.js 주석)
const {describe, it, before} = require("node:test");
const assert = require("node:assert");
const {
  CallableError, auth, callFunction, clearAuth, clearFirestore, db, signIn,
  uniqueId,
} = require("../helpers/emulator");

// SDK가 함수 본문 전에 요청을 거부할 때의 메시지.
// 로그인 토큰이 틀려도 같은 메시지가 나오지만, 이 파일의 호출은 로그인 토큰이 정상이거나 없으므로
// 이 메시지면 App Check 거부다.
// 함수 본문의 로그인 확인("로그인이 필요합니다.")도 같은 unauthenticated라 메시지로 구분한다
const APP_CHECK_REJECTED_MESSAGE = "Unauthenticated";

/**
 * SDK의 사전 거부(unauthenticated + SDK 메시지)인지 확인하는 assert.rejects 검사 함수.
 * 이 파일에서는 App Check 거부를 뜻한다 (위 주석).
 * @param {*} error
 * @return {boolean}
 */
function isAppCheckRejection(error) {
  return error instanceof CallableError &&
    error.code === "unauthenticated" &&
    error.message === `unauthenticated: ${APP_CHECK_REJECTED_MESSAGE}`;
}

describe("Callable App Check 강제", () => {
  before(async () => {
    await Promise.all([clearFirestore(), clearAuth()]);
  });

  it("checkAttendance: 로그인해도 App Check 토큰이 없으면 거부되고 출석이 저장되지 않는다", async () => {
    const uid = uniqueId("user");
    const userRef = db.collection("users").doc(uid);
    await userRef.set({nickname: "출석"});

    await assert.rejects(
        callFunction("checkAttendance", {}, {uid, appCheck: false}),
        isAppCheckRejection,
    );

    const user = await userRef.get();
    assert.strictEqual(user.get("dailyCheckThisMonth"), undefined);
  });

  it("openBonusBoxes: 로그인해도 App Check 토큰이 없으면 거부되고 박스가 줄지 않는다", async () => {
    const uid = uniqueId("user");
    const userRef = db.collection("users").doc(uid);
    await userRef.set({nickname: "박스", item: {box: 1}});
    const requestId = uniqueId("req");

    await assert.rejects(
        callFunction(
            "openBonusBoxes", {count: 1, requestId}, {uid, appCheck: false},
        ),
        isAppCheckRejection,
    );

    assert.strictEqual((await userRef.get()).get("item.box"), 1);
    const opening =
        await userRef.collection("boxOpenings").doc(requestId).get();
    assert.strictEqual(opening.exists, false);
  });

  it("openBonusBoxes: App Check 토큰이 있으면 박스를 연다", async () => {
    const uid = uniqueId("user");
    const userRef = db.collection("users").doc(uid);
    await userRef.set({nickname: "박스", item: {box: 1}});
    const requestId = uniqueId("req");

    const result = await callFunction(
        "openBonusBoxes", {count: 1, requestId}, {uid},
    );

    assert.strictEqual(result.items.length, 1);
    // 박스에서 박스가 나오면(확률표 BOX) 연 1개와 뽑힌 1개가 상쇄되어 1개로 남는다
    const boxDrops = result.items.filter((item) => item === "BOX").length;
    assert.strictEqual((await userRef.get()).get("item.box"), boxDrops);
  });

  it("deleteAccount: 재인증 직후라도 App Check 토큰이 없으면 거부되고 계정이 남는다", async () => {
    const uid = uniqueId("user");
    const userRef = db.collection("users").doc(uid);
    await userRef.set({nickname: "탈퇴"});
    // signIn 직후라 auth_time이 5분 안 → 재인증 조건은 통과하는 상태
    const idToken = await signIn(uid);

    await assert.rejects(
        callFunction("deleteAccount", {}, {idToken, appCheck: false}),
        isAppCheckRejection,
    );

    assert.strictEqual((await userRef.get()).exists, true);
    const account = await auth.getUser(uid);
    assert.strictEqual(account.uid, uid);
  });

  it("로그인하지 않고 App Check 토큰만 있으면 함수 본문의 로그인 확인으로 거부된다", async () => {
    await assert.rejects(
        callFunction("checkAttendance"),
        (error) => error instanceof CallableError &&
          error.code === "unauthenticated" &&
          !isAppCheckRejection(error),
    );
  });
});
