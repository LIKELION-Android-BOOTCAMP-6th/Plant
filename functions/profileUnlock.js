// 프로필 이미지 해금 레벨 갱신 (#598, #889)
// index.js의 unlockProfileLevelOnPotLevelUp 트리거가 쓴다.
// 같은 이벤트로 두 번 실행되는 상황과 "유저 문서를 읽지 않고 끝남"을
// 테스트에서 직접 확인하려고 따로 뺐다 (#620)
// → Firestore 인스턴스(db)는 인자로 받는다 (initializeApp 하지 않음)
const logger = require("firebase-functions/logger");
const {computeUnlockedProfileLevel} = require("./calculations");
// 화분 종류 표·판별 (#889)
const {profileUnlockTarget} = require("./potTypes");

/**
 * 레벨업한 화분의 새 레벨로 유저의 해금 레벨(기본 화분이면 unlockedProfileLevel,
 * 종류가 있으면 unlockedProfileLevels[종류 id])을 올린다. 여러 번 실행해도 결과가 같다.
 * @param {FirebaseFirestore.Firestore} db
 * @param {string} uid
 * @param {string} potId
 * @param {*} beforeLevel 수정 전 potLevel
 * @param {*} afterLevel 수정 후 potLevel
 * @param {*} potType 수정 후 potType (없으면 기본 화분, #889)
 * @return {Promise<void>}
 */
async function unlockProfileLevel(
    db, uid, potId, beforeLevel, afterLevel, potType,
) {
  // potLevel이 바뀌지 않은 수정 (학습 시간 저장, 이름 변경, 완료 등)
  if (beforeLevel === afterLevel) return;
  if (!Number.isInteger(afterLevel)) {
    logger.warn("potLevel이 정수가 아니어서 해금 레벨 갱신을 건너뜀",
        {uid, potId, afterLevel});
    return;
  }
  const previous = Number.isInteger(beforeLevel) ? beforeLevel : 0;
  // 레벨이 내려간 수정은 해금 대상이 아니다
  if (afterLevel <= previous) return;
  const target = profileUnlockTarget(potType);
  if (target === null) {
    logger.warn("potType이 종류 형식이 아니어서 해금 레벨 갱신을 건너뜀",
        {uid, potId, potType});
    return;
  }

  const userRef = db.collection("users").doc(uid);
  await db.runTransaction(async (transaction) => {
    const userSnapshot = await transaction.get(userRef);
    if (!userSnapshot.exists) {
      logger.info("유저 문서가 없어 해금 레벨 갱신을 건너뜀", {uid, potId});
      return;
    }
    if (target.kind === "default") {
      const next = computeUnlockedProfileLevel(
          userSnapshot.get("unlockedProfileLevel"), afterLevel,
      );
      // 값이 그대로면 쓰지 않는다
      if (next === null) return;
      transaction.update(userRef, {unlockedProfileLevel: next});
      return;
    }
    const levels = userSnapshot.get("unlockedProfileLevels");
    const isMap = levels !== null && typeof levels === "object" &&
      !Array.isArray(levels);
    const next = computeUnlockedProfileLevel(
        isMap ? levels[target.id] : undefined, afterLevel,
    );
    if (next === null) return;
    // 종류 id는 [a-z]+[0-9]+라 필드 경로에 그대로 넣어도 된다.
    // 맵이 아니면(가입 시 null 등) 그 아래 필드를 쓸 수 없으므로 맵째로 쓴다
    transaction.update(userRef, isMap ?
      {[`unlockedProfileLevels.${target.id}`]: next} :
      {unlockedProfileLevels: {[target.id]: next}},
    );
  });
}

module.exports = {unlockProfileLevel};
