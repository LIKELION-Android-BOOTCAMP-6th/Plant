// 지워진 게시글의 activity 1회 정리 스크립트 통합 테스트 (#980)
// (scripts/cleanUpOrphanedPostActivities.js)
// 에뮬레이터에서 실행된다: npm --prefix functions test
// 스크립트의 cleanUpOrphanedPostActivities를 에뮬레이터 Firestore로 직접 부른다
// (명령줄 입력 대신 confirm 함수)
// 트리거가 붙지 않는 DB를 쓴다: 테스트 사이 초기화로 게시글이 지워질 때
// onPostDeleted가 다음 테스트의 activity를 지우지 않게 하고, 트리거 배포 전에 남은 상태를 만든다
const {describe, it, beforeEach} = require("node:test");
const assert = require("node:assert");
const {
  TRIGGER_FREE_DATABASE_ID, clearFirestore, getTriggerFreeDb,
} = require("../helpers/emulator");
const {
  cleanUpOrphanedPostActivities,
} = require("../../scripts/cleanUpOrphanedPostActivities");

const PROJECT = "demo-plant";
const db = getTriggerFreeDb();
const activities = db.collection("activities");

/**
 * 스크립트를 부른다. 출력은 버린다.
 * @param {Object} options
 * @return {Promise<Object>}
 */
function run(options) {
  return cleanUpOrphanedPostActivities({
    db, project: PROJECT, print: () => {}, ...options,
  });
}

/**
 * 남은 activity ID를 정렬해 돌려준다.
 * @return {Promise<string[]>}
 */
async function activityIds() {
  return (await activities.get()).docs.map((doc) => doc.id).sort();
}

describe("cleanUpOrphanedPostActivities", () => {
  beforeEach(async () => {
    await clearFirestore(TRIGGER_FREE_DATABASE_ID);
    await db.collection("posts").doc("live").set({title: "있는 글"});
    const seed = (id, uid, type, targetId) =>
      activities.doc(id).set({uid, type, targetId});
    await seed("live-post", "a", "게시물", "live");
    await seed("live-like", "b", "좋아요", "live");
    await seed("gone-comment", "b", "댓글", "gone");
    await seed("gone-like", "c", "좋아요", "gone");
    await seed("gone2-bookmark", "a", "북마크", "gone2");
    await seed("no-target", "a", "게시물", "");
  });

  it("dry-run은 아무것도 지우지 않는다", async () => {
    const before = await activityIds();
    const result = await run({dryRun: true, confirm: async () => {
      throw new Error("confirm이 호출되면 안 됨");
    }});
    assert.strictEqual(result.status, "dry-run");
    assert.deepStrictEqual([...result.plan.orphans.keys()], ["gone", "gone2"]);
    assert.deepStrictEqual(await activityIds(), before);
  });

  it("프로젝트 ID가 다르면 취소하고 아무것도 지우지 않는다", async () => {
    const before = await activityIds();
    const result = await run({confirm: async () => "plant-82b09"});
    assert.strictEqual(result.status, "cancelled");
    assert.deepStrictEqual(await activityIds(), before);
  });

  it("없는 게시글을 가리키는 activity만 지우고, 있는 글·targetId 없는 것은 남긴다", async () => {
    const result = await run({confirm: async () => PROJECT});
    assert.strictEqual(result.status, "cleaned");
    assert.strictEqual(result.deleted, 3);
    assert.deepStrictEqual(
        await activityIds(), ["live-like", "live-post", "no-target"]);
  });

  it("확인을 기다리는 사이 게시글이 생기면 그 글의 activity는 지우지 않는다", async () => {
    const result = await run({confirm: async () => {
      await db.collection("posts").doc("gone2").set({title: "다시 생긴 글"});
      return PROJECT;
    }});
    assert.strictEqual(result.deleted, 2);
    assert.deepStrictEqual(
        await activityIds(),
        ["gone2-bookmark", "live-like", "live-post", "no-target"]);
  });

  it("다시 실행하면 지울 것이 없다", async () => {
    await run({confirm: async () => PROJECT});
    const result = await run({confirm: async () => {
      throw new Error("confirm이 호출되면 안 됨");
    }});
    assert.strictEqual(result.status, "nothing");
  });
});
