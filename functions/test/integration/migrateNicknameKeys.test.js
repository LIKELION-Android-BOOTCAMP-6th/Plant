// 닉네임 키 이전 스크립트(scripts/migrateNicknameKeys.js) 통합 테스트 (#875)
// 에뮬레이터에서 실행된다: npm --prefix functions test
// 스크립트의 migrateNicknameKeys를 에뮬레이터 Firestore로 직접 부른다 (명령줄 입력 대신 confirm 함수)
const {describe, it, beforeEach} = require("node:test");
const assert = require("node:assert");
const {clearFirestore, db} = require("../helpers/emulator");
const {migrateNicknameKeys} = require("../../scripts/migrateNicknameKeys");

const PROJECT = "demo-plant";
const nicknames = db.collection("nicknames");

/**
 * 스크립트를 부른다. 출력은 버린다.
 * @param {Object} options
 * @return {Promise<Object>}
 */
function run(options) {
  return migrateNicknameKeys({
    db, project: PROJECT, print: () => {}, ...options,
  });
}

/**
 * nicknames 문서 전체를 {ID: 데이터}로 돌려준다.
 * @return {Promise<Object>}
 */
async function allNicknames() {
  const snapshot = await nicknames.get();
  return Object.fromEntries(snapshot.docs.map((doc) => [doc.id, doc.data()]));
}

describe("migrateNicknameKeys", () => {
  beforeEach(async () => {
    await clearFirestore();
    // 생성 시각 순서를 정하려고 하나씩 기다려 만든다
    await nicknames.doc("Tester001").set({nickname: "Tester001", uid: "a"});
    await nicknames.doc("tester001").set({nickname: "tester001", uid: "b"});
    await nicknames.doc("Bob").set({nickname: "Bob", uid: "c"});
    await nicknames.doc("밥").set({nickname: "밥", uid: "d"});
  });

  it("dry-run은 아무것도 쓰지 않는다", async () => {
    const before = await allNicknames();
    const result = await run({dryRun: true, confirm: async () => {
      throw new Error("confirm이 호출되면 안 됨");
    }});
    assert.strictEqual(result.status, "dry-run");
    assert.deepStrictEqual(await allNicknames(), before);
  });

  it("프로젝트 ID가 다르면 취소하고 아무것도 쓰지 않는다", async () => {
    const before = await allNicknames();
    const result = await run({confirm: async () => "plant-82b09"});
    assert.strictEqual(result.status, "cancelled");
    assert.deepStrictEqual(await allNicknames(), before);
  });

  it("키 문서로 바꾸고, 겹친 키는 먼저 만든 문서가 가진다. 다시 실행하면 바꿀 것이 없다", async () => {
    const result = await run({confirm: async () => PROJECT});
    assert.strictEqual(result.status, "migrated");
    assert.deepStrictEqual(await allNicknames(), {
      "tester001": {nickname: "Tester001", uid: "a"},
      "bob": {nickname: "Bob", uid: "c"},
      "밥": {nickname: "밥", uid: "d"},
    });
    assert.deepStrictEqual(
        result.plan.overlaps.map((o) => o.key), ["tester001"]);

    const again = await run({confirm: async () => {
      throw new Error("confirm이 호출되면 안 됨");
    }});
    assert.strictEqual(again.status, "nothing");
  });
});
