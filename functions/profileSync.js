// 프로필(닉네임·이미지) 변경을 기존 글·댓글·공부 중 표시에 반영 (#670)
// index.js의 syncProfileOnUserUpdate 트리거가 쓰고,
// 테스트가 에뮬레이터 Firestore에 직접 불러 다른 쓰기와 겹치는 상황을 확인한다
// → Firestore 인스턴스(db)는 인자로 받는다 (initializeApp 하지 않음)
const logger = require("firebase-functions/logger");

// users·posts.author·comments.user·studying에서 이름이 같은 필드
const PROFILE_FIELDS = ["nickname", "profileImg"];

// 다른 쓰기와 겹치면 다시 조회해 쓴다. 이 횟수를 넘으면 오류로 끝내 트리거 재시도에 맡긴다
const MAX_PASSES = 5;

// 조건부 쓰기에서 "그 사이 문서가 바뀌었거나 지워짐"
const GRPC_FAILED_PRECONDITION = 9;
const GRPC_NOT_FOUND = 5;

/**
 * users 문서 수정이 프로필(닉네임·이미지)을 바꿨는지 본다.
 * @param {Object} before 수정 전 데이터
 * @param {Object} after 수정 후 데이터
 * @return {boolean}
 */
function isProfileChanged(before, after) {
  return PROFILE_FIELDS.some((field) => before[field] !== after[field]);
}

/**
 * 저장된 프로필 사본에서 지금 프로필과 다른 필드만 골라 update 값으로 만든다.
 * 프로필 값이 문자열이 아니면(비정상 데이터) 그 필드는 뺀다.
 * @param {Object} profile users 문서 데이터
 * @param {Object} copy 글·댓글·공부 중 표시에 저장된 프로필 사본
 * @param {string} prefix 사본이 든 필드 경로 ("author." 등, 최상위면 "")
 * @return {Object<string, string>} 바꿀 것이 없으면 빈 객체
 */
function buildProfileUpdates(profile, copy, prefix) {
  const updates = {};
  for (const field of PROFILE_FIELDS) {
    const value = profile[field];
    if (typeof value === "string" && copy[field] !== value) {
      updates[`${prefix}${field}`] = value;
    }
  }
  return updates;
}

/**
 * 내 글·댓글·공부 중 표시 중 프로필 사본이 지금 프로필과 다른 문서를 찾는다.
 * 탈퇴로 익명화된 댓글은 user.uid가 ""라 조회되지 않는다.
 * @param {FirebaseFirestore.Firestore} db
 * @param {string} uid
 * @param {Object} profile users 문서 데이터
 * @return {Promise<Object[]>} {doc: 조회한 문서, updates: 바꿀 값} 목록
 */
async function findOutdatedDocs(db, uid, profile) {
  // 본문·학습 기록은 쓰지 않으므로 프로필 사본만 받는다
  const [posts, comments, studying] = await Promise.all([
    db.collection("posts").where("author.id", "==", uid)
        .select("author").get(),
    db.collectionGroup("comments").where("user.uid", "==", uid)
        .select("user").get(),
    db.collection("studying").doc(uid).get(),
  ]);
  const targets = [
    ...posts.docs.map((doc) => ({
      doc, updates: buildProfileUpdates(profile, doc.get("author"), "author."),
    })),
    ...comments.docs.map((doc) => ({
      doc, updates: buildProfileUpdates(profile, doc.get("user"), "user."),
    })),
  ];
  // 공부 중이 아니면 문서가 없다 → 새로 만들지 않는다
  if (studying.exists) {
    targets.push({
      doc: studying, updates: buildProfileUpdates(profile, studying.data(), ""),
    });
  }
  return targets.filter(({updates}) => Object.keys(updates).length > 0);
}

/**
 * 찾은 문서들을 수정한다. 조회한 뒤 바뀌거나 지워진 문서에는 쓰지 않는다.
 * @param {FirebaseFirestore.Firestore} db
 * @param {Object[]} targets findOutdatedDocs가 돌려준 목록
 * @return {Promise<{updated: number, skipped: number}>}
 */
async function updateOutdatedDocs(db, targets) {
  const writer = db.bulkWriter();
  let updated = 0;
  let skipped = 0;
  const results = Promise.allSettled(targets.map(({doc, updates}) =>
    writer.update(doc.ref, updates, {lastUpdateTime: doc.updateTime}).then(
        () => {
          updated++;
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
  const failure = (await results).find((r) => r.status === "rejected");
  if (failure) throw failure.reason;
  return {updated, skipped};
}

/**
 * 내 글·댓글·공부 중 표시의 닉네임·이미지를 지금 users 문서 값으로 맞춘다.
 * 여러 번 실행해도 결과가 같다.
 * @param {FirebaseFirestore.Firestore} db
 * @param {string} uid
 * @return {Promise<{updated: number}>} 수정한 횟수 (다시 조회해 또 고친 문서는 중복해서 센다)
 */
async function syncProfile(db, uid) {
  const userRef = db.collection("users").doc(uid);
  let updated = 0;
  let user = await userRef.get();

  for (let pass = 0; pass < MAX_PASSES; pass++) {
    if (!user.exists) {
      logger.info("유저 문서가 없어 프로필 반영을 건너뜀", {uid});
      return {updated};
    }
    const profile = user.data();
    const targets = await findOutdatedDocs(db, uid, profile);
    if (targets.length === 0) return {updated};

    const result = await updateOutdatedDocs(db, targets);
    updated += result.updated;

    // 쓰는 동안 프로필이 또 바뀌었으면 방금 쓴 값이 옛 값일 수 있다 → 새 값으로 다시 맞춘다
    user = await userRef.get();
    const changedAgain = user.exists && isProfileChanged(profile, user.data());
    if (result.skipped === 0 && !changedAgain) return {updated};
  }
  throw new Error(`프로필 반영이 다른 쓰기와 ${MAX_PASSES}번 겹쳐 끝내지 못함`);
}

module.exports = {
  MAX_PASSES,
  buildProfileUpdates,
  findOutdatedDocs,
  isProfileChanged,
  syncProfile,
  updateOutdatedDocs,
};
