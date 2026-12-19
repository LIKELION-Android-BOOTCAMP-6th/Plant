// 닉네임 키 이전 스크립트(scripts/migrateNicknameKeys.js) 통합 테스트 (#875)
// 에뮬레이터에서 실행된다: npm --prefix functions test
// 스크립트의 migrateNicknameKeys를 에뮬레이터 Firestore로 직접 부른다 (명령줄 입력 대신 confirm 함수)
const {describe, it, beforeEach} = require("node:test");
const assert = require("node:assert");
const {clearFirestore, db} = require("../helpers/emulator");
const {migrateNicknameKeys} = require("../../scripts/migrateNicknameKeys");

const PROJECT = "demo-plant";
const nicknames = db.collection("nicknames");
const users = db.collection("users");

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
    await users.doc("a").set({nickname: "Tester001"});
    await users.doc("b").set({nickname: "tester001"});
    await users.doc("c").set({nickname: "Bob"});
    await users.doc("d").set({nickname: "밥"});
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

  it("확인을 기다리는 동안 닉네임을 바꾸거나 탈퇴하면 그 문서를 되살리지 않는다", async () => {
    const result = await run({confirm: async () => {
      // a: "Tester001" → "새이름" (b가 tester001을 계속 쓴다)
      await nicknames.doc("Tester001").delete();
      await nicknames.doc("새이름").set({nickname: "새이름", uid: "a"});
      await users.doc("a").update({nickname: "새이름"});
      // c: 탈퇴
      await nicknames.doc("Bob").delete();
      await users.doc("c").delete();
      return PROJECT;
    }});
    assert.strictEqual(result.status, "migrated");
    assert.deepStrictEqual(await allNicknames(), {
      "tester001": {nickname: "tester001", uid: "b"},
      "새이름": {nickname: "새이름", uid: "a"},
      "밥": {nickname: "밥", uid: "d"},
    });
  });

  it("확인을 기다리는 동안 새로 등록된 키 문서도 읽어 겹침으로 보고한다", async () => {
    const result = await run({confirm: async () => {
      await nicknames.doc("bob").set({nickname: "bob", uid: "e"});
      await users.doc("e").set({nickname: "bob"});
      return PROJECT;
    }});
    assert.deepStrictEqual(
        (await allNicknames())["bob"], {nickname: "Bob", uid: "c"});
    const overlap = result.plan.overlaps.find((o) => o.key === "bob");
    assert.deepStrictEqual(overlap.others.map((d) => d.uid), ["e"]);
  });

  it("이전 뒤 예전 앱으로 닉네임을 바꿔 남은 키 문서를 다시 실행해 지운다", async () => {
    await run({confirm: async () => PROJECT});
    // 예전 앱은 nicknames/Bob(이미 없음)을 지우려 해 bob이 남는다
    await nicknames.doc("새이름").set({nickname: "새이름", uid: "c"});
    await users.doc("c").update({nickname: "새이름"});

    const result = await run({confirm: async () => PROJECT});
    assert.deepStrictEqual(result.plan.deletes, ["bob"]);
    assert.strictEqual((await nicknames.doc("bob").get()).exists, false);
    assert.strictEqual((await nicknames.doc("새이름").get()).exists, true);
  });
});
