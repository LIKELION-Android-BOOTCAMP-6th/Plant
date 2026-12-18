// 상점 Callable 통합 테스트 (#890): purchaseShopItem, claimDailyGold
// 에뮬레이터에서 실행된다: npm --prefix functions test
// 판정 세부(가격·상한·판매 기간)는 test/unit/shop.test.js가 확인한다.
// 여기서는 트랜잭션 저장·중복 요청·거절 시 그대로인지를 확인한다
const {describe, it, before} = require("node:test");
const assert = require("node:assert");
const {ITEM_COUNT_LIMIT, toKstDateKey} = require("../../calculations");
const {
  CallableError, callFunction, clearAuth, clearFirestore, db, uniqueId,
} = require("../helpers/emulator");

/**
 * code·message가 같은 CallableError인지 확인하는 assert.rejects 검사 함수를 만든다.
 * @param {string} code
 * @param {string} message
 * @return {function(*): boolean}
 */
function isCallableError(code, message) {
  return (error) => error instanceof CallableError &&
    error.code === code && error.message === `${code}: ${message}`;
}

describe("purchaseShopItem", () => {
  before(async () => {
    await Promise.all([clearFirestore(), clearAuth()]);
  });

  it("재료를 사면 골드가 줄고 재료가 늘며, 같은 requestId는 한 번만 처리한다", async () => {
    const uid = uniqueId("user");
    const userRef = db.collection("users").doc(uid);
    await userRef.set({gold: 1000, item: {heart: 2, sun: 1}});
    const data = {kind: "item", id: "HEART", quantity: 3, requestId: "req-1"};

    const first = await callFunction("purchaseShopItem", data, {uid});
    // 응답을 받지 못해 앱이 같은 requestId로 다시 보낸 경우
    const second = await callFunction("purchaseShopItem", data, {uid});

    const expected = {kind: "item", id: "HEART", quantity: 3, cost: 150};
    assert.deepStrictEqual(first, expected);
    assert.deepStrictEqual(second, expected);
    const user = (await userRef.get()).data();
    assert.strictEqual(user.gold, 850);
    assert.deepStrictEqual(user.item, {heart: 5, sun: 1});
    const saved = await userRef.collection("shopPurchases").doc("req-1").get();
    assert.ok(saved.exists);
  });

  it("동시에 온 같은 요청(연타)도 한 번만 차감한다", async () => {
    const uid = uniqueId("user");
    const userRef = db.collection("users").doc(uid);
    await userRef.set({gold: 1000, item: {}});
    const data = {kind: "item", id: "SUN", quantity: 2, requestId: "req-2"};

    await Promise.all([
      callFunction("purchaseShopItem", data, {uid}),
      callFunction("purchaseShopItem", data, {uid}),
    ]);

    const user = (await userRef.get()).data();
    assert.strictEqual(user.gold, 800);
    assert.strictEqual(user.item.sun, 2);
  });

  it("골드가 모자라면 거절하고 아무것도 바꾸지 않는다", async () => {
    const uid = uniqueId("user");
    const userRef = db.collection("users").doc(uid);
    await userRef.set({gold: 949, item: {nutrient: 0}});

    await assert.rejects(
        callFunction("purchaseShopItem",
            {kind: "item", id: "NUTRIENT", quantity: 1, requestId: "req-3"},
            {uid}),
        isCallableError("failed-precondition", "골드가 부족해요."),
    );

    const user = (await userRef.get()).data();
    assert.strictEqual(user.gold, 949);
    assert.strictEqual(user.item.nutrient, 0);
    const saved = await userRef.collection("shopPurchases").doc("req-3").get();
    assert.ok(!saved.exists);
  });

  it("사면 9,999개를 넘는 수량은 거절한다", async () => {
    const uid = uniqueId("user");
    const userRef = db.collection("users").doc(uid);
    await userRef.set({gold: 100000, item: {water: ITEM_COUNT_LIMIT - 1}});

    await assert.rejects(
        callFunction("purchaseShopItem",
            {kind: "item", id: "WATER", quantity: 2, requestId: "req-4"},
            {uid}),
        isCallableError("failed-precondition",
            "재료는 종류별로 9,999개까지 가질 수 있어요."),
    );

    const user = (await userRef.get()).data();
    assert.strictEqual(user.gold, 100000);
    assert.strictEqual(user.item.water, ITEM_COUNT_LIMIT - 1);
  });

  it("화분 종류를 사면 가진 종류에 더하고, 다시 사려 하면 거절한다", async () => {
    const uid = uniqueId("user");
    const userRef = db.collection("users").doc(uid);
    await userRef.set({gold: 7000, ownedPotTypes: null});

    const result = await callFunction("purchaseShopItem",
        {kind: "potType", id: "cactus1", requestId: "req-5"}, {uid});
    await assert.rejects(
        callFunction("purchaseShopItem",
            {kind: "potType", id: "cactus1", requestId: "req-6"}, {uid}),
        isCallableError("failed-precondition", "이미 가진 화분이에요."),
    );

    assert.deepStrictEqual(result,
        {kind: "potType", id: "cactus1", quantity: 1, cost: 3000});
    const user = (await userRef.get()).data();
    assert.strictEqual(user.gold, 4000);
    assert.deepStrictEqual(user.ownedPotTypes, ["cactus1"]);
  });

  it("잘못된 요청은 invalid-argument로 거부한다", async () => {
    const uid = uniqueId("user");
    await db.collection("users").doc(uid).set({gold: 1000});

    await assert.rejects(
        callFunction("purchaseShopItem",
            {kind: "item", id: "BOX", quantity: 1, requestId: "req-7"}, {uid}),
        isCallableError("invalid-argument", "잘못된 요청이에요."),
    );
  });

  it("로그인하지 않으면 거부한다", async () => {
    await assert.rejects(
        callFunction("purchaseShopItem",
            {kind: "item", id: "HEART", quantity: 1, requestId: "req-8"}),
        isCallableError("unauthenticated", "로그인이 필요합니다."),
    );
  });
});

describe("claimDailyGold", () => {
  before(async () => {
    await Promise.all([clearFirestore(), clearAuth()]);
  });

  it("하루에 한 번만 100골드를 주고 오늘 KST 날짜를 저장한다", async () => {
    const uid = uniqueId("user");
    const userRef = db.collection("users").doc(uid);
    await userRef.set({gold: 50});
    // 호출 중 KST 자정이 지날 수 있어 전후 날짜를 모두 허용한다
    const keyBefore = toKstDateKey(Date.now());

    const first = await callFunction("claimDailyGold", {}, {uid});
    const second = await callFunction("claimDailyGold", {}, {uid});

    const keyAfter = toKstDateKey(Date.now());
    assert.deepStrictEqual(first, {status: "SUCCESS", amount: 100});
    // 두 호출 사이에 자정이 지나지 않았다면 두 번째는 이미 받음
    if (keyBefore === keyAfter) {
      assert.deepStrictEqual(second, {status: "ALREADY_CLAIMED", amount: 0});
    }
    const user = (await userRef.get()).data();
    assert.strictEqual(user.gold, keyBefore === keyAfter ? 150 : 250);
    assert.ok([keyBefore, keyAfter].includes(user.dailyGoldClaimedDate),
        `dailyGoldClaimedDate: ${user.dailyGoldClaimedDate}`);
  });

  it("동시에 두 번 눌러도 한 번만 준다", async () => {
    const uid = uniqueId("user");
    const userRef = db.collection("users").doc(uid);
    await userRef.set({gold: 0});
    const keyBefore = toKstDateKey(Date.now());

    const results = await Promise.all([
      callFunction("claimDailyGold", {}, {uid}),
      callFunction("claimDailyGold", {}, {uid}),
    ]);

    const keyAfter = toKstDateKey(Date.now());
    const succeeded = results.filter((r) => r.status === "SUCCESS").length;
    const user = (await userRef.get()).data();
    assert.strictEqual(user.gold, succeeded * 100);
    // 두 호출이 KST 자정을 사이에 두면 둘 다 성공할 수 있다
    if (keyBefore === keyAfter) assert.strictEqual(succeeded, 1);
  });

  it("어제 받았으면 오늘 다시 받는다 (서버 날짜 기준)", async () => {
    const uid = uniqueId("user");
    const userRef = db.collection("users").doc(uid);
    await userRef.set({gold: 0, dailyGoldClaimedDate: "2000-01-01"});

    const result = await callFunction("claimDailyGold", {}, {uid});

    assert.deepStrictEqual(result, {status: "SUCCESS", amount: 100});
    assert.strictEqual((await userRef.get()).get("gold"), 100);
  });
});
