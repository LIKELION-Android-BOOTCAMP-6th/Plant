// 화분 종류(potType) 규칙 테스트 (#889, docs/POT_TYPES.md)
// - 새 화분: 기본 종류(없음·"default")는 누구나, 그 외에는 산 종류(users.ownedPotTypes)만 만들 수 있다
// - 화분 필드는 앱 PotDto가 보내는 9개와 potType만 받는다 (배포된 1.0.2 이하 앱도 같은 9개)
// - 만든 뒤에는 종류를 바꿀 수 없다 (수정 경로마다 바꿀 수 있는 필드가 정해져 있음)
// - ownedPotTypes·unlockedProfileLevels는 서버만 쓴다
const {describe, it, before, after, beforeEach} = require("node:test");
const assert = require("node:assert");
const {assertFails, assertSucceeds} = require("@firebase/rules-unit-testing");
const {arrayUnion, deleteField, doc, getDoc, serverTimestamp, setDoc, updateDoc} = require("firebase/firestore");
const {ALICE, createTestEnv, seed, levelUpBatch} = require("../helpers");

const HOUR = 60 * 60 * 1000;

/**
 * 앱 화분 생성(PotRemoteDataSourceImpl.addPot)이 보내는 문서
 * PotDto를 Firestore가 직렬화한 값 (id는 @DocumentId라 쓰지 않음, createdAt은 @ServerTimestamp)
 * potType이 없으면 배포된 앱(1.0.2 이하)과 같은 쓰기다
 */
function appNewPot(overrides = {}) {
  return {
    tag_id: "tag1",
    tag_name: "국어",
    name: "새 화분",
    potTotalStudyingTime: 0,
    createdAt: serverTimestamp(),
    completedAt: null,
    isCompleted: false,
    lastStudiedAt: null,
    potLevel: 0,
    ...overrides,
  };
}

describe("화분 종류 (#889)", () => {
  let testEnv;
  before(async () => {
    testEnv = await createTestEnv();
  });
  after(async () => {
    await testEnv.cleanup();
  });

  async function seedAlice(fields = {}) {
    await seed(testEnv, async (db) => {
      await setDoc(doc(db, "users", ALICE), {
        nickname: "앨리스", isFirstLogin: false, item: {heart: 5}, ...fields,
      });
      // 레벨업 조건(lv1: 학습 시간)을 채운 화분
      await setDoc(doc(db, "users", ALICE, "pots", "pot1"), {
        name: "선인장 화분", potTotalStudyingTime: 10 * HOUR, potLevel: 0, isCompleted: false, potType: "cactus1",
      });
    });
  }

  beforeEach(async () => {
    await testEnv.clearFirestore();
    await seedAlice({ownedPotTypes: ["cactus1"]});
  });

  const asAlice = () => testEnv.authenticatedContext(ALICE).firestore();
  const newPotRef = (id = "new") => doc(asAlice(), "users", ALICE, "pots", id);

  async function readPot(id) {
    let data;
    await testEnv.withSecurityRulesDisabled(async (context) => {
      data = (await getDoc(doc(context.firestore(), "users", ALICE, "pots", id))).data();
    });
    return data;
  }

  describe("새 화분", () => {
    it("배포된 앱과 같은 쓰기(potType 없음)는 기본 종류로 만들 수 있다", async () => {
      await assertSucceeds(setDoc(newPotRef(), appNewPot()));
      assert.strictEqual((await readPot("new")).potType, undefined);
    });

    it("기본 종류 \"default\"·null은 산 종류가 없어도 만들 수 있다", async () => {
      await seedAlice({});
      await assertSucceeds(setDoc(newPotRef("a"), appNewPot({potType: "default"})));
      await assertSucceeds(setDoc(newPotRef("b"), appNewPot({potType: null})));
    });

    it("산 종류로 만들 수 있다", async () => {
      await assertSucceeds(setDoc(newPotRef(), appNewPot({potType: "cactus1"})));
      assert.strictEqual((await readPot("new")).potType, "cactus1");
    });

    it("사지 않은 종류로는 만들 수 없다", async () => {
      await assertFails(setDoc(newPotRef(), appNewPot({potType: "xmas1"})));
      await assertFails(setDoc(newPotRef(), appNewPot({potType: "cactus2"})));
    });

    it("산 종류 목록이 없거나 null이거나 목록이 아니면 기본 종류만 만들 수 있다", async () => {
      const cases = [undefined, null, "cactus1", {cactus1: true}];
      for (const [i, owned] of cases.entries()) {
        await seedAlice(owned === undefined ? {} : {ownedPotTypes: owned});
        await assertFails(setDoc(newPotRef(), appNewPot({potType: "cactus1"})));
        // 이미 있는 문서에 setDoc하면 생성이 아니라 수정이므로 매번 새 ID를 쓴다
        await assertSucceeds(setDoc(newPotRef(`ok${i}`), appNewPot({potType: "default"})));
      }
    });

    it("id 형식이 아니면 목록에 있어도 만들 수 없다", async () => {
      const invalid = ["Cactus1", "cactus", "1", "cactus_1", "cactus1 ", "a".repeat(16) + "1", ""];
      await seedAlice({ownedPotTypes: invalid});
      for (const potType of invalid) {
        await assertFails(setDoc(newPotRef(), appNewPot({potType})));
      }
      await assertFails(setDoc(newPotRef(), appNewPot({potType: 1})));
      await assertFails(setDoc(newPotRef(), appNewPot({potType: ["cactus1"]})));
    });

    it("16자 id까지 받는다", async () => {
      const longest = "a".repeat(15) + "1";
      await seedAlice({ownedPotTypes: [longest]});
      await assertSucceeds(setDoc(newPotRef(), appNewPot({potType: longest})));
    });

    it("PotDto에 없는 필드는 넣을 수 없다", async () => {
      await assertFails(setDoc(newPotRef(), appNewPot({imageUrl: ""})));
      await assertFails(setDoc(newPotRef(), appNewPot({id: "new"})));
      await assertFails(setDoc(newPotRef(), appNewPot({lastStudySessionId: "s1"})));
      await assertFails(setDoc(newPotRef(), appNewPot({lastDeletedLogId: "l1"})));
    });
  });

  describe("만든 뒤 종류 변경", () => {
    it("종류만 바꿀 수 없다", async () => {
      await seedAlice({ownedPotTypes: ["cactus1", "xmas1"]});
      await assertFails(updateDoc(doc(asAlice(), "users", ALICE, "pots", "pot1"), {potType: "xmas1"}));
      await assertFails(updateDoc(doc(asAlice(), "users", ALICE, "pots", "pot1"), {potType: "default"}));
    });

    it("종류를 지우거나 종류 없이 문서를 덮어쓸 수 없다", async () => {
      const potRef = doc(asAlice(), "users", ALICE, "pots", "pot1");
      await assertFails(updateDoc(potRef, {potType: deleteField()}));
      // 이미 있는 문서에 setDoc하면 수정이다. 다른 값은 그대로 두고 potType만 빠진 문서로 덮어쓴다
      await assertFails(setDoc(potRef, {
        name: "선인장 화분", potTotalStudyingTime: 10 * HOUR, potLevel: 0, isCompleted: false,
      }));
      assert.strictEqual((await readPot("pot1")).potType, "cactus1");
    });

    it("이름 변경·레벨업에 끼워 바꿀 수 없다", async () => {
      await seedAlice({ownedPotTypes: ["cactus1", "xmas1"]});
      await assertFails(updateDoc(doc(asAlice(), "users", ALICE, "pots", "pot1"), {name: "새 이름", potType: "xmas1"}));
      await assertFails(levelUpBatch(asAlice(), {newLevel: 1, items: {heart: 1}, pot: {potType: "xmas1"}}));
    });

    it("종류가 있는 화분도 이름 변경·레벨업은 된다", async () => {
      await assertSucceeds(updateDoc(doc(asAlice(), "users", ALICE, "pots", "pot1"), {name: "새 이름"}));
      await assertSucceeds(levelUpBatch(asAlice(), {newLevel: 1, items: {heart: 1}}));
      assert.strictEqual((await readPot("pot1")).potType, "cactus1");
    });
  });

  describe("서버만 쓰는 필드", () => {
    it("앱은 산 종류·종류별 해금 레벨을 쓸 수 없다", async () => {
      const aliceRef = doc(asAlice(), "users", ALICE);
      await assertFails(updateDoc(aliceRef, {ownedPotTypes: arrayUnion("xmas1")}));
      await assertFails(updateDoc(aliceRef, {ownedPotTypes: ["cactus1", "xmas1"]}));
      await assertFails(updateDoc(aliceRef, {"unlockedProfileLevels.cactus1": 6}));
      await assertFails(updateDoc(aliceRef, {unlockedProfileLevels: {cactus1: 6}}));
      // 프로필 필드와 함께 보내도 거부
      await assertFails(updateDoc(aliceRef, {nickname: "앨리스", ownedPotTypes: ["xmas1"]}));
    });
  });
});
