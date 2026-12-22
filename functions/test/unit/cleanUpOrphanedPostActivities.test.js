// 지워진 게시글의 activity 1회 정리 스크립트의 계획·인자 유닛 테스트 (#980)
// 에뮬레이터 없이 실행된다: npm --prefix functions run test:unit
const {describe, it} = require("node:test");
const assert = require("node:assert");
const {
  describePlan,
  parseArgs,
  planCleanup,
} = require("../../scripts/cleanUpOrphanedPostActivities");

describe("planCleanup", () => {
  it("없는 게시글을 가리키는 activity만 게시글 ID 순서로 묶는다", () => {
    const plan = planCleanup([
      {id: "a1", targetId: "p2", type: "댓글"},
      {id: "a2", targetId: "live", type: "좋아요"},
      {id: "a3", targetId: "p1", type: "좋아요"},
      {id: "a4", targetId: "p2", type: "북마크"},
    ], new Set(["live"]));
    assert.deepStrictEqual([...plan.orphans], [
      ["p1", [{id: "a3", type: "좋아요"}]],
      ["p2", [{id: "a1", type: "댓글"}, {id: "a4", type: "북마크"}]],
    ]);
    assert.deepStrictEqual(plan.noTarget, []);
  });

  it("targetId가 비어 있거나 문자열이 아니면 건드리지 않고 따로 모은다", () => {
    const plan = planCleanup([
      {id: "empty", targetId: "", type: "게시물"},
      {id: "missing", type: "게시물"},
      {id: "number", targetId: 3, type: "게시물"},
    ], new Set());
    assert.strictEqual(plan.orphans.size, 0);
    assert.deepStrictEqual(plan.noTarget, ["empty", "missing", "number"]);
  });

  it("유형이 없으면 '(유형 없음)'으로 보여 준다", () => {
    const plan = planCleanup([{id: "a", targetId: "p"}], new Set());
    assert.deepStrictEqual(plan.orphans.get("p"), [{id: "a", type: "(유형 없음)"}]);
  });
});

describe("describePlan", () => {
  it("첫 줄에 개수와 유형별 개수를 보여 준다", () => {
    const plan = planCleanup([
      {id: "a1", targetId: "p1", type: "댓글"},
      {id: "a2", targetId: "p1", type: "좋아요"},
      {id: "a3", targetId: "p2", type: "좋아요"},
      {id: "a4", targetId: "", type: "게시물"},
    ], new Set());
    assert.strictEqual(
        describePlan(plan)[0],
        "지울 activity 3개 (없는 게시글 2개) · 댓글 1, 좋아요 2 · " +
          "targetId 없음(건드리지 않음) 1개",
    );
  });
});

describe("parseArgs", () => {
  it("--project와 --dry-run을 읽는다", () => {
    assert.deepStrictEqual(
        parseArgs(["--project", "plant-dev-9df02", "--dry-run"]),
        {project: "plant-dev-9df02", dryRun: true},
    );
  });

  it("--project가 없거나 값이 없으면 실패한다", () => {
    assert.throws(() => parseArgs(["--dry-run"]), /--project는 꼭/);
    assert.throws(() => parseArgs(["--project", "--dry-run"]), /값이 없습니다/);
  });

  it("모르는 인자는 실패한다", () => {
    assert.throws(() => parseArgs(["--project", "p", "--force"]), /알 수 없는 인자/);
  });
});
