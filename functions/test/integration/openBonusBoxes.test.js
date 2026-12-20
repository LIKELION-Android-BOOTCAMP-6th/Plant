// openBonusBoxes Callable 통합 테스트 (#620, 보유 상한 #886)
// 에뮬레이터에서 실행된다: npm --prefix functions test
// 추첨은 무작위라 무엇이 나왔는지가 아니라, 응답으로 받은 추첨 결과와 저장된 값이 맞는지 확인한다
// (재료 5종이 모두 상한(9,999개)이면 무엇이 나와도 재료는 그대로)
const {describe, it, before} = require("node:test");
const assert = require("node:assert");
const {ITEM_COUNT_LIMIT} = require("../../calculations");
const {
  CallableError, callFunction, clearAuth, clearFirestore, db, uniqueId,
} = require("../helpers/emulator");

// index.js BONUS_BOX_DROP_TABLE의 골드 항목과 같아야 한다
const GOLD_BY_TYPE = {GOLD_300: 300, GOLD_500: 500, GOLD_1000: 1000};
// index.js BONUS_BOX_MAX_OPEN_COUNT (한 번에 열 수 있는 최대 개수)
const OPEN_COUNT = 100;

const START_ITEM = {
  heart: 10, sun: 10, water: 10, fertilizer: 10, nutrient: 10, box: 5,
};
const START_GOLD = 1000;

/**
 * 재료 10개씩·박스 5개·골드 1000을 가진 유저를 만든다.
 * @return {Promise<{uid: string, userRef:
 *     FirebaseFirestore.DocumentReference}>}
 */
async function seedUser() {
  const uid = uniqueId("user");
  const userRef = db.collection("users").doc(uid);
  await userRef.set({item: START_ITEM, gold: START_GOLD});
  return {uid, userRef};
}

/**
 * seedUser 유저가 박스를 열어 items가 나왔을 때 저장돼야 할 값을 계산한다.
 * 재료·박스 항목은 이름을 소문자로 바꾸면 item 필드 이름이다 (index.js BONUS_BOX_DROP_TABLE)
 * @param {string[]} items 응답으로 받은 추첨 결과
 * @return {{item: Object<string, number>, gold: number}}
 */
function expectedUser(items) {
  const item = {...START_ITEM, box: START_ITEM.box - items.length};
  let gold = START_GOLD;
  for (const type of items) {
    const field = type.toLowerCase();
    if (GOLD_BY_TYPE[type]) {
      gold += GOLD_BY_TYPE[type];
    } else {
      assert.ok(field in item, `모르는 항목: ${type}`);
      item[field]++;
    }
  }
  return {item, gold};
}

/**
 * 호출이 code로 거절되고 유저·박스 기록이 그대로인지 확인한다.
 * @param {{uid: string, userRef: FirebaseFirestore.DocumentReference}} user
 * @param {*} data Callable에 보낼 값
 * @param {string} code
 * @return {Promise<void>}
 */
async function assertRejected({uid, userRef}, data, code) {
  const label = JSON.stringify(data);
  await assert.rejects(
      callFunction("openBonusBoxes", data, {uid}),
      (error) => {
        assert.ok(error instanceof CallableError, `${label}: ${error}`);
        assert.strictEqual(error.code, code, label);
        return true;
      },
      label,
  );
  assert.deepStrictEqual(
      (await userRef.get()).data(), {item: START_ITEM, gold: START_GOLD}, label,
  );
  const openings = await userRef.collection("boxOpenings").get();
  assert.strictEqual(openings.size, 0, label);
}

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

  it("5개 중 3개를 열면 뽑힌 결과만큼 바뀌고 결과를 저장한다", async () => {
    const {uid, userRef} = await seedUser();
    const requestId = uniqueId("req");

    const {items} = await callFunction(
        "openBonusBoxes", {count: 3, requestId}, {uid},
    );

    assert.strictEqual(items.length, 3);
    assert.deepStrictEqual((await userRef.get()).data(), expectedUser(items));
    const opening =
        (await userRef.collection("boxOpenings").doc(requestId).get()).data();
    assert.strictEqual(opening.count, 3);
    assert.deepStrictEqual(opening.items, items);
  });

  it("같은 requestId로 다시 부르면 저장된 결과를 주고 더 차감하지 않는다", async () => {
    const {uid, userRef} = await seedUser();
    const data = {count: 3, requestId: uniqueId("req")};

    const first = await callFunction("openBonusBoxes", data, {uid});
    const second = await callFunction("openBonusBoxes", data, {uid});

    assert.deepStrictEqual(second, first);
    assert.deepStrictEqual(
        (await userRef.get()).data(), expectedUser(first.items),
    );
  });

  it("같은 requestId가 동시에 와도 한 번만 연다", async () => {
    const {uid, userRef} = await seedUser();
    const data = {count: 3, requestId: uniqueId("req")};

    const [first, second] = await Promise.all([
      callFunction("openBonusBoxes", data, {uid}),
      callFunction("openBonusBoxes", data, {uid}),
    ]);

    assert.deepStrictEqual(second, first);
    assert.deepStrictEqual(
        (await userRef.get()).data(), expectedUser(first.items),
    );
  });

  it("가진 것보다 많이 열면 failed-precondition이고 아무것도 바꾸지 않는다", async () => {
    await assertRejected(
        await seedUser(),
        {count: START_ITEM.box + 1, requestId: uniqueId("req")},
        "failed-precondition",
    );
  });

  it("개수가 1~100 정수가 아니면 invalid-argument", async () => {
    const user = await seedUser();
    for (const count of [0, -1, 101, 1.5, "3", null, undefined]) {
      await assertRejected(
          user, {count, requestId: uniqueId("req")}, "invalid-argument",
      );
    }
  });

  it("requestId가 형식에 맞지 않으면 invalid-argument", async () => {
    const user = await seedUser();
    const invalidIds = ["", "a/b", "한글", "a".repeat(65), 1, undefined];
    for (const requestId of invalidIds) {
      await assertRejected(user, {count: 1, requestId}, "invalid-argument");
    }
  });

  it("로그인하지 않으면 unauthenticated", async () => {
    await assert.rejects(
        callFunction("openBonusBoxes", {count: 1, requestId: uniqueId("req")}),
        (error) => error instanceof CallableError &&
          error.code === "unauthenticated",
    );
  });

  it("유저 문서가 없으면 not-found이고 새로 만들지 않는다", async () => {
    const uid = uniqueId("user");

    await assert.rejects(
        callFunction(
            "openBonusBoxes", {count: 1, requestId: uniqueId("req")}, {uid},
        ),
        (error) => error instanceof CallableError && error.code === "not-found",
    );

    const user = await db.collection("users").doc(uid).get();
    assert.strictEqual(user.exists, false);
  });
});
