// shop.js 유닛 테스트 (#890)
// Firestore·에뮬레이터 없이 실행된다: npm --prefix functions run test:unit
const {describe, it} = require("node:test");
const assert = require("node:assert");
const {ITEM_COUNT_LIMIT} = require("../../calculations");
const {POT_TYPES} = require("../../potTypes");
const {
  DAILY_GOLD_STATUS,
  SHOP_ITEMS,
  SHOP_REJECTION,
  decideDailyGold,
  decideShopPurchase,
  parseShopPurchaseRequest,
} = require("../../shop");

const NOW = Date.parse("2026-12-20T12:00:00+09:00");
const AFTER_XMAS_SALE = POT_TYPES.xmas1.saleEndsAt + 1;

describe("SHOP_ITEMS", () => {
  it("재료 5종 가격이 PRD 가격표와 같고 보너스 박스는 팔지 않는다", () => {
    const prices = Object.fromEntries(
        Object.entries(SHOP_ITEMS).map(([id, {price}]) => [id, price]),
    );
    assert.deepStrictEqual(prices, {
      HEART: 50, SUN: 100, WATER: 250, FERTILIZER: 450, NUTRIENT: 950,
    });
  });
});

describe("parseShopPurchaseRequest", () => {
  const requestId = "req-1";

  it("재료는 수량 1~9,999만 받는다", () => {
    assert.deepStrictEqual(
        parseShopPurchaseRequest(
            {kind: "item", id: "HEART", quantity: 3, requestId},
        ),
        {kind: "item", id: "HEART", quantity: 3, requestId},
    );
    for (const quantity of [0, -1, 1.5, "1", undefined, ITEM_COUNT_LIMIT + 1]) {
      assert.strictEqual(parseShopPurchaseRequest(
          {kind: "item", id: "HEART", quantity, requestId}), null, quantity);
    }
  });

  it("팔지 않는 재료(BOX·골드)와 모르는 id는 거부한다", () => {
    for (const id of ["BOX", "GOLD_300", "heart", "", undefined]) {
      assert.strictEqual(parseShopPurchaseRequest(
          {kind: "item", id, quantity: 1, requestId}), null, id);
    }
  });

  it("화분 종류는 표에 있는 id만, 수량은 없거나 1", () => {
    assert.deepStrictEqual(
        parseShopPurchaseRequest({kind: "potType", id: "cactus1", requestId}),
        {kind: "potType", id: "cactus1", quantity: 1, requestId},
    );
    assert.strictEqual(parseShopPurchaseRequest(
        {kind: "potType", id: "cactus1", quantity: 2, requestId}), null);
    for (const id of ["default", "cactus9", "__proto__"]) {
      assert.strictEqual(parseShopPurchaseRequest(
          {kind: "potType", id, requestId}), null, id);
    }
  });

  it("requestId 형식이 틀리거나 kind를 모르면 거부한다", () => {
    for (const bad of [undefined, "", "a/b", "x".repeat(65)]) {
      assert.strictEqual(parseShopPurchaseRequest(
          {kind: "item", id: "HEART", quantity: 1, requestId: bad}), null);
    }
    assert.strictEqual(parseShopPurchaseRequest(
        {kind: "box", id: "BOX", quantity: 1, requestId}), null);
    assert.strictEqual(parseShopPurchaseRequest(null), null);
  });
});

describe("decideShopPurchase 재료", () => {
  const buyHearts = (quantity) => ({kind: "item", id: "HEART", quantity});

  it("골드를 빼고 재료를 더한 값을 만든다", () => {
    assert.deepStrictEqual(
        decideShopPurchase({gold: 1000, item: {heart: 2}}, buyHearts(3), NOW),
        {cost: 150, updates: {"gold": 850, "item.heart": 5}},
    );
  });

  it("골드가 딱 맞으면 0이 된다", () => {
    assert.deepStrictEqual(
        decideShopPurchase({gold: 150}, buyHearts(3), NOW),
        {cost: 150, updates: {"gold": 0, "item.heart": 3}},
    );
  });

  it("골드가 모자라면 거절한다 (골드·item이 없는 문서도)", () => {
    assert.deepStrictEqual(
        decideShopPurchase({gold: 149}, buyHearts(3), NOW),
        {rejection: SHOP_REJECTION.NOT_ENOUGH_GOLD},
    );
    assert.deepStrictEqual(
        decideShopPurchase({}, buyHearts(1), NOW),
        {rejection: SHOP_REJECTION.NOT_ENOUGH_GOLD},
    );
  });

  it("사면 9,999개를 넘으면 골드가 있어도 거절한다", () => {
    const user = {gold: 1000000, item: {heart: ITEM_COUNT_LIMIT - 2}};
    assert.deepStrictEqual(decideShopPurchase(user, buyHearts(2), NOW).updates,
        {"gold": 1000000 - 100, "item.heart": ITEM_COUNT_LIMIT});
    assert.deepStrictEqual(decideShopPurchase(user, buyHearts(3), NOW),
        {rejection: SHOP_REJECTION.ITEM_LIMIT});
  });
});

describe("decideShopPurchase 화분 종류", () => {
  const buyPot = (id) => ({kind: "potType", id, quantity: 1});

  it("골드를 빼고 가진 종류 목록에 더한다 (목록이 없거나 null이어도)", () => {
    assert.deepStrictEqual(
        decideShopPurchase({gold: 3500, ownedPotTypes: null},
            buyPot("cactus1"), NOW),
        {cost: 3000, updates: {gold: 500, ownedPotTypes: ["cactus1"]}},
    );
    assert.deepStrictEqual(
        decideShopPurchase({gold: 3000, ownedPotTypes: ["bamboo1"]},
            buyPot("cactus1"), NOW).updates,
        {gold: 0, ownedPotTypes: ["bamboo1", "cactus1"]},
    );
  });

  it("이미 가진 종류는 거절한다", () => {
    assert.deepStrictEqual(
        decideShopPurchase({gold: 9999, ownedPotTypes: ["cactus1"]},
            buyPot("cactus1"), NOW),
        {rejection: SHOP_REJECTION.ALREADY_OWNED},
    );
  });

  it("한정판은 판매 기간 안에서만 팔고, 가격은 서버 표 값이다", () => {
    assert.strictEqual(
        decideShopPurchase({gold: 5000}, buyPot("xmas1"), NOW).cost, 5000);
    assert.deepStrictEqual(
        decideShopPurchase({gold: 5000}, buyPot("xmas1"), AFTER_XMAS_SALE),
        {rejection: SHOP_REJECTION.NOT_ON_SALE},
    );
  });

  it("골드가 모자라면 거절한다", () => {
    assert.deepStrictEqual(
        decideShopPurchase({gold: 2999}, buyPot("cactus1"), NOW),
        {rejection: SHOP_REJECTION.NOT_ENOUGH_GOLD},
    );
  });
});

describe("decideDailyGold", () => {
  it("오늘(KST) 받지 않았으면 SUCCESS와 오늘 날짜 키", () => {
    assert.deepStrictEqual(decideDailyGold(undefined, NOW),
        {status: DAILY_GOLD_STATUS.SUCCESS, todayKey: "2026-12-20"});
    assert.deepStrictEqual(decideDailyGold("2026-12-19", NOW),
        {status: DAILY_GOLD_STATUS.SUCCESS, todayKey: "2026-12-20"});
  });

  it("오늘 이미 받았으면 ALREADY_CLAIMED", () => {
    assert.strictEqual(decideDailyGold("2026-12-20", NOW).status,
        DAILY_GOLD_STATUS.ALREADY_CLAIMED);
  });

  it("KST 자정 기준으로 날짜가 바뀐다 (UTC 15:00)", () => {
    const beforeMidnight = Date.parse("2026-12-20T23:59:59+09:00");
    const afterMidnight = Date.parse("2026-12-21T00:00:00+09:00");
    assert.strictEqual(
        decideDailyGold("2026-12-20", beforeMidnight).status,
        DAILY_GOLD_STATUS.ALREADY_CLAIMED);
    assert.deepStrictEqual(decideDailyGold("2026-12-20", afterMidnight),
        {status: DAILY_GOLD_STATUS.SUCCESS, todayKey: "2026-12-21"});
  });
});
