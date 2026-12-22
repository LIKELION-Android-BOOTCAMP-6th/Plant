// 신고 누적·운영진 숨김 게시글·댓글 처리 (#635)
// index.js의 신고·숨김 변경·삭제 트리거와 회원탈퇴(accountDeletion.js)가 쓴다.
// → Firestore 인스턴스(db)는 인자로 받는다 (initializeApp 하지 않음)
//
// 숨긴 글의 원래 내용은 작성자 본인만 읽을 수 있는 moderation으로 옮기고 공개 문서는 비운다.
// - 게시글: moderation/{postId}
// - 댓글: moderation/{postId}/hiddenComments/{commentId}
//   ⚠️ 하위 컬렉션 이름을 "comments"로 하면 안 된다. 보안 규칙의 컬렉션 그룹 읽기 허용
//      (match /{path=**}/comments/{commentId})에 걸려 로그인한 누구나 원래 내용을 읽을 수 있다
// 운영 방법은 docs/MODERATION.md
const logger = require("firebase-functions/logger");
const {FieldValue} = require("firebase-admin/firestore");

// 앱 Post.kt의 BLIND_REPORT_THRESHOLD와 같은 값. 바꾸면 함께 바꾼다
const HIDE_REPORT_THRESHOLD = 5;

// 운영진이 기각한 신고. 신고 수에 넣지 않는다
const REPORT_STATUS_DISMISSED = "dismissed";

// 숨긴 주체. 자동 숨김만 신고 수가 기준 밑으로 내려가면 스스로 풀린다
const HIDDEN_BY_REPORTS = "reports";
const HIDDEN_BY_OPERATOR = "operator";

// 내 활동(activities)에 복사된 제목·댓글 대신 넣는 문구
// 앱 CommunityConstants의 BLIND_TITLE_MESSAGE·BLIND_CONTENT_MESSAGE와 같은 값
const HIDDEN_TITLE = "숨김 처리된 게시글";
const HIDDEN_COMMENT = "신고가 접수되어 숨김 처리된 콘텐츠예요.";

// 옮기는 필드. studyLogs는 공유 글의 학습 기록(사용자가 쓴 제목·목표)이라 함께 옮긴다
const POST_CONTENT_FIELDS = ["title", "content", "studyLogs"];
const COMMENT_CONTENT_FIELDS = ["content"];

// Firestore가 문서 ID로 받지 않는 값. 규칙은 신고의 parentPostId 형식을 검사하지 않아,
// 이런 값이면 조회가 오류로 끝나 24시간 재시도된다 → 미리 거른다
// 받을 수 있는 ID까지 거르면 그런 ID로 만든 글은 신고가 쌓여도 숨겨지지 않는다
const INVALID_DOCUMENT_ID_PATTERN = /^$|\/|^\.\.?$|^__.*__$/s;
// 문서 ID 한도는 1500바이트지만, 그만큼 긴 값은 targetId 조회가 오류로 끝난다
// 규칙이 128자(UTF-8로 최대 384바이트)를 넘는 ID로는 글·댓글을 만들지 못하게 한다
const MAX_DOCUMENT_ID_BYTES = 1000;

/**
 * 신고 문서가 가리키는 대상을 돌려준다. 경로를 만들 수 없는 신고면 null.
 * @param {Object} report reports 문서 데이터
 * @return {{postId: string, commentId: (string|null)} | null}
 */
function parseReportTarget(report) {
  const isId = (value) =>
    typeof value === "string" && !INVALID_DOCUMENT_ID_PATTERN.test(value) &&
    Buffer.byteLength(value) <= MAX_DOCUMENT_ID_BYTES;
  if (!isId(report.targetId)) return null;
  if (report.targetType === "post") {
    return {postId: report.targetId, commentId: null};
  }
  if (report.targetType === "comment" && isId(report.parentPostId)) {
    return {postId: report.parentPostId, commentId: report.targetId};
  }
  return null;
}

/**
 * 원래 내용을 보관하는 문서.
 * @param {FirebaseFirestore.Firestore} db
 * @param {string} postId
 * @param {string | null} commentId 게시글이면 null
 * @return {FirebaseFirestore.DocumentReference}
 */
function moderationRef(db, postId, commentId) {
  const postModeration = db.collection("moderation").doc(postId);
  return commentId === null ? postModeration :
    postModeration.collection("hiddenComments").doc(commentId);
}

/**
 * 공개 문서에서 옮길 내용(original)과 비운 값(emptied)을 만든다.
 * 앱 DTO가 읽을 수 있게 문자열은 "", 배열은 []로 비운다. 값이 없는 필드는 건드리지 않는다.
 * @param {Object} data 공개 문서 데이터
 * @param {string[]} fields
 * @return {{original: Object, emptied: Object}}
 */
function splitContent(data, fields) {
  const original = {};
  const emptied = {};
  for (const field of fields) {
    const value = data[field];
    if (value === undefined || value === null) continue;
    original[field] = value;
    if (typeof value === "string") emptied[field] = "";
    else emptied[field] = Array.isArray(value) ? [] : null;
  }
  return {original, emptied};
}

/**
 * 대상의 신고 수·숨김 상태·원래 내용 보관을 지금 데이터에 맞춘다.
 * 이벤트 내용이 아니라 트랜잭션에서 읽은 상태로 판단하므로, 중복 실행·재시도·순서가 바뀐
 * 이벤트에도 결과가 같다. 이 함수가 쓴 값으로 트리거가 다시 실행돼도 더 바꿀 것이 없다.
 *
 * | 보관 문서 | isHidden | 신고 수 | 처리 |
 * |---|---|---|---|
 * | 없음 | true | - | 운영진이 숨김 → 내용 이동 |
 * | 없음 | false | 5 이상 | 신고 누적 → isHidden = true, 내용 이동 |
 * | 있음 | false | - | 운영진이 숨김 해제 → 내용 복원, 남은 신고 기각 |
 * | 있음(자동 숨김) | true | 5 미만 | 신고가 기각·삭제됨 → isHidden = false, 내용 복원 |
 * | 그 밖 | | | 신고 수만 맞춤 |
 *
 * 운영진이 숨김을 풀 때 남은 신고도 기각하는 이유: 앱은 신고 수가 5 이상이어도 가리고,
 * 신고 수를 그대로 두면 다음 신고 한 건에 바로 다시 숨겨진다.
 * @param {FirebaseFirestore.Firestore} db
 * @param {{postId: string, commentId: (string|null)}} target
 * @return {Promise<string>} "missing" | "hidden" | "restored" | "none"
 */
async function syncModeration(db, {postId, commentId}) {
  const postRef = db.collection("posts").doc(postId);
  const isPost = commentId === null;
  const targetRef = isPost ? postRef :
    postRef.collection("comments").doc(commentId);
  const savedRef = moderationRef(db, postId, commentId);
  const targetId = isPost ? postId : commentId;

  return db.runTransaction(async (transaction) => {
    const [target, saved, sameIdReports] = await Promise.all([
      transaction.get(targetRef),
      transaction.get(savedRef),
      transaction.get(
          db.collection("reports").where("targetId", "==", targetId),
      ),
    ]);
    if (!target.exists) {
      if (saved.exists) transaction.delete(savedRef);
      return "missing";
    }

    // 탈퇴로 익명화된 신고는 reporterId가 모두 ""라, 신고자가 아니라 문서 수를 센다
    // (한 사람이 같은 대상을 두 번 신고할 수 없는 것은 규칙의 문서 ID가 보장한다)
    const activeReports = sameIdReports.docs.filter((doc) => {
      const parsed = parseReportTarget(doc.data());
      return parsed !== null && parsed.postId === postId &&
        parsed.commentId === commentId &&
        doc.get("status") !== REPORT_STATUS_DISMISSED;
    });
    const count = activeReports.length;
    const isHidden = target.get("isHidden") === true;

    const shouldHide = !saved.exists &&
      (isHidden || count >= HIDE_REPORT_THRESHOLD);
    const releasedByOperator = saved.exists && !isHidden;
    const releasedByCount = saved.exists && isHidden &&
      saved.get("hiddenBy") === HIDDEN_BY_REPORTS &&
      count < HIDE_REPORT_THRESHOLD;
    const shouldRestore = releasedByOperator || releasedByCount;

    if (!shouldHide && !shouldRestore) {
      // 이미 같은 값이면 쓰지 않는다 (중복 실행 시 불필요한 쓰기 방지)
      if ((target.get("reportCount") || 0) !== count) {
        transaction.update(targetRef, {reportCount: count});
      }
      return "none";
    }

    // 내 활동에 복사된 제목·댓글도 함께 바꾼다. 트랜잭션은 모든 읽기가 쓰기보다 먼저여야 한다
    // 댓글 문서의 activityId는 규칙이 검사하지 않는 값이라 쓰지 않고, commentId로 찾는다
    const found = await transaction.get(db.collection("activities")
        .where(isPost ? "targetId" : "commentId", "==", targetId));
    const activities = found.docs.filter((doc) =>
      isPost || doc.get("targetId") === postId);
    const activityField = isPost ? "title" : "comment";

    if (shouldHide) {
      const {original, emptied} = splitContent(
          target.data(), isPost ? POST_CONTENT_FIELDS : COMMENT_CONTENT_FIELDS,
      );
      transaction.set(savedRef, {
        original,
        // 규칙이 이 값으로 작성자 본인만 읽게 한다. 탈퇴로 익명화된 댓글은 ""
        authorId: target.get(isPost ? "author.id" : "user.uid") || "",
        hiddenBy: isHidden ? HIDDEN_BY_OPERATOR : HIDDEN_BY_REPORTS,
        hiddenAt: FieldValue.serverTimestamp(),
      });
      transaction.update(targetRef, {
        ...emptied, isHidden: true, reportCount: count,
      });
      for (const activity of activities) {
        transaction.update(activity.ref, {
          [activityField]: isPost ? HIDDEN_TITLE : HIDDEN_COMMENT,
        });
      }
      return "hidden";
    }

    const original = saved.get("original") || {};
    transaction.update(targetRef, {
      ...original,
      isHidden: false,
      reportCount: releasedByOperator ? 0 : count,
    });
    transaction.delete(savedRef);
    if (releasedByOperator) {
      for (const report of activeReports) {
        transaction.update(report.ref, {status: REPORT_STATUS_DISMISSED});
      }
    }
    const originalText = original[isPost ? "title" : "content"];
    if (typeof originalText === "string") {
      for (const activity of activities) {
        transaction.update(activity.ref, {[activityField]: originalText});
      }
    }
    return "restored";
  });
}

/**
 * 신고 문서가 생기거나 바뀌거나 지워졌을 때 대상을 맞춘다.
 * @param {FirebaseFirestore.Firestore} db
 * @param {string} reportId
 * @param {Object} report 신고 데이터 (지워졌으면 지워지기 전 데이터)
 * @return {Promise<void>}
 */
async function handleReportWritten(db, reportId, report) {
  const target = parseReportTarget(report);
  if (target === null) {
    // 다시 실행해도 같으므로 오류로 끝내지 않는다 (재시도 안 함)
    logger.warn("대상을 알 수 없는 신고라 건너뜀", {reportId});
    return;
  }
  const result = await syncModeration(db, target);
  logger.info("신고 반영", {reportId, ...target, result});
}

/**
 * 문서 수정이 숨김 여부(isHidden)를 바꿨는지 본다.
 * @param {Object} before 수정 전 데이터
 * @param {Object} after 수정 후 데이터
 * @return {boolean}
 */
function isHiddenChanged(before, after) {
  return (before.isHidden === true) !== (after.isHidden === true);
}

/**
 * 지워진 게시글과 그 댓글들의 보관 문서를 모두 지운다. 게시글이 있으면 지우지 않는다.
 * @param {FirebaseFirestore.Firestore} db
 * @param {string} postId
 * @return {Promise<void>}
 */
async function deletePostModeration(db, postId) {
  const post = await db.collection("posts").doc(postId).get();
  if (post.exists) return;
  await db.recursiveDelete(moderationRef(db, postId, null));
}

module.exports = {
  HIDDEN_BY_OPERATOR,
  HIDDEN_BY_REPORTS,
  HIDDEN_COMMENT,
  HIDDEN_TITLE,
  HIDE_REPORT_THRESHOLD,
  deletePostModeration,
  handleReportWritten,
  isHiddenChanged,
  moderationRef,
  parseReportTarget,
  splitContent,
  syncModeration,
};
