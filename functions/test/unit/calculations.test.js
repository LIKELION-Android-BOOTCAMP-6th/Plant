// calculations.js 유닛 테스트 (#620)
// Firestore·에뮬레이터 없이 실행된다: npm --prefix functions run test:unit
const {describe, it} = require("node:test");
const assert = require("node:assert");
const {Timestamp} = require("firebase-admin/firestore");
const {
  ATTENDANCE_STATUS,
  ITEM_COUNT_LIMIT,
  applyItemCountLimit,
  computeBonusBoxDeltas,
  computeItemCountValues,
  computeStudyReward,
  computeUnlockedProfileLevel,
  decideAttendance,
  isStaleStudying,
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

  it("각 티어는 경계 시각부터 적용되고 1초 모자라면 아래 티어", () => {
    const tier1 = {items: ["heart"], box: 1};
    const tier3 = {items: ["heart", "sun"], box: 2};
    const tier5 = {items: ["heart", "sun", "water"], box: 3};
    const tier7 = {items: ["heart", "sun", "water", "fertilizer"], box: 4};
    const tier9 = {
      items: ["heart", "sun", "water", "fertilizer", "nutrient"], box: 5,
    };
    const cases = [
      [3, tier1, tier3],
      [5, tier3, tier5],
      [7, tier5, tier7],
      [9, tier7, tier9],
    ];
    for (const [hours, below, reached] of cases) {
      assert.deepStrictEqual(
          computeStudyReward(hours * HOUR_MS - 1000), below,
          `${hours}시간 1초 전`,
      );
      assert.deepStrictEqual(
          computeStudyReward(hours * HOUR_MS), reached, `${hours}시간`,
      );
    }
    // 가장 높은 티어를 넘어도 9시간 티어
    assert.deepStrictEqual(computeStudyReward(10 * HOUR_MS), tier9);
  });

  it("숫자가 아니거나 유한하지 않거나 음수면 보상 없음", () => {
    const invalid = [
      undefined, null, "3600000", {}, NaN, Infinity, -Infinity, -HOUR_MS, 0,
    ];
    for (const value of invalid) {
      assert.strictEqual(computeStudyReward(value), null, String(value));
    }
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

  it("해가 바뀌는 경계도 KST 기준", () => {
    assert.strictEqual(
        toKstDateKey(Date.parse("2026-12-31T14:59:59.999Z")), "2026-12-31",
    );
    assert.strictEqual(
        toKstDateKey(Date.parse("2026-12-31T15:00:00.000Z")), "2027-01-01",
    );
  });
});

describe("decideAttendance", () => {
  const TODAY = "2026-11-18";
  const success = (newCount) => ({status: ATTENDANCE_STATUS.SUCCESS, newCount});

  it("기록이 없으면 1회차", () => {
    assert.deepStrictEqual(decideAttendance(undefined, TODAY), success(1));
    assert.deepStrictEqual(decideAttendance(null, TODAY), success(1));
    assert.deepStrictEqual(decideAttendance({}, TODAY), success(1));
  });

  it("이번 달 다른 날 출석했으면 +1회차 (28회차까지)", () => {
    assert.deepStrictEqual(
        decideAttendance({count: 5, lastCheckedDate: "2026-11-17"}, TODAY),
        success(6),
    );
    assert.deepStrictEqual(
        decideAttendance({count: 27, lastCheckedDate: "2026-11-17"}, TODAY),
        success(28),
    );
  });

  it("오늘 이미 출석했으면 ALREADY_CHECKED", () => {
    assert.deepStrictEqual(
        decideAttendance({count: 5, lastCheckedDate: TODAY}, TODAY),
        {status: ATTENDANCE_STATUS.ALREADY_CHECKED},
    );
  });

  it("지난달에 출석했으면 횟수와 관계없이 1회차 (작년 같은 달 포함)", () => {
    assert.deepStrictEqual(
        decideAttendance(
            {count: 12, lastCheckedDate: "2026-10-31"}, "2026-11-01",
        ),
        success(1),
    );
    assert.deepStrictEqual(
        decideAttendance({count: 28, lastCheckedDate: "2026-10-28"}, TODAY),
        success(1),
    );
    assert.deepStrictEqual(
        decideAttendance({count: 5, lastCheckedDate: "2025-11-17"}, TODAY),
        success(1),
    );
  });

  it("이번 달 28회를 채웠으면 MONTH_COMPLETED (28회차를 채운 당일 포함)", () => {
    const full = {count: 28, lastCheckedDate: "2026-11-28"};
    const completed = {status: ATTENDANCE_STATUS.MONTH_COMPLETED};
    assert.deepStrictEqual(decideAttendance(full, "2026-11-29"), completed);
    assert.deepStrictEqual(decideAttendance(full, "2026-11-28"), completed);
  });

  it("count가 정수가 아니면 0회로 본다", () => {
    for (const count of [undefined, null, "5", 2.5, NaN]) {
      assert.deepStrictEqual(
          decideAttendance({count, lastCheckedDate: "2026-11-17"}, TODAY),
          success(1),
          String(count),
      );
    }
  });

  it("lastCheckedDate가 문자열이 아니면 기록 없음으로 본다", () => {
    for (const lastCheckedDate of [undefined, null, 20261118, {}]) {
      assert.deepStrictEqual(
          decideAttendance({count: 5, lastCheckedDate}, TODAY),
          success(1),
          String(lastCheckedDate),
      );
    }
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

describe("computeBonusBoxDeltas", () => {
  it("박스 3개를 열어 박스 1개·골드 2개가 나오면 박스 -2, 골드는 합산", () => {
    const drops = [{field: "box"}, {gold: 300}, {gold: 1000}];
    assert.deepStrictEqual(
        computeBonusBoxDeltas(drops, 3), {items: {box: -2}, gold: 1300},
    );
  });

  it("같은 재료가 여러 번 나오면 합치고, 나오지 않은 재료는 넣지 않는다", () => {
    const drops = [{field: "heart"}, {field: "sun"}, {field: "heart"}];
    assert.deepStrictEqual(
        computeBonusBoxDeltas(drops, 3),
        {items: {box: -3, heart: 2, sun: 1}, gold: 0},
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

describe("computeUnlockedProfileLevel", () => {
  it("새 레벨이 높을 때만 올린다 (같거나 낮으면 null)", () => {
    assert.strictEqual(computeUnlockedProfileLevel(3, 5), 5);
    assert.strictEqual(computeUnlockedProfileLevel(3, 3), null);
    assert.strictEqual(computeUnlockedProfileLevel(3, 2), null);
  });

  it("최고 레벨 6까지만 올린다", () => {
    assert.strictEqual(computeUnlockedProfileLevel(3, 7), 6);
    assert.strictEqual(computeUnlockedProfileLevel(6, 7), null);
  });

  it("새 레벨이 정수가 아니면 갱신하지 않는다", () => {
    for (const level of [undefined, null, "3", 2.5, NaN]) {
      assert.strictEqual(
          computeUnlockedProfileLevel(1, level), null, String(level),
      );
    }
  });

  it("저장된 값이 없거나 정수가 아니면 0으로 본다", () => {
    for (const stored of [undefined, null, "5", 2.5]) {
      assert.strictEqual(
          computeUnlockedProfileLevel(stored, 2), 2, String(stored),
      );
    }
  });
});

describe("isStaleStudying", () => {
  const CUTOFF_MS = Date.parse("2026-11-18T00:00:00.000Z");

  it("기준 시각보다 이전만 오래된 것 (같은 시각은 아님)", () => {
    const at = (ms) => isStaleStudying(Timestamp.fromMillis(ms), CUTOFF_MS);
    assert.strictEqual(at(CUTOFF_MS - 1), true);
    assert.strictEqual(at(CUTOFF_MS), false);
    assert.strictEqual(at(CUTOFF_MS + 1), false);
  });

  it("updatedAt이 없거나 Timestamp가 아니면 오래된 것으로 본다", () => {
    const invalid = [undefined, null, CUTOFF_MS + 1, new Date(CUTOFF_MS + 1)];
    for (const value of invalid) {
      assert.strictEqual(
          isStaleStudying(value, CUTOFF_MS), true, String(value),
      );
    }
  });
});
