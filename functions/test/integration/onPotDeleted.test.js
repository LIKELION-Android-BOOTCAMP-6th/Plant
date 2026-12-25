// onPotDeleted 트리거(화분 삭제 후 하위 logs 정리) 통합 테스트 (#620)
// 에뮬레이터에서 실행된다: npm --prefix functions test
const {describe, it, before} = require("node:test");
const assert = require("node:assert");
const {
  clearFirestore, db, uniqueId, waitFor,
} = require("../helpers/emulator");

/**
 * 화분과 이미 보상을 받은 학습 기록 count개를 만든다.
 * @param {FirebaseFirestore.DocumentReference} userRef
 * @param {number} count
 * @return {Promise<FirebaseFirestore.DocumentReference>} 화분 문서
 */
async function seedPot(userRef, count) {
  const potRef = userRef.collection("pots").doc(uniqueId("pot"));
  await potRef.set({name: "화분", potTotalStudyingTime: 0});
  await Promise.all(Array.from({length: count}, () =>
    potRef.collection("logs").add({studyingTime: 0, rewardStatus: "granted"}),
  ));
  return potRef;
}

describe("onPotDeleted", () => {
  before(async () => {
    await clearFirestore();
  });

  it("지운 화분의 logs만 모두 지우고 유저 문서·다른 화분은 그대로 둔다", async () => {
    const userRef = db.collection("users").doc(uniqueId("user"));
    const deletedPot = await seedPot(userRef, 5);
    const otherPot = await seedPot(userRef, 2);
    await userRef.set({
      totalStudyTime: 100, lastSelectedPotId: deletedPot.id,
    });
    const userBefore = (await userRef.get()).data();

    // 화분 문서만 지운다 (Firestore는 하위 logs를 함께 지우지 않는다)
    await deletedPot.delete();

    await waitFor(
        async () => (await deletedPot.collection("logs").get()).empty,
        {message: "logs 삭제"},
    );
    assert.deepStrictEqual((await userRef.get()).data(), userBefore);
    assert.strictEqual((await otherPot.get()).exists, true);
    assert.strictEqual((await otherPot.collection("logs").get()).size, 2);
  });
});
