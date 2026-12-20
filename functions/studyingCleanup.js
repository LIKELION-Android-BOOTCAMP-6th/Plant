// 오래된 "공부 중" 표시(studying) 정리 (#525)
// index.js의 cleanUpStaleStudying 예약 함수가 쓴다.
// 예약 함수는 에뮬레이터에서 실행되지 않아, 기준 시각(nowMs)을 넣어
// 테스트에서 직접 부르려고 따로 뺐다 (#620)
// → Firestore 인스턴스(db)는 인자로 받는다 (initializeApp 하지 않음)
const logger = require("firebase-functions/logger");
const {isStaleStudying} = require("./calculations");

// 바꿀 때 함께 볼 값(앱 갱신 주기·앱 숨김 기준)은 index.js의 #525 주석에 있다
const STUDYING_STALE_MS = 25 * 60 * 1000;
// 조건부 삭제에서 "그 사이 다시 쓰였거나 이미 지워짐" — 실패가 아니라 건너뛸 대상
const GRPC_FAILED_PRECONDITION = 9;
const GRPC_NOT_FOUND = 5;

/**
 * updatedAt이 기준 시간보다 오래된 studying 문서를 지운다.
 * @param {FirebaseFirestore.Firestore} db
 * @param {number} nowMs 현재 시각(ms)
 * @return {Promise<{deleted: number, skipped: number}>}
 */
async function cleanUpStaleStudying(db, nowMs) {
  const cutoffMs = nowMs - STUDYING_STALE_MS;
  const snapshot = await db.collection("studying").select("updatedAt").get();
  const staleDocs = snapshot.docs.filter(
      (doc) => isStaleStudying(doc.get("updatedAt"), cutoffMs),
  );
  if (staleDocs.length === 0) return {deleted: 0, skipped: 0};

  const writer = db.bulkWriter();
  let deleted = 0;
  let skipped = 0;
  const results = Promise.allSettled(staleDocs.map((doc) =>
    writer.delete(doc.ref, {lastUpdateTime: doc.updateTime}).then(
        () => {
          deleted++;
        },
        (error) => {
          if (error.code === GRPC_FAILED_PRECONDITION ||
              error.code === GRPC_NOT_FOUND) {
            skipped++;
            return;
          }
          throw error;
        },
    ),
  ));
  await writer.close();
  const failures = (await results).filter((r) => r.status === "rejected");
  if (failures.length > 0) {
    logger.error(
        "오래된 studying 문서 일부 삭제 실패 (다음 실행에서 다시 처리)",
        failures[0].reason,
        {deleted, skipped, failed: failures.length},
    );
    throw failures[0].reason;
  }
  return {deleted, skipped};
}

module.exports = {STUDYING_STALE_MS, cleanUpStaleStudying};
