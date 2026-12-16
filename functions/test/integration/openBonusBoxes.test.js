// openBonusBoxes Callable 보유 상한 통합 테스트 (#886)
// 에뮬레이터에서 실행된다: npm --prefix functions test
// 추첨은 무작위라 결과에 따라 기대값이 달라지지 않도록 만든다
// - 재료 5종이 모두 상한(9,999개)이면 무엇이 나와도 재료는 그대로
// - 박스·골드는 응답으로 받은 추첨 결과로 기대값을 계산한다
const {describe, it, before} = require("node:test");
const assert = require("node:assert");
const {ITEM_COUNT_LIMIT} = require("../../calculations");
const {
  callFunction, clearAuth, clearFirestore, db, uniqueId,
} = require("../helpers/emulator");

// index.js BONUS_BOX_DROP_TABLE의 골드 항목과 같아야 한다
const GOLD_BY_TYPE = {GOLD_300: 300, GOLD_500: 500, GOLD_1000: 1000};
// index.js BONUS_BOX_MAX_OPEN_COUNT (한 번에 열 수 있는 최대 개수)
const OPEN_COUNT = 100;

describe("openBonusBoxes", () => {
  before(async () => {
    await Promise.all([clearFirestore(), clearAuth()]);
  });

  it("재료가 모두 9,999개면 그대로 두고, 박스·골드는 추첨 결과대로 반영한다", async () => {
    const uid = uniqueId("user");
    const userRef = db.collection("users").doc(uid);
    await userRef.set({
      item: {
        heart: ITEM_COUNT_LIMIT,
        sun: ITEM_COUNT_LIMIT,
        water: ITEM_COUNT_LIMIT,
        fertilizer: ITEM_COUNT_LIMIT,
        nutrient: ITEM_COUNT_LIMIT,
        box: ITEM_COUNT_LIMIT,
      },
      gold: 0,
    });

    const {items} = await callFunction(
        "openBonusBoxes",
        {count: OPEN_COUNT, requestId: uniqueId("req")},
        {uid},
    );

    assert.strictEqual(items.length, OPEN_COUNT);
    const boxDrops = items.filter((type) => type === "BOX").length;
    const gold = items
        .reduce((sum, type) => sum + (GOLD_BY_TYPE[type] || 0), 0);
    const user = (await userRef.get()).data();
    assert.deepStrictEqual(user.item, {
      heart: ITEM_COUNT_LIMIT,
      sun: ITEM_COUNT_LIMIT,
      water: ITEM_COUNT_LIMIT,
      fertilizer: ITEM_COUNT_LIMIT,
      nutrient: ITEM_COUNT_LIMIT,
      box: ITEM_COUNT_LIMIT - OPEN_COUNT + boxDrops,
    });
    assert.strictEqual(user.gold, gold);
  });
});
