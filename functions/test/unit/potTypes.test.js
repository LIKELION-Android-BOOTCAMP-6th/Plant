// potTypes.js 유닛 테스트 (#889)
// Firestore·에뮬레이터 없이 실행된다: npm --prefix functions run test:unit
const {describe, it} = require("node:test");
const assert = require("node:assert");
const {
  DEFAULT_POT_TYPE,
  POT_TYPES,
  isPotTypeId,
  isPotTypeOnSale,
  profileUnlockTarget,
} = require("../../potTypes");

describe("POT_TYPES", () => {
  it("일반 3종 3,000골드 상시, 크리스마스 한정 5,000골드 (docs/POT_TYPES.md)", () => {
    assert.deepStrictEqual(Object.keys(POT_TYPES).sort(),
        ["bamboo1", "cactus1", "sunflower1", "xmas1"]);
    for (const id of ["cactus1", "sunflower1", "bamboo1"]) {
      assert.deepStrictEqual({...POT_TYPES[id]},
          {price: 3000, limited: false, saleEndsAt: null});
    }
    assert.strictEqual(POT_TYPES.xmas1.price, 5000);
    assert.strictEqual(POT_TYPES.xmas1.limited, true);
  });

  it("모든 id가 종류 id 형식이고 번호가 0으로 시작하지 않으며 기본 종류는 표에 없다", () => {
    for (const id of Object.keys(POT_TYPES)) {
      assert.ok(isPotTypeId(id), id);
      // 배포된 앱은 profileImg의 숫자만 레벨로 읽어서
      // "cactus0:3"을 lv3으로 그린다 (docs/POT_TYPES.md id 규칙)
      assert.ok(!/^[a-z]+0/.test(id), id);
    }
    assert.strictEqual(POT_TYPES[DEFAULT_POT_TYPE], undefined);
  });
});

describe("isPotTypeId", () => {
  it("소문자 이름 + 번호, 16자 이하만", () => {
    const valid = ["cactus1", "xmas1", "cactus12", "a1", "a".repeat(15) + "1"];
    for (const value of valid) {
      assert.strictEqual(isPotTypeId(value), true, value);
    }
    const invalid = [
      "default", "cactus", "1", "Cactus1", "cactus_1", "cactus1 ", "1cactus",
      "cactus1a", "a".repeat(16) + "1", "", null, undefined, 1, ["cactus1"],
    ];
    for (const value of invalid) {
      assert.strictEqual(isPotTypeId(value), false, JSON.stringify(value));
    }
  });
});

describe("profileUnlockTarget", () => {
  it("없음·null·\"default\"는 기본 화분", () => {
    for (const value of [undefined, null, "default"]) {
      assert.deepStrictEqual(profileUnlockTarget(value), {kind: "default"});
    }
  });

  it("종류 id 형식은 그 종류 (표에 없는 id도)", () => {
    assert.deepStrictEqual(profileUnlockTarget("cactus1"),
        {kind: "typed", id: "cactus1"});
    assert.deepStrictEqual(profileUnlockTarget("cactus2"),
        {kind: "typed", id: "cactus2"});
  });

  it("그 외 값은 null (갱신하지 않음)", () => {
    for (const value of ["Cactus1", "cactus", "", 1, {}, ["cactus1"]]) {
      assert.strictEqual(profileUnlockTarget(value), null,
          JSON.stringify(value));
    }
  });
});

describe("isPotTypeOnSale", () => {
  const kst = (text) => Date.parse(`${text}+09:00`);

  it("크리스마스 트리는 2027-01-04 23:59 KST까지 판매", () => {
    const onSale = (text) => isPotTypeOnSale("xmas1", kst(text));
    assert.strictEqual(onSale("2026-12-17T12:00:00"), true);
    assert.strictEqual(onSale("2027-01-04T23:59:59.999"), true);
    assert.strictEqual(onSale("2027-01-05T00:00:00"), false);
  });

  it("일반 종류는 상시, 표에 없는 id·기본 종류는 판매하지 않음", () => {
    const later = kst("2030-01-01T00:00:00");
    assert.strictEqual(isPotTypeOnSale("cactus1", later), true);
    for (const id of ["default", "cactus2", "toString", "__proto__"]) {
      assert.strictEqual(isPotTypeOnSale(id, 0), false, id);
    }
  });
});
