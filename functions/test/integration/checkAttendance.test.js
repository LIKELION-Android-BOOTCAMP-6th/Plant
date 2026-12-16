// checkAttendance Callable 통합 테스트 (#620)
// 에뮬레이터에서 실행된다: npm --prefix functions test
// 1차 PR에서는 Callable 호출 헬퍼(callFunction) 동작 확인용으로 성공 1건·실패 1건만 둔다
const {describe, it, before} = require("node:test");
const assert = require("node:assert");
const {toKstDateKey} = require("../../calculations");
const {
  CallableError, callFunction, clearAuth, clearFirestore, db, uniqueId,
} = require("../helpers/emulator");

describe("checkAttendance", () => {
  before(async () => {
    await Promise.all([clearFirestore(), clearAuth()]);
  });

  it("첫 출석은 1회차 SUCCESS이고 오늘 KST 날짜를 저장한다", async () => {
    const uid = uniqueId("user");
    const userRef = db.collection("users").doc(uid);
    await userRef.set({nickname: "출석"});
    // 호출 중 KST 자정이 지날 수 있어 전후 날짜를 모두 허용한다
    const keyBefore = toKstDateKey(Date.now());

    const result = await callFunction("checkAttendance", {}, {uid});

    const keyAfter = toKstDateKey(Date.now());
    assert.deepStrictEqual(
        result, {status: "SUCCESS", newCount: 1, reward: null},
    );
    const monthCheck = (await userRef.get()).get("dailyCheckThisMonth");
    assert.strictEqual(monthCheck.count, 1);
    assert.ok(
        [keyBefore, keyAfter].includes(monthCheck.lastCheckedDate),
        `lastCheckedDate: ${monthCheck.lastCheckedDate}`,
    );
  });

  it("출석 보상 재료도 9,999개까지만 지급한다 (#886)", async () => {
    const uid = uniqueId("user");
    const userRef = db.collection("users").doc(uid);
    // 이번 달 1회 출석한 상태로 만든다 → 이번 출석이 2회차(하트 1개 보상)
    // 날짜는 오늘과 같은 달의 다른 날이면 된다 (판정은 앞 7자리 비교와 오늘 날짜와 같은지만 본다)
    // 호출 중 날짜가 바뀌어도 같은 날이 되지 않게 오늘·내일이 될 수 없는 날을 쓴다 (1일이면 15일, 아니면 1일)
    // 호출 중 KST 기준으로 달이 바뀌면 1회차가 되어 실패할 수 있다 (매달 말일 자정 직전 실행 시)
    const todayKey = toKstDateKey(Date.now());
    const otherDay = todayKey.endsWith("-01") ? "15" : "01";
    await userRef.set({
      item: {heart: 9999, sun: 3},
      dailyCheckThisMonth: {
        count: 1, lastCheckedDate: `${todayKey.slice(0, 8)}${otherDay}`,
      },
    });

    const result = await callFunction("checkAttendance", {}, {uid});

    assert.deepStrictEqual(result, {
      status: "SUCCESS", newCount: 2, reward: {item: "heart", amount: 1},
    });
    const user = (await userRef.get()).data();
    assert.deepStrictEqual(user.item, {heart: 9999, sun: 3});
    assert.strictEqual(user.dailyCheckThisMonth.count, 2);
  });

  it("로그인하지 않으면 unauthenticated", async () => {
    await assert.rejects(
        callFunction("checkAttendance"),
        (error) => error instanceof CallableError &&
          error.code === "unauthenticated",
    );
  });
});
