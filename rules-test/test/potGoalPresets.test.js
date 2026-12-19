// 화분별 자주 쓰는 목표(goalPresets) 규칙 테스트 (#895)
// 기준: 문자열 목록, 20개 이하, 각 1~100자(UTF-16 단위, 학습 목표와 같은 길이), 같은 목표 중복 없음
//       목표 목록만 바꾸는 쓰기, 완료된 화분은 바꿀 수 없음
// 새 화분은 앱 PotDto가 goalPresets: []를 함께 보내고, 배포된 앱(필드 없음)도 그대로 만들 수 있어야 한다
// 목표가 있는 화분에서 다른 쓰기(이름 변경·학습 저장·완료·되돌리기·레벨업·기록 삭제)를 해도 목표가 남아야 한다
const {describe, it, before, after, beforeEach} = require("node:test");
const assert = require("node:assert");
const {assertFails, assertSucceeds} = require("@firebase/rules-unit-testing");
const {
  Timestamp, deleteField, doc, getDoc, increment, serverTimestamp, setDoc, updateDoc, writeBatch,
} = require("firebase/firestore");
const {
  ALICE, BOB, createTestEnv, seed,
  completePotBatch, restorePotBatch, deleteStudyLogBatch, levelUpBatch,
} = require("../helpers");

const MINUTE = 60 * 1000;
const HOUR = 60 * MINUTE;

const SAVED = ["LC Part 2 30문항 풀기", "RC 단어 50개 외우기"];
const presets = (count) => Array.from({length: count}, (_, i) => `목표 ${i + 1}`);

// 앱이 보낼 수 있는 목록
const VALID_LISTS = {
  "빈 목록 (모두 지움)": [],
  "1개": ["오답 노트 정리"],
  "20개 (최대)": presets(20),
  "100자": ["가".repeat(100)],
  "이모지 50개 (UTF-16 100)": ["🌱".repeat(50)],
  "1자": ["a"],
  "가운데 줄바꿈 (학습 목표 입력칸과 같음)": ["첫 줄\n둘째 줄"],
};

// 앱을 거치지 않은 목록
const INVALID_LISTS = {
  "21개": presets(21),
  "101자": ["가".repeat(101)],
  "이모지 51개 (UTF-16 102)": ["🌱".repeat(51)],
  "빈 문자열": ["목표", ""],
  "숫자": ["목표", 3],
  "null 항목": [null],
  // 목록 안의 목록은 Firestore가 지원하지 않아 SDK가 보내기 전에 막으므로 넣지 않는다
  "map 항목": [{text: "목표"}],
  "같은 목표 중복": ["목표", "다른 목표", "목표"],
};

// 목록이 아닌 값
const NOT_LISTS = {
  "문자열": "목표",
  "숫자": 1,
  "null": null,
  "map": {0: "목표"},
};

describe("화분 자주 쓰는 목표 (#895)", () => {
  let testEnv;
  before(async () => {
    testEnv = await createTestEnv();
  });
  after(async () => {
    await testEnv.cleanup();
  });
  beforeEach(async () => {
    await testEnv.clearFirestore();
    await seed(testEnv, async (db) => {
      await setDoc(doc(db, "users", ALICE), {
        nickname: "앨리스", totalStudyTime: 11 * HOUR, completedPotsCount: 1, item: {heart: 5},
      });
      await setDoc(doc(db, "users", BOB), {nickname: "밥", totalStudyTime: 0});
      // 목표가 저장된 화분
      await setDoc(doc(db, "users", ALICE, "pots", "pot1"), {
        name: "화분", potTotalStudyingTime: 10 * HOUR, potLevel: 0, isCompleted: false, completedAt: null,
        goalPresets: SAVED,
      });
      await setDoc(doc(db, "users", ALICE, "pots", "pot1", "logs", "l1"), {uid: ALICE, studyingTime: HOUR});
      // 필드가 생기기 전에 만든 화분
      await setDoc(doc(db, "users", ALICE, "pots", "old"), {
        name: "예전 화분", potTotalStudyingTime: 0, potLevel: 0, isCompleted: false,
      });
      // 완료된 화분
      await setDoc(doc(db, "users", ALICE, "pots", "done"), {
        name: "완료 화분", potTotalStudyingTime: HOUR, potLevel: 0, isCompleted: true, completedAt: Timestamp.now(),
        goalPresets: SAVED,
      });
    });
  });

  const asAlice = () => testEnv.authenticatedContext(ALICE).firestore();
  const asBob = () => testEnv.authenticatedContext(BOB).firestore();
  const potRef = (db, potId = "pot1") => doc(db, "users", ALICE, "pots", potId);

  async function storedPresets(potId = "pot1") {
    let result;
    await testEnv.withSecurityRulesDisabled(async (context) => {
      result = (await getDoc(potRef(context.firestore(), potId))).get("goalPresets");
    });
    return result;
  }

  describe("목표 변경", () => {
    for (const [label, list] of Object.entries(VALID_LISTS)) {
      it(`허용: ${label}`, async () => {
        await assertSucceeds(updateDoc(potRef(asAlice()), {goalPresets: list}));
        assert.deepStrictEqual(await storedPresets(), list);
      });
    }
    for (const [label, list] of Object.entries(INVALID_LISTS)) {
      it(`거부: ${label}`, async () => {
        await assertFails(updateDoc(potRef(asAlice()), {goalPresets: list}));
      });
    }
    for (const [label, value] of Object.entries(NOT_LISTS)) {
      it(`거부: 목록이 아닌 값 (${label})`, async () => {
        await assertFails(updateDoc(potRef(asAlice()), {goalPresets: value}));
      });
    }

    it("거부: 필드 삭제 (앱은 빈 목록으로 비운다)", async () => {
      await assertFails(updateDoc(potRef(asAlice()), {goalPresets: deleteField()}));
    });

    it("필드가 없던 화분에도 목표를 처음 저장할 수 있다", async () => {
      await assertSucceeds(updateDoc(potRef(asAlice(), "old"), {goalPresets: ["새 목표"]}));
      assert.deepStrictEqual(await storedPresets("old"), ["새 목표"]);
    });

    it("거부: 완료된 화분", async () => {
      await assertFails(updateDoc(potRef(asAlice(), "done"), {goalPresets: ["새 목표"]}));
      await assertFails(updateDoc(potRef(asAlice(), "done"), {goalPresets: []}));
    });

    it("완료를 되돌린 화분은 다시 바꿀 수 있다 (#887)", async () => {
      await assertSucceeds(restorePotBatch(asAlice()));
      await assertSucceeds(updateDoc(potRef(asAlice(), "done"), {goalPresets: ["새 목표"]}));
    });

    it("거부: 목표와 이름을 함께 바꾸기 (앱은 따로 보낸다)", async () => {
      await assertFails(updateDoc(potRef(asAlice()), {goalPresets: ["새 목표"], name: "새 이름"}));
    });

    it("거부: 목표와 학습 시간을 함께 바꾸기", async () => {
      await assertFails(updateDoc(potRef(asAlice()), {goalPresets: ["새 목표"], potTotalStudyingTime: 20 * HOUR}));
    });

    it("거부: 다른 사용자의 화분", async () => {
      await assertFails(updateDoc(doc(asBob(), "users", ALICE, "pots", "pot1"), {goalPresets: ["새 목표"]}));
    });
  });

  describe("새 화분 생성", () => {
    // 앱 PotDto 필드 (id는 @DocumentId라 저장되지 않는다)
    const appPot = (extra = {}) => ({
      tag_id: "t1", tag_name: "어학", name: "새 화분", potTotalStudyingTime: 0, createdAt: Timestamp.now(),
      completedAt: null, isCompleted: false, lastStudiedAt: null, potLevel: 0, potType: "default",
      ...extra,
    });

    it("허용: 빈 목록을 함께 보내는 PotDto", async () => {
      await assertSucceeds(setDoc(potRef(asAlice(), "new"), appPot({goalPresets: []})));
    });

    it("허용: 필드가 없는 배포된 앱의 PotDto", async () => {
      await assertSucceeds(setDoc(potRef(asAlice(), "new"), appPot()));
    });

    it("허용: 기준에 맞는 목록", async () => {
      await assertSucceeds(setDoc(potRef(asAlice(), "new"), appPot({goalPresets: presets(20)})));
    });

    for (const [label, list] of Object.entries(INVALID_LISTS)) {
      it(`거부: ${label}`, async () => {
        await assertFails(setDoc(potRef(asAlice(), "new"), appPot({goalPresets: list})));
      });
    }
    for (const [label, value] of Object.entries(NOT_LISTS)) {
      it(`거부: 목록이 아닌 값 (${label})`, async () => {
        await assertFails(setDoc(potRef(asAlice(), "new"), appPot({goalPresets: value})));
      });
    }
  });

  // 배포된 앱은 goalPresets를 모르지만, 있는 화분을 고치는 쓰기는 모두 필드 단위 update(batch 포함)라 목표가 남는다 (화분 삭제는 문서째 지운다)
  describe("목표가 있는 화분의 다른 쓰기는 목표를 남긴다", () => {
    it("이름 변경", async () => {
      await assertSucceeds(updateDoc(potRef(asAlice()), {name: "새 이름"}));
      assert.deepStrictEqual(await storedPresets(), SAVED);
    });

    it("학습 저장 batch (#453)", async () => {
      const db = asAlice();
      const start = Date.now() - HOUR - MINUTE;
      const batch = writeBatch(db);
      batch.set(doc(potRef(db), "logs", "s1"), {
        uid: ALICE, title: "공부", contents: ["목표 1"], completedContents: [true], studyingTime: HOUR,
        createAt: Timestamp.now(), startedAt: Timestamp.fromMillis(start), rewardStatus: "pending", rewardSeen: false,
      });
      batch.update(potRef(db), {
        potTotalStudyingTime: increment(HOUR), lastStudiedAt: serverTimestamp(), lastStudySessionId: "s1",
      });
      batch.update(doc(db, "users", ALICE), {
        totalStudyTime: increment(HOUR), lastStudyEndedAt: Timestamp.fromMillis(start + HOUR),
        lastStudyPotId: "pot1", lastStudySessionId: "s1",
      });
      await assertSucceeds(batch.commit());
      assert.deepStrictEqual(await storedPresets(), SAVED);
    });

    it("레벨업 batch (#456)", async () => {
      await assertSucceeds(levelUpBatch(asAlice(), {newLevel: 1, items: {heart: 1}}));
      assert.deepStrictEqual(await storedPresets(), SAVED);
    });

    it("학습 기록 삭제 batch (#455)", async () => {
      await assertSucceeds(deleteStudyLogBatch(asAlice(), {logId: "l1", time: HOUR}));
      assert.deepStrictEqual(await storedPresets(), SAVED);
    });

    it("화분 완료 batch (#455)", async () => {
      await assertSucceeds(completePotBatch(asAlice()));
      assert.deepStrictEqual(await storedPresets(), SAVED);
    });

    it("완료 되돌리기 batch (#887)", async () => {
      await assertSucceeds(restorePotBatch(asAlice()));
      assert.deepStrictEqual(await storedPresets("done"), SAVED);
    });

    it("저장된 목록이 기준에 맞지 않아도(규칙 이전 데이터) 다른 쓰기는 막히지 않는다", async () => {
      await seed(testEnv, async (db) => {
        await updateDoc(potRef(db), {goalPresets: presets(25)});
      });
      await assertSucceeds(updateDoc(potRef(asAlice()), {name: "새 이름"}));
      await assertSucceeds(completePotBatch(asAlice()));
    });

    // 문서를 통째로 덮어쓰는 쓰기가 생겨 목표가 빠지면 규칙이 거부한다 (두 테스트는 goalPresets 유무만 다르다)
    const pot1Fields = {
      name: "화분", potTotalStudyingTime: 10 * HOUR, potLevel: 0, isCompleted: false, completedAt: null,
    };

    it("거부: 목표를 뺀 채 문서를 통째로 덮어쓰기", async () => {
      await assertFails(setDoc(potRef(asAlice()), pot1Fields));
      assert.deepStrictEqual(await storedPresets(), SAVED);
    });

    it("목표를 넣어 같은 내용으로 통째로 덮어쓰기는 바뀌는 필드가 없어 허용", async () => {
      await assertSucceeds(setDoc(potRef(asAlice()), {...pot1Fields, goalPresets: SAVED}));
    });
  });
});
