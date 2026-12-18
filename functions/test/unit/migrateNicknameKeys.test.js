// 닉네임 키 이전 스크립트의 계획·인자 유닛 테스트 (#875)
// 에뮬레이터 없이 실행된다: npm --prefix functions run test:unit
const {describe, it} = require("node:test");
const assert = require("node:assert");
const {
  nicknameKey,
  parseArgs,
  planMigration,
} = require("../../scripts/migrateNicknameKeys");

describe("nicknameKey", () => {
  // 앱 NicknameRuleTest의 duplicate key 테스트와 같은 값
  it("영문 대문자(A–Z)만 소문자로 바꾼다", () => {
    assert.strictEqual(nicknameKey("Tester001"), "tester001");
    assert.strictEqual(nicknameKey("TESTER001"), "tester001");
    assert.strictEqual(nicknameKey("Plant_01"), "plant_01");
    assert.strictEqual(nicknameKey("새싹 AB"), "새싹 ab");
  });

  it("영문 이외 글자는 그대로 둔다 (toLowerCase와 다름)", () => {
    assert.strictEqual(nicknameKey("École"), "École");
    assert.strictEqual(nicknameKey("STRAßE"), "straße");
    assert.strictEqual(nicknameKey("ΟΔΟΣ"), "ΟΔΟΣ");
    assert.strictEqual(nicknameKey("ＡB"), "Ａb");
    assert.strictEqual(nicknameKey("İSTANBUL"), "İstanbul");
  });
});

describe("planMigration", () => {
  const doc = (id, uid, createTime, nickname = id) =>
    ({id, uid, createTime, nickname});
  const write = (key, nickname, uid) => [{key, nickname, uid}];

  it("이미 키 ID인 문서만 있으면 바꿀 것이 없다", () => {
    const plan = planMigration([doc("밥", "b", 1), doc("tester001", "a", 2)]);
    assert.deepStrictEqual(plan, {writes: [], deletes: [], overlaps: []});
  });

  it("대문자가 든 ID는 키 문서를 쓰고 예전 문서를 지운다 (표기는 nickname 필드에 유지)", () => {
    const plan = planMigration([doc("Tester001", "a", 1)]);
    assert.deepStrictEqual(
        plan.writes, write("tester001", "Tester001", "a"));
    assert.deepStrictEqual(plan.deletes, ["Tester001"]);
    assert.deepStrictEqual(plan.overlaps, []);
  });

  it("겹친 키: 먼저 만든 대문자 문서가 키를 가지고, 나중 소문자 문서는 덮어쓴다", () => {
    const plan = planMigration(
        [doc("tester001", "b", 2), doc("Tester001", "a", 1)]);
    assert.deepStrictEqual(
        plan.writes, write("tester001", "Tester001", "a"));
    assert.deepStrictEqual(plan.deletes, ["Tester001"]);
    assert.strictEqual(plan.overlaps.length, 1);
    assert.strictEqual(plan.overlaps[0].winner.uid, "a");
    assert.deepStrictEqual(plan.overlaps[0].others.map((d) => d.uid), ["b"]);
  });

  it("겹친 키: 먼저 만든 소문자 문서가 키를 가지면 쓰지 않고 대문자 문서만 지운다", () => {
    const plan = planMigration(
        [doc("tester001", "a", 1), doc("TESTER001", "b", 2)]);
    assert.deepStrictEqual(plan.writes, []);
    assert.deepStrictEqual(plan.deletes, ["TESTER001"]);
    assert.strictEqual(plan.overlaps.length, 1);
  });

  it("같은 사람의 문서만 겹치면(대소문자만 바꾼 흔적) 겹침으로 보고하지 않는다", () => {
    const plan = planMigration([doc("Alice", "a", 1), doc("ALICE", "a", 2)]);
    assert.deepStrictEqual(plan.writes, write("alice", "Alice", "a"));
    assert.deepStrictEqual(plan.deletes.sort(), ["ALICE", "Alice"]);
    assert.deepStrictEqual(plan.overlaps, []);
  });

  it("생성 시각이 같으면 ID 순서로 정한다", () => {
    const plan = planMigration(
        [doc("Tester001", "b", 1), doc("TESTER001", "a", 1)]);
    assert.strictEqual(plan.writes[0].uid, "a"); // "TESTER001" < "Tester001"
  });
});

describe("parseArgs", () => {
  it("프로젝트와 --dry-run을 읽는다", () => {
    assert.deepStrictEqual(
        parseArgs(["--project", " p "]), {project: "p", dryRun: false});
    assert.deepStrictEqual(
        parseArgs(["--dry-run", "--project", "p"]),
        {project: "p", dryRun: true});
  });

  it("프로젝트가 없거나 모르는 인자면 예외", () => {
    assert.throws(() => parseArgs([]));
    assert.throws(() => parseArgs(["--project"]));
    assert.throws(() => parseArgs(["--project", "p", "--force"]));
  });
});
