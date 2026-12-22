// 지워진 게시글을 가리키는 activity를 1회 정리하는 운영자용 스크립트 (#980)
// #980 이전에는 게시글을 지워도, 그 글에 다른 사용자가 남긴 댓글·좋아요·북마크 activity가
// 그 사용자의 "내 활동" 목록에 남았다 (앱이 지우려 해도 보안 규칙에 거부됨).
// 이제는 onPostDeleted 트리거가 지우지만, 트리거 배포 전에 남은 activity는 이 스크립트로 지운다.
//
// 실행 (functions 폴더에서):
//   node scripts/cleanUpOrphanedPostActivities.js \
//     --project <프로젝트ID> [--dry-run]
// - --dry-run: 지울 내용만 보여 주고 아무것도 지우지 않는다
// - 실제 실행은 프로젝트 ID를 그대로 입력해야 진행된다 (다른 값을 넣거나 입력 없이 끝나면 취소)
// - 운영 접속: 서비스 계정 키 파일 경로를 GOOGLE_APPLICATION_CREDENTIALS에 넣고 실행한다
// - 에뮬레이터 접속: FIRESTORE_EMULATOR_HOST를 넣는다
//
// 순서: onPostDeleted 함수 배포 → 이 스크립트 (개발 → 운영)
// - 함수보다 먼저 실행해도 되지만, 그 사이 지운 게시글의 activity는 다시 실행해야 지워진다
// - #625 activities 생성 규칙이 배포되기 전에는 함수가 조회한 뒤에 도착한 좋아요·북마크 activity가
//   남을 수 있다 → 그 규칙을 배포한 뒤 --dry-run으로 한 번 더 확인하고, 남은 것이 있으면 실행한다
// 사용자가 앱을 쓰는 중에 실행하거나 여러 번 실행해도 된다:
// 지울 때 게시글마다 게시글이 없는지 다시 확인하고 activity를 다시 조회한다 (onPostDeleted와 같은 함수)
//
// targetId가 비어 있는 activity는 어느 게시글인지 알 수 없어 건드리지 않고 개수만 보여 준다.
//
// 종료 코드: 0 완료·dry-run·지울 것 없음, 1 오류, 3 취소
const readline = require("node:readline/promises");
const {initializeApp} = require("firebase-admin/app");
const {getFirestore} = require("firebase-admin/firestore");
const {deletePostActivities} = require("../postActivityCleanup");

const EXIT_CODE = {
  OK: 0,
  ERROR: 1,
  CANCELLED: 3,
};

const USAGE = "사용법: node scripts/cleanUpOrphanedPostActivities.js " +
  "--project <프로젝트ID> [--dry-run]";

// getAll 한 번에 읽을 게시글 수 (요청 하나가 너무 커지지 않게 나눈다)
const POST_READ_CHUNK_SIZE = 300;

/**
 * 명령줄 인자를 읽는다. 잘못되면 예외를 던진다.
 * @param {string[]} argv process.argv.slice(2)
 * @return {{project: string, dryRun: boolean}}
 */
function parseArgs(argv) {
  const options = {project: "", dryRun: false};
  for (let i = 0; i < argv.length; i++) {
    const arg = argv[i];
    if (arg === "--dry-run") {
      options.dryRun = true;
    } else if (arg === "--project") {
      const value = argv[i + 1];
      if (!value || value.startsWith("--")) {
        throw new Error(`${arg} 다음에 값이 없습니다.\n${USAGE}`);
      }
      options.project = value.trim();
      i++;
    } else {
      throw new Error(`알 수 없는 인자: ${arg}\n${USAGE}`);
    }
  }
  if (!options.project) {
    throw new Error(`--project는 꼭 넣어야 합니다.\n${USAGE}`);
  }
  return options;
}

/**
 * 지울 activity를 게시글별로 묶는다 (Firestore에 접근하지 않는 순수 함수).
 * @param {{id: string, targetId: (string|undefined),
 *   type: (string|undefined)}[]} activities
 * @param {Set<string>} existingPostIds 지금 있는 게시글 ID
 * @return {{orphans: Map<string, {id: string, type: string}[]>,
 *   noTarget: string[]}}
 *   orphans: 없는 게시글 ID → 그 글을 가리키는 activity (게시글 ID 순서)
 *   noTarget: targetId가 비어 있어 건드리지 않는 activity ID
 */
function planCleanup(activities, existingPostIds) {
  const orphans = new Map();
  const noTarget = [];
  for (const activity of activities) {
    const {id, targetId} = activity;
    if (typeof targetId !== "string" || targetId === "") {
      noTarget.push(id);
      continue;
    }
    if (existingPostIds.has(targetId)) continue;
    if (!orphans.has(targetId)) orphans.set(targetId, []);
    orphans.get(targetId).push({id, type: activity.type || "(유형 없음)"});
  }
  const sorted = new Map([...orphans].sort(([a], [b]) => (a < b ? -1 : 1)));
  return {orphans: sorted, noTarget};
}

/**
 * 계획을 사람이 읽을 수 있는 줄로 만든다.
 * @param {Object} plan planCleanup의 결과
 * @return {string[]}
 */
function describePlan(plan) {
  const total = [...plan.orphans.values()]
      .reduce((sum, list) => sum + list.length, 0);
  const byType = new Map();
  plan.orphans.forEach((list) => list.forEach(({type}) =>
    byType.set(type, (byType.get(type) || 0) + 1)));
  const typeSummary = [...byType].map(([type, n]) => `${type} ${n}`).join(", ");

  const lines = [
    `지울 activity ${total}개 (없는 게시글 ${plan.orphans.size}개)` +
      (typeSummary ? ` · ${typeSummary}` : "") +
      ` · targetId 없음(건드리지 않음) ${plan.noTarget.length}개`,
  ];
  plan.orphans.forEach((list, postId) => lines.push(
      `  posts/${postId} (없음): ` +
      list.map(({id, type}) => `${type} ${id}`).join(", ")));
  plan.noTarget.forEach((id) => lines.push(
      `  건너뜀  activities/${id}: targetId가 비어 있음`));
  return lines;
}

/**
 * activity가 가리키는 게시글 중 지금 있는 게시글 ID를 읽는다.
 * @param {FirebaseFirestore.Firestore} db
 * @param {string[]} postIds
 * @return {Promise<Set<string>>}
 */
async function readExistingPostIds(db, postIds) {
  const existing = new Set();
  for (let i = 0; i < postIds.length; i += POST_READ_CHUNK_SIZE) {
    const refs = postIds.slice(i, i + POST_READ_CHUNK_SIZE)
        .map((id) => db.collection("posts").doc(id));
    const snapshots = await db.getAll(...refs);
    snapshots.filter((doc) => doc.exists)
        .forEach((doc) => existing.add(doc.id));
  }
  return existing;
}

/**
 * activity를 모두 읽어 지울 내용을 보여 주고, 확인을 받은 뒤 게시글마다 지운다.
 * 확인을 기다리는 동안 사용자가 activity를 지울 수 있어, 보여 준 목록을 그대로 쓰지 않고
 * 게시글마다 deletePostActivities(onPostDeleted와 같은 함수)로 다시 확인·조회해 지운다.
 * 중간에 실패하면 끝난 게시글만 정리돼 있고, 다시 실행하면 나머지를 처리한다.
 * @param {Object} params
 * @param {FirebaseFirestore.Firestore} params.db
 * @param {boolean} [params.dryRun]
 * @param {function(): Promise<string>} params.confirm 입력값을 돌려준다
 * @param {string} params.project 확인 입력과 비교할 프로젝트 ID
 * @param {function(string): void} [params.print]
 * @return {Promise<{status: string, plan: Object, deleted: number}>}
 *   deleted: 조회되어 삭제를 요청한 activity 수 (확인 뒤 사용자가 먼저 지운 것도 센다.
 *   cleaned일 때만 0보다 클 수 있다)
 */
async function cleanUpOrphanedPostActivities({
  db, dryRun = false, confirm, project, print = console.log,
}) {
  const snapshot = await db.collection("activities")
      .select("targetId", "type").get();
  const activities = snapshot.docs.map((doc) => ({
    id: doc.id, targetId: doc.get("targetId"), type: doc.get("type"),
  }));
  const postIds = [...new Set(activities.map((a) => a.targetId)
      .filter((id) => typeof id === "string" && id !== ""))];
  const plan = planCleanup(activities, await readExistingPostIds(db, postIds));

  print(`activities 문서 ${activities.length}개 · 가리키는 게시글 ${postIds.length}개`);
  describePlan(plan).forEach((line) => print(line));

  if (plan.orphans.size === 0) {
    print("지울 activity가 없습니다.");
    return {status: "nothing", plan, deleted: 0};
  }
  if (dryRun) {
    print("dry-run: 아무것도 지우지 않았습니다.");
    return {status: "dry-run", plan, deleted: 0};
  }
  if ((await confirm()).trim() !== project) {
    print("입력이 없거나 프로젝트 ID와 달라 취소했습니다. 아무것도 지우지 않았습니다.");
    return {status: "cancelled", plan, deleted: 0};
  }

  let deleted = 0;
  for (const postId of plan.orphans.keys()) {
    const result = await deletePostActivities(db, postId);
    if (result.skipped) print(`  건너뜀  posts/${postId}: 그 사이 게시글이 생김`);
    deleted += result.deleted;
  }
  print(`완료. 삭제를 요청한 activity ${deleted}개`);
  return {status: "cleaned", plan, deleted};
}

/**
 * 터미널에서 프로젝트 ID 입력을 받는다. 입력이 닫히거나 Ctrl+C를 누르면 빈 값 → 취소.
 * (rl.question은 입력이 닫혀도 끝나지 않으므로 close를 따로 받는다. migrateNicknameKeys.js와 같은 방식)
 * @param {string} target
 * @param {string} project
 * @return {function(): Promise<string>}
 */
function promptForProject(target, project) {
  return async () => {
    const rl = readline.createInterface({
      input: process.stdin,
      output: process.stdout,
    });
    try {
      return await new Promise((resolve, reject) => {
        rl.once("close", () => resolve(""));
        rl.once("SIGINT", () => rl.close());
        rl.question(
            `\n[${target} / ${project}] 위 activity를 지웁니다.\n` +
            `계속하려면 프로젝트 ID(${project})를 그대로 입력하세요: `,
        ).then(resolve, reject);
      });
    } finally {
      rl.close();
    }
  };
}

/**
 * 명령줄 실행 진입점.
 * @return {Promise<number>} 종료 코드
 */
async function main() {
  const options = parseArgs(process.argv.slice(2));
  const emulator = process.env.FIRESTORE_EMULATOR_HOST;
  const target = emulator ? `에뮬레이터 (Firestore ${emulator})` : "운영 서버";
  console.log(`접속 대상: ${target} / 프로젝트: ${options.project}`);

  const app = initializeApp({projectId: options.project});
  const result = await cleanUpOrphanedPostActivities({
    db: getFirestore(app),
    dryRun: options.dryRun,
    confirm: promptForProject(target, options.project),
    project: options.project,
  });
  return result.status === "cancelled" ? EXIT_CODE.CANCELLED : EXIT_CODE.OK;
}

if (require.main === module) {
  main().then(
      (code) => {
        process.exitCode = code;
      },
      (error) => {
        console.error("실패:", error.message);
        if (error.code) console.error("오류 코드:", error.code);
        process.exitCode = EXIT_CODE.ERROR;
      },
  );
}

module.exports = {
  parseArgs,
  planCleanup,
  describePlan,
  cleanUpOrphanedPostActivities,
};
