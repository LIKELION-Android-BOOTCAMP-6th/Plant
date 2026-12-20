// checkAttendance Callable 통합 테스트 (#620)
// 에뮬레이터에서 실행된다: npm --prefix functions test
// 함수는 서버 시각(Date.now())을 쓰므로 날짜를 넣을 수 없다 → 저장된 출석 정보를 오늘에 맞춰 만든다
// ⚠️ 테스트 도중 KST 자정이 지나면 실패할 수 있다
//    (두 번 호출하는 테스트는 날이 바뀔 때, 이번 달 기록을 쓰는 테스트는 달이 바뀔 때)
//    날짜 경계 판정 자체는 test/unit/calculations.test.js에서 확인한다
const {describe, it, before} = require("node:test");
const assert = require("node:assert");
const {toKstDateKey} = require("../../calculations");
const {
  CallableError, callFunction, clearAuth, clearFirestore, db, uniqueId,
} = require("../helpers/emulator");

// index.js ATTENDANCE_REWARD_TABLE과 같아야 한다 (없는 회차는 보상 없음)
const EXPECTED_REWARDS = {
  2: {item: "heart", amount: 1},
  4: {item: "sun", amount: 1},
  7: {gold: 100},
  9: {item: "water", amount: 1},
  12: {item: "heart", amount: 1},
  14: {gold: 200},
  17: {item: "sun", amount: 1},
  20: {item: "fertilizer", amount: 1},
  21: {gold: 300},
  23: {item: "water", amount: 1},
  25: {item: "nutrient", amount: 1},
  28: {gold: 500},
};
const MONTHLY_LIMIT = 28;

/**
 * 이번 달에 count회 출석했고 오늘은 아직인 dailyCheckThisMonth 값을 만든다.
 * 날짜는 오늘과 같은 달의 다른 날이면 된다 (판정은 앞 7자리 비교와 오늘 날짜와 같은지만 본다).
 * 호출 중 날짜가 바뀌어도 같은 날이 되지 않게 오늘·내일이 될 수 없는 날을 쓴다 (1일이면 15일, 아니면 1일)
 * @param {number} count
 * @return {{count: number, lastCheckedDate: string}}
 */
function checkedThisMonth(count) {
  const todayKey = toKstDateKey(Date.now());
  const otherDay = todayKey.endsWith("-01") ? "15" : "01";
  return {count, lastCheckedDate: `${todayKey.slice(0, 8)}${otherDay}`};
}

/**
 * 응답의 서버 날짜(todayKst)가 호출 시점의 KST 날짜인지 확인하고, 나머지 값만 돌려준다 (#882).
 * 호출 중 KST 자정이 지날 수 있어 전후 날짜를 모두 허용한다
 * @param {Object} result checkAttendance 응답
 * @param {string} keyBefore 호출 전 날짜 키
 * @return {Object} todayKst를 뺀 응답
 */
function checkServerDate(result, keyBefore) {
  const {todayKst, ...rest} = result;
  assert.ok(
      [keyBefore, toKstDateKey(Date.now())].includes(todayKst),
      `todayKst: ${todayKst}`,
  );
  return rest;
}

/**
 * 지난달 마지막 날의 날짜 키.
 * @return {string}
 */
function lastDayOfPreviousMonth() {
  const [year, month] = toKstDateKey(Date.now()).split("-").map(Number);
  // Date.UTC의 월은 0부터 → month - 1이 이번 달이고, 0일은 지난달 마지막 날
  return new Date(Date.UTC(year, month - 1, 0)).toISOString().slice(0, 10);
}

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
        checkServerDate(result, keyBefore),
        {status: "SUCCESS", newCount: 1, reward: null},
    );
    const monthCheck = (await userRef.get()).get("dailyCheckThisMonth");
    assert.strictEqual(monthCheck.count, 1);
    assert.ok(
        [keyBefore, keyAfter].includes(monthCheck.lastCheckedDate),
        `lastCheckedDate: ${monthCheck.lastCheckedDate}`,
    );
    // 앱은 이 둘을 비교해 "오늘 출석 완료"를 표시한다 (#882)
    assert.strictEqual(result.todayKst, monthCheck.lastCheckedDate);
  });

  it("출석 보상 재료도 9,999개까지만 지급한다 (#886)", async () => {
    const uid = uniqueId("user");
    const userRef = db.collection("users").doc(uid);
    // 이번 달 1회 출석한 상태로 만든다 → 이번 출석이 2회차(하트 1개 보상)
    await userRef.set({
      item: {heart: 9999, sun: 3},
      dailyCheckThisMonth: checkedThisMonth(1),
    });

    const keyBefore = toKstDateKey(Date.now());
    const result = await callFunction("checkAttendance", {}, {uid});

    assert.deepStrictEqual(checkServerDate(result, keyBefore), {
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

  it("같은 날 두 번 호출하면 두 번째는 ALREADY_CHECKED이고 보상은 1번만", async () => {
    const uid = uniqueId("user");
    const userRef = db.collection("users").doc(uid);
    await userRef.set({
      item: {heart: 0}, dailyCheckThisMonth: checkedThisMonth(1),
    });

    const first = await callFunction("checkAttendance", {}, {uid});
    const afterFirst = (await userRef.get()).data();
    const keyBefore = toKstDateKey(Date.now());
    const second = await callFunction("checkAttendance", {}, {uid});

    assert.strictEqual(first.status, "SUCCESS");
    assert.strictEqual(afterFirst.item.heart, 1);
    assert.deepStrictEqual(
        checkServerDate(second, keyBefore), {status: "ALREADY_CHECKED"},
    );
    assert.deepStrictEqual((await userRef.get()).data(), afterFirst);
  });

  it("동시에 두 번 호출해도 한 번만 출석된다", async () => {
    const uid = uniqueId("user");
    const userRef = db.collection("users").doc(uid);
    await userRef.set({gold: 0, dailyCheckThisMonth: checkedThisMonth(6)});

    const results = await Promise.all([
      callFunction("checkAttendance", {}, {uid}),
      callFunction("checkAttendance", {}, {uid}),
    ]);

    assert.deepStrictEqual(
        results.map((result) => result.status).sort(),
        ["ALREADY_CHECKED", "SUCCESS"],
    );
    const user = (await userRef.get()).data();
    assert.strictEqual(user.gold, 100);
    assert.strictEqual(user.dailyCheckThisMonth.count, 7);
  });

  it("1~28회차 보상을 표대로 지급한다", async () => {
    const item = {heart: 10, sun: 10, water: 10, fertilizer: 10, nutrient: 10};
    for (let round = 1; round <= MONTHLY_LIMIT; round++) {
      const uid = uniqueId("user");
      const userRef = db.collection("users").doc(uid);
      await userRef.set({
        item, gold: 1000, dailyCheckThisMonth: checkedThisMonth(round - 1),
      });

      const keyBefore = toKstDateKey(Date.now());
      const result = await callFunction("checkAttendance", {}, {uid});

      const reward = EXPECTED_REWARDS[round] || null;
      assert.deepStrictEqual(
          checkServerDate(result, keyBefore),
          {status: "SUCCESS", newCount: round, reward},
      );
      const expectedItem = {...item};
      if (reward && reward.item) expectedItem[reward.item] += reward.amount;
      const user = (await userRef.get()).data();
      assert.deepStrictEqual(user.item, expectedItem, `${round}회차 재료`);
      assert.strictEqual(
          user.gold, 1000 + ((reward && reward.gold) || 0), `${round}회차 골드`,
      );
      assert.strictEqual(user.dailyCheckThisMonth.count, round);
    }
  });

  it("지난달에 28회를 채웠어도 이번 달 첫 출석은 1회차부터 다시 센다", async () => {
    const uid = uniqueId("user");
    const userRef = db.collection("users").doc(uid);
    await userRef.set({
      dailyCheckThisMonth: {
        count: MONTHLY_LIMIT, lastCheckedDate: lastDayOfPreviousMonth(),
      },
    });

    const keyBefore = toKstDateKey(Date.now());
    const result = await callFunction("checkAttendance", {}, {uid});

    assert.deepStrictEqual(
        checkServerDate(result, keyBefore),
        {status: "SUCCESS", newCount: 1, reward: null},
    );
    assert.strictEqual(
        (await userRef.get()).get("dailyCheckThisMonth.count"), 1,
    );
  });

  it("이번 달 28회를 채웠으면 MONTH_COMPLETED이고 아무것도 바꾸지 않는다", async () => {
    const uid = uniqueId("user");
    const userRef = db.collection("users").doc(uid);
    const user = {
      gold: 0, dailyCheckThisMonth: checkedThisMonth(MONTHLY_LIMIT),
    };
    await userRef.set(user);

    const keyBefore = toKstDateKey(Date.now());
    const result = await callFunction("checkAttendance", {}, {uid});

    assert.deepStrictEqual(
        checkServerDate(result, keyBefore), {status: "MONTH_COMPLETED"},
    );
    assert.deepStrictEqual((await userRef.get()).data(), user);
  });

  it("유저 문서가 없으면 not-found + USER_NOT_FOUND이고 새로 만들지 않는다", async () => {
    const uid = uniqueId("user");

    await assert.rejects(
        callFunction("checkAttendance", {}, {uid}),
        (error) => {
          assert.ok(error instanceof CallableError, String(error));
          assert.strictEqual(error.code, "not-found");
          assert.deepStrictEqual(error.details, {reason: "USER_NOT_FOUND"});
          return true;
        },
    );

    const user = await db.collection("users").doc(uid).get();
    assert.strictEqual(user.exists, false);
  });
});
