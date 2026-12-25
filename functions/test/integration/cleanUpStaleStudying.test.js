// cleanUpStaleStudying(오래된 "공부 중" 표시 정리) 통합 테스트 (#620)
// 에뮬레이터에서 실행된다: npm --prefix functions test
// 예약 함수는 에뮬레이터에서 정해진 시각에 실행되지 않으므로 studyingCleanup.js의 함수를 직접 부른다
// 컬렉션 전체를 훑어 지운 개수를 세는 함수라, 다른 테스트의 문서가 섞이지 않게
// 별도 DB(getTriggerFreeDb)를 테스트마다 비우고 쓴다
const {describe, it, beforeEach} = require("node:test");
const assert = require("node:assert");
const {Timestamp} = require("firebase-admin/firestore");
const {
  STUDYING_STALE_MS, cleanUpStaleStudying,
} = require("../../studyingCleanup");
const {
  TRIGGER_FREE_DATABASE_ID, clearFirestore, getTriggerFreeDb,
} = require("../helpers/emulator");

const freeDb = getTriggerFreeDb();
const studying = freeDb.collection("studying");
const NOW_MS = Date.parse("2026-11-18T00:00:00.000Z");

/**
 * NOW_MS보다 ageMs 전에 갱신된 시각.
 * @param {number} ageMs
 * @return {Timestamp}
 */
const updatedBefore = (ageMs) => Timestamp.fromMillis(NOW_MS - ageMs);

/**
 * 남아 있는 studying 문서 ID.
 * @return {Promise<string[]>}
 */
async function remainingIds() {
  return (await studying.get()).docs.map((doc) => doc.id).sort();
}

/**
 * 정리 함수가 문서를 조회한 직후(지우기 전)에 afterRead를 실행하는 db를 만든다.
 * @param {function(): Promise<void>} afterRead
 * @return {Object} cleanUpStaleStudying이 쓰는 부분만 있는 db
 */
function dbWithChangeAfterRead(afterRead) {
  return {
    collection: (name) => ({
      select: (...fields) => ({
        get: async () => {
          const snapshot =
              await freeDb.collection(name).select(...fields).get();
          await afterRead();
          return snapshot;
        },
      }),
    }),
    bulkWriter: () => freeDb.bulkWriter(),
  };
}

describe("cleanUpStaleStudying", () => {
  beforeEach(async () => {
    await clearFirestore(TRIGGER_FREE_DATABASE_ID);
  });

  it("25분 넘은 문서와 updatedAt 없는 문서만 지우고, 다시 실행하면 0건", async () => {
    assert.strictEqual(STUDYING_STALE_MS, 25 * 60 * 1000);
    await Promise.all([
      studying.doc("stale").set(
          {nickname: "a", updatedAt: updatedBefore(STUDYING_STALE_MS + 1)},
      ),
      studying.doc("no-updated-at").set({nickname: "b"}),
      studying.doc("limit").set(
          {nickname: "c", updatedAt: updatedBefore(STUDYING_STALE_MS)},
      ),
      studying.doc("recent").set(
          {nickname: "d", updatedAt: updatedBefore(60 * 1000)},
      ),
    ]);

    const first = await cleanUpStaleStudying(freeDb, NOW_MS);
    assert.deepStrictEqual(first, {deleted: 2, skipped: 0});
    assert.deepStrictEqual(await remainingIds(), ["limit", "recent"]);

    const second = await cleanUpStaleStudying(freeDb, NOW_MS);
    assert.deepStrictEqual(second, {deleted: 0, skipped: 0});
    assert.deepStrictEqual(await remainingIds(), ["limit", "recent"]);
  });

  it("조회한 뒤 앱이 다시 쓰거나 지운 문서는 건너뛰고 나머지만 지운다", async () => {
    const staleAt = updatedBefore(STUDYING_STALE_MS + 1);
    await Promise.all(["rewritten", "removed", "stale"].map((id) =>
      studying.doc(id).set({nickname: id, updatedAt: staleAt}),
    ));

    const result = await cleanUpStaleStudying(
        dbWithChangeAfterRead(async () => {
          await studying.doc("rewritten").set(
              {nickname: "rewritten", updatedAt: updatedBefore(0)},
          );
          await studying.doc("removed").delete();
        }),
        NOW_MS,
    );

    assert.deepStrictEqual(result, {deleted: 1, skipped: 2});
    assert.deepStrictEqual(await remainingIds(), ["rewritten"]);
  });
});
