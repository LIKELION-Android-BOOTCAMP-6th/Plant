// unlockProfileLevelOnPotLevelUp 트리거 통합 테스트 (#598, #889)
// 에뮬레이터에서 실행된다: npm --prefix functions test
// 화분 종류(potType)에 따라 기본 화분 해금 레벨(unlockedProfileLevel) 또는
// 종류별 해금 레벨(unlockedProfileLevels[id])을 올리는지 확인한다 (docs/POT_TYPES.md)
const {describe, it, before} = require("node:test");
const assert = require("node:assert");
const {unlockProfileLevel} = require("../../profileUnlock");
const {
  clearFirestore, db, getReadOnlyTransactionDb, uniqueId, waitForDoc,
} = require("../helpers/emulator");

/**
 * 유저와 레벨 0 화분을 만든다.
 * @param {Object} user 유저 문서 필드
 * @param {Object} pots 화분 ID → 화분 필드 덮어쓰기
 * @return {Promise<FirebaseFirestore.DocumentReference>} 유저 문서
 */
async function seedUser(user, pots) {
  const userRef = db.collection("users").doc(uniqueId("user"));
  await userRef.set(user);
  for (const [potId, fields] of Object.entries(pots)) {
    await userRef.collection("pots").doc(potId).set({
      name: "화분", potTotalStudyingTime: 0, potLevel: 0, isCompleted: false,
      ...fields,
    });
  }
  return userRef;
}

/**
 * 앱의 레벨업처럼 화분의 potLevel을 바꾼다.
 * @param {FirebaseFirestore.DocumentReference} userRef
 * @param {string} potId
 * @param {number} potLevel
 * @return {Promise<void>}
 */
async function levelUp(userRef, potId, potLevel) {
  await userRef.collection("pots").doc(potId).update({potLevel});
}

// 쓰면 바로 실패하는 db. Firestore를 읽지도 쓰지도 않고 끝나는지 확인할 때 넘긴다
const untouchableDb = new Proxy({}, {
  get(target, property) {
    throw new Error(`db.${String(property)}을(를) 쓰면 안 됨`);
  },
});

describe("unlockProfileLevelOnPotLevelUp", () => {
  before(async () => {
    await clearFirestore();
  });

  it("potType이 없는 화분(배포된 앱)은 unlockedProfileLevel을 올린다", async () => {
    const userRef = await seedUser({unlockedProfileLevel: 1}, {pot1: {}});

    await levelUp(userRef, "pot1", 2);

    const user = await waitForDoc(
        userRef, (data) => data.unlockedProfileLevel === 2,
    );
    assert.strictEqual(user.unlockedProfileLevels, undefined);
  });

  it("potType \"default\"도 기본 화분으로 본다", async () => {
    const userRef = await seedUser(
        {unlockedProfileLevel: 0, unlockedProfileLevels: {cactus1: 1}},
        {pot1: {potType: "default"}},
    );

    await levelUp(userRef, "pot1", 1);

    const user = await waitForDoc(
        userRef, (data) => data.unlockedProfileLevel === 1,
    );
    assert.deepStrictEqual(user.unlockedProfileLevels, {cactus1: 1});
  });

  it("종류가 있는 화분은 그 종류의 해금 레벨만 올린다", async () => {
    const userRef = await seedUser(
        {
          unlockedProfileLevel: 4,
          ownedPotTypes: ["cactus1", "xmas1"],
          unlockedProfileLevels: {xmas1: 6, cactus1: 1},
        },
        {pot1: {potType: "cactus1"}},
    );

    await levelUp(userRef, "pot1", 3);

    const user = await waitForDoc(
        userRef, (data) => data.unlockedProfileLevels.cactus1 === 3,
    );
    // 다른 종류·기본 화분 값은 그대로
    assert.deepStrictEqual(user.unlockedProfileLevels, {xmas1: 6, cactus1: 3});
    assert.strictEqual(user.unlockedProfileLevel, 4);
  });

  it("종류별 맵이 없거나 null(가입 직후)이면 그 키만 있는 맵을 만든다", async () => {
    const withoutMap = await seedUser(
        {unlockedProfileLevel: 0}, {pot1: {potType: "sunflower1"}},
    );
    const nullMap = await seedUser(
        {unlockedProfileLevel: 0, unlockedProfileLevels: null},
        {pot1: {potType: "bamboo1"}},
    );

    await levelUp(withoutMap, "pot1", 1);
    await levelUp(nullMap, "pot1", 2);

    const first = await waitForDoc(
        withoutMap, (data) => data.unlockedProfileLevels !== undefined,
    );
    assert.deepStrictEqual(first.unlockedProfileLevels, {sunflower1: 1});
    assert.strictEqual(first.unlockedProfileLevel, 0);
    const second = await waitForDoc(
        nullMap, (data) => data.unlockedProfileLevels !== null,
    );
    assert.deepStrictEqual(second.unlockedProfileLevels, {bamboo1: 2});
  });

  it("종류별 해금 레벨도 내려가지 않는다 (다른 화분이 낮은 레벨로 레벨업)", async () => {
    const userRef = await seedUser(
        {unlockedProfileLevels: {cactus1: 5}},
        {low: {potType: "cactus1", potLevel: 1}, high: {potType: "cactus1"}},
    );

    // 해금 5인 상태에서 2로 레벨업 → 그대로, 6으로 레벨업 → 6
    await levelUp(userRef, "low", 2);
    await levelUp(userRef, "high", 6);

    const user = await waitForDoc(
        userRef, (data) => data.unlockedProfileLevels.cactus1 === 6,
    );
    assert.deepStrictEqual(user.unlockedProfileLevels, {cactus1: 6});
  });

  it("potType이 종류 형식이 아니면 해금 레벨을 바꾸지 않는다", async () => {
    const userRef = await seedUser(
        {unlockedProfileLevel: 0, unlockedProfileLevels: {cactus1: 0}},
        {
          upper: {potType: "Cactus1"},
          number: {potType: 1},
          plain: {},
        },
    );

    await levelUp(userRef, "upper", 3);
    await levelUp(userRef, "number", 4);
    // 마지막에 기본 화분을 레벨업해 트리거가 이 유저 문서까지 처리됐는지 기다린다
    // (트리거 실행 순서는 보장되지 않으므로, 잘못된 값이 쓰였다면 아래 비교에서 드러나는 정도까지만 확인한다)
    await levelUp(userRef, "plain", 1);

    const user = await waitForDoc(
        userRef, (data) => data.unlockedProfileLevel === 1,
    );
    assert.deepStrictEqual(user.unlockedProfileLevels, {cactus1: 0});
    assert.deepStrictEqual(
        Object.keys(user).sort(),
        ["unlockedProfileLevel", "unlockedProfileLevels"],
    );
  });

  it("2→3 레벨업으로 올린 뒤 같은 내용으로 다시 실행하면 쓰지 않는다", async () => {
    const userRef = await seedUser(
        {unlockedProfileLevel: 2}, {pot1: {potLevel: 2}},
    );
    await levelUp(userRef, "pot1", 3);
    await waitForDoc(userRef, (data) => data.unlockedProfileLevel === 3);

    // 쓰려고 하면 실패하는 db로 다시 실행한다
    await unlockProfileLevel(
        getReadOnlyTransactionDb(), userRef.id, "pot1", 2, 3, undefined,
    );

    assert.deepStrictEqual(
        (await userRef.get()).data(), {unlockedProfileLevel: 3},
    );
  });

  it("레벨이 오르지 않은 수정은 유저 문서를 읽지도 쓰지도 않는다", async () => {
    // 이름만 변경(레벨 그대로), 레벨 내려감, 정수가 아님
    for (const [before, after] of [[2, 2], [3, 2], [2, "3"], [2, undefined]]) {
      await unlockProfileLevel(
          untouchableDb, "user", "pot1", before, after, undefined,
      );
    }
  });

  it("유저 문서가 없으면(탈퇴) 새로 만들지 않고 끝난다", async () => {
    const uid = uniqueId("user");

    await unlockProfileLevel(db, uid, "pot1", 2, 3, undefined);

    const user = await db.collection("users").doc(uid).get();
    assert.strictEqual(user.exists, false);
  });
});
