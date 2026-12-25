// grantStudyReward 트리거 통합 테스트 (#620)
// 에뮬레이터에서 실행된다: npm --prefix functions test
// "지급하지 않고 그대로 둠"은 트리거로는 끝난 때를 알 수 없다
// → 트리거가 부르는 함수(studyReward.js grantStudyReward)를 직접 불러 확인한다.
//   이때 트리거가 붙지 않는 DB를 써서 트리거와 겹치지 않게 한다
// 동시 실행은 retryPendingStudyRewards.test.js에서 확인한다
const {describe, it, before} = require("node:test");
const assert = require("node:assert");
const {grantStudyReward} = require("../../studyReward");
const {
  clearFirestore, db, getTriggerFreeDb, uniqueId, waitForDoc,
} = require("../helpers/emulator");

const HOUR_MS = 60 * 60 * 1000;

describe("grantStudyReward", () => {
  before(async () => {
    await clearFirestore();
  });

  it("pending 기록이 생기면 아이템·박스를 지급하고 granted로 바꾼다", async () => {
    const uid = uniqueId("user");
    const userRef = db.collection("users").doc(uid);
    await userRef.set({item: {heart: 2, box: 0}});
    const logRef = userRef.collection("pots").doc("pot1")
        .collection("logs").doc(uniqueId("log"));

    await logRef.set({studyingTime: HOUR_MS, rewardStatus: "pending"});

    const log = await waitForDoc(
        logRef, (data) => data && data.rewardStatus !== "pending",
    );
    assert.strictEqual(log.rewardStatus, "granted");
    assert.deepStrictEqual(log.reward, {items: ["heart"], box: 1});
    const user = (await userRef.get()).data();
    assert.deepStrictEqual(user.item, {heart: 3, box: 1});
  });

  it("재료·박스는 종류별 9,999개까지만 지급한다 (#886)", async () => {
    const uid = uniqueId("user");
    const userRef = db.collection("users").doc(uid);
    // 9시간 티어: 재료 5종 1개씩 + 박스 5개
    // fertilizer는 필드가 없는 경우, water는 이미 상한을 넘긴 경우
    await userRef.set({
      item: {heart: 9998, sun: 9999, water: 12000, nutrient: 0, box: 9997},
      gold: 100,
    });
    const logRef = userRef.collection("pots").doc("pot1")
        .collection("logs").doc(uniqueId("log"));

    await logRef.set({studyingTime: 9 * HOUR_MS, rewardStatus: "pending"});

    const log = await waitForDoc(
        logRef, (data) => data && data.rewardStatus !== "pending",
    );
    assert.strictEqual(log.rewardStatus, "granted");
    const user = (await userRef.get()).data();
    assert.deepStrictEqual(user.item, {
      heart: 9999, // 9,998 + 1
      sun: 9999, // 9,999 + 1 → 그대로
      water: 12000, // 이미 넘긴 값은 줄이지도 늘리지도 않음
      fertilizer: 1, // 필드 없음 → 0으로 보고 1
      nutrient: 1,
      box: 9999, // 9,997 + 5
    });
    assert.strictEqual(user.gold, 100);
  });

  it("1시간 미만이면 지급하지 않고 none으로 바꾼다", async () => {
    const userRef = db.collection("users").doc(uniqueId("user"));
    await userRef.set({item: {heart: 2, box: 1}});
    const logRef = userRef.collection("pots").doc("pot1")
        .collection("logs").doc(uniqueId("log"));

    await logRef.set({studyingTime: HOUR_MS - 1000, rewardStatus: "pending"});

    const log = await waitForDoc(
        logRef, (data) => data && data.rewardStatus !== "pending",
    );
    assert.strictEqual(log.rewardStatus, "none");
    assert.strictEqual(log.reward, undefined);
    assert.deepStrictEqual(
        (await userRef.get()).data(), {item: {heart: 2, box: 1}},
    );
  });

  it("트리거가 지급한 기록으로 다시 실행해도 더 지급하지 않는다", async () => {
    const uid = uniqueId("user");
    const userRef = db.collection("users").doc(uid);
    await userRef.set({item: {heart: 0, box: 0}});
    const logRef = userRef.collection("pots").doc("pot1")
        .collection("logs").doc(uniqueId("log"));
    await logRef.set({studyingTime: HOUR_MS, rewardStatus: "pending"});
    const log = await waitForDoc(
        logRef, (data) => data && data.rewardStatus !== "pending",
    );
    assert.strictEqual(log.rewardStatus, "granted");

    await grantStudyReward(db, uid, "pot1", logRef.id);

    assert.deepStrictEqual(
        (await userRef.get()).data(), {item: {heart: 1, box: 1}},
    );
    assert.deepStrictEqual((await logRef.get()).data(), log);
  });

  it("rewardStatus가 없는 기록은 지급하지 않고 그대로 둔다", async () => {
    const freeDb = getTriggerFreeDb();
    const uid = uniqueId("user");
    const userRef = freeDb.collection("users").doc(uid);
    await userRef.set({item: {heart: 0, box: 0}});
    const logRef = userRef.collection("pots").doc("pot1")
        .collection("logs").doc("log1");
    await logRef.set({studyingTime: 3 * HOUR_MS});

    await grantStudyReward(freeDb, uid, "pot1", "log1");

    assert.deepStrictEqual(
        (await userRef.get()).data(), {item: {heart: 0, box: 0}},
    );
    assert.deepStrictEqual(
        (await logRef.get()).data(), {studyingTime: 3 * HOUR_MS},
    );
  });

  it("유저 문서가 없으면(탈퇴) 새로 만들지 않고 끝난다", async () => {
    const freeDb = getTriggerFreeDb();
    const uid = uniqueId("user");
    const userRef = freeDb.collection("users").doc(uid);
    const logRef = userRef.collection("pots").doc("pot1")
        .collection("logs").doc("log1");
    await logRef.set({studyingTime: HOUR_MS, rewardStatus: "pending"});

    await grantStudyReward(freeDb, uid, "pot1", "log1");

    assert.strictEqual((await userRef.get()).exists, false);
    assert.strictEqual((await logRef.get()).get("rewardStatus"), "pending");
  });

  it("기록이 없으면(삭제) 지급하지 않고 끝난다", async () => {
    const freeDb = getTriggerFreeDb();
    const uid = uniqueId("user");
    const userRef = freeDb.collection("users").doc(uid);
    await userRef.set({item: {heart: 0, box: 0}});

    await grantStudyReward(freeDb, uid, "pot1", "log1");

    assert.deepStrictEqual(
        (await userRef.get()).data(), {item: {heart: 0, box: 0}},
    );
  });
});
