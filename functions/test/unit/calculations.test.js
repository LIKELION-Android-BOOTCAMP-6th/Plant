// calculations.js 유닛 테스트 (#620)
// Firestore·에뮬레이터 없이 실행된다: npm --prefix functions run test:unit
// 1차 PR에서는 실행 구조 확인용으로 일부만 둔다. 이슈 #620 "계산 로직 유닛 테스트" 표는 2차 PR에서 채운다
const {describe, it} = require("node:test");
const assert = require("node:assert");
const {
  ITEM_COUNT_LIMIT,
  applyItemCountLimit,
  computeBonusBoxDeltas,
  computeItemCountValues,
  computeStudyReward,
  toKstDateKey,
} = require("../../calculations");

const HOUR_MS = 60 * 60 * 1000;

describe("computeStudyReward", () => {
  it("1시간 미만은 보상 없음, 1시간부터 1티어", () => {
    assert.strictEqual(computeStudyReward(HOUR_MS - 1000), null);
    assert.deepStrictEqual(
        computeStudyReward(HOUR_MS),
        {items: ["heart"], box: 1},
    );
  });
});

describe("toKstDateKey", () => {
  it("UTC 15:00(KST 00:00)부터 다음 날짜", () => {
    assert.strictEqual(
        toKstDateKey(Date.parse("2026-11-17T14:59:59.999Z")), "2026-11-17",
    );
    assert.strictEqual(
        toKstDateKey(Date.parse("2026-11-17T15:00:00.000Z")), "2026-11-18",
    );
  });
});

describe("applyItemCountLimit (#886)", () => {
  it("상한은 9,999개", () => {
    assert.strictEqual(ITEM_COUNT_LIMIT, 9999);
  });

  it("상한까지만 늘린다", () => {
    assert.strictEqual(applyItemCountLimit(3, 2), 5);
    assert.strictEqual(applyItemCountLimit(9998, 2), 9999);
    assert.strictEqual(applyItemCountLimit(9999, 1), 9999);
  });

  it("이미 상한을 넘긴 값은 받아도 줄이지도 늘리지도 않는다", () => {
    assert.strictEqual(applyItemCountLimit(12000, 1), 12000);
  });

  it("줄어들 때는 상한 없이 그대로 뺀다", () => {
    assert.strictEqual(applyItemCountLimit(9999, -9), 9990);
    assert.strictEqual(applyItemCountLimit(12000, -10), 11990);
  });

  it("없거나 숫자가 아닌 값은 0으로 본다", () => {
    assert.strictEqual(applyItemCountLimit(undefined, 1), 1);
    assert.strictEqual(applyItemCountLimit(null, 1), 1);
    assert.strictEqual(applyItemCountLimit("5", 1), 1);
    assert.strictEqual(applyItemCountLimit(NaN, 1), 1);
  });
});

describe("computeItemCountValues (#886)", () => {
  it("필드별로 상한을 적용한 저장 값을 만든다", () => {
    assert.deepStrictEqual(
        computeItemCountValues({heart: 9998, box: 1}, {heart: 2, sun: 1}),
        {"item.heart": 9999, "item.sun": 1},
    );
  });

  it("item 맵이 없거나 맵이 아니면 모든 필드를 0으로 본다", () => {
    assert.deepStrictEqual(
        computeItemCountValues(undefined, {heart: 1}), {"item.heart": 1},
    );
    assert.deepStrictEqual(
        computeItemCountValues(7, {heart: 1}), {"item.heart": 1},
    );
  });
});

describe("보너스 박스 열기 + 보유 상한 (#886)", () => {
  const HEART = {field: "heart"};
  const BOX = {field: "box"};
  const GOLD_300 = {gold: 300};

  it("박스 9,999개에서 10개를 열어 박스 1개가 나오면 9,990개", () => {
    const drops = [BOX, ...Array(8).fill(HEART), GOLD_300];
    const deltas = computeBonusBoxDeltas(drops, 10);
    assert.deepStrictEqual(deltas, {items: {box: -9, heart: 8}, gold: 300});
    assert.deepStrictEqual(
        computeItemCountValues({box: 9999, heart: 9995}, deltas.items),
        {"item.box": 9990, "item.heart": 9999},
    );
  });

  it("박스 9,999개에서 연 만큼 박스가 다시 나오면 바꿀 item 값이 없다", () => {
    const deltas = computeBonusBoxDeltas([BOX], 1);
    // 바꿀 값이 없다 → openBonusBoxes가 update를 건너뛰어 9,999개가 그대로 남는다
    assert.deepStrictEqual(deltas, {items: {}, gold: 0});
    assert.deepStrictEqual(
        computeItemCountValues({box: 9999}, deltas.items), {},
    );
  });

  it("나온 재료가 넘치면 9,999개에서 멈춘다", () => {
    const deltas = computeBonusBoxDeltas(Array(5).fill(HEART), 5);
    assert.deepStrictEqual(
        computeItemCountValues({box: 5, heart: 9997}, deltas.items),
        {"item.box": 0, "item.heart": 9999},
    );
  });
});
