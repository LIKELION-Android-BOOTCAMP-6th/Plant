// 닉네임 선점 문서(nicknames)의 문서 ID를 중복 확인용 키로 바꾸는 운영자용 일회성 스크립트 (#875)
// #875 이전에는 닉네임을 그대로 문서 ID로 썼다("Tester001").
// 이제는 영문 대문자(A–Z)만 소문자로 바꾼 키("tester001")를 쓴다.
// 이전하지 않으면 예전 문서가 새 키로 조회되지 않아, 다른 사람이 대소문자만 다른 닉네임으로 가입할 수 있다.
//
// 실행 (functions 폴더에서):
//   node scripts/migrateNicknameKeys.js --project <프로젝트ID> [--dry-run]
// - --dry-run: 바꿀 내용만 보여 주고 아무것도 쓰지 않는다
// - 실제 실행은 프로젝트 ID를 그대로 입력해야 진행된다 (다른 값을 넣거나 입력 없이 끝나면 취소)
// - 운영 접속: 서비스 계정 키 파일 경로를 GOOGLE_APPLICATION_CREDENTIALS에 넣고 실행한다
// - 에뮬레이터 접속: FIRESTORE_EMULATOR_HOST를 넣는다
//
// 순서: #875 보안 규칙 배포 → 이 스크립트 → #875 앱 출시
// - 규칙보다 먼저 실행하면, 그 사이 옛 규칙이 닉네임 그대로의 ID로 새 문서를 만들 수 있다 (다시 실행하면 이전됨)
// - 새 앱은 옛 규칙에서 대문자가 든 닉네임을 등록하지 못한다 (문서 ID와 닉네임이 달라 거부)
// 여러 번 실행해도 안전하다: 이미 키 ID인 문서만 남으면 바꿀 것이 없다.
//
// 같은 키에 문서가 여러 개면(대소문자만 다른 닉네임이 이미 함께 등록됨) 문서 생성 시각이 가장 이른 쪽이 키를 가진다.
// 나머지 계정의 users.nickname은 바꾸지 않는다 (12-19 결정: 겹치는 기존 계정은 그대로 둠).
// 겹친 목록은 실행 결과에 보여 준다.
//
// 종료 코드: 0 완료·dry-run·바꿀 것 없음, 1 오류, 3 취소
const readline = require("node:readline/promises");
const {initializeApp} = require("firebase-admin/app");
const {getFirestore} = require("firebase-admin/firestore");

const EXIT_CODE = {
  OK: 0,
  ERROR: 1,
  CANCELLED: 3,
};

// Firestore 쓰기 batch 한 번에 넣을 수 있는 최대 쓰기 수
const BATCH_LIMIT = 500;

const USAGE = "사용법: node scripts/migrateNicknameKeys.js " +
  "--project <프로젝트ID> [--dry-run]";

/**
 * 중복 확인용 키: 영문 대문자(A–Z)만 소문자로 바꾼다.
 * 앱의 NicknameRule.toDuplicateKey, 보안 규칙의 asciiLower와 같은 방식이어야 한다.
 * (String.toLowerCase()는 É·Σ 같은 영문 이외 글자도 바꿔 앱·규칙과 달라지므로 쓰지 않는다)
 * @param {string} nickname
 * @return {string}
 */
function nicknameKey(nickname) {
  return nickname.replace(/[A-Z]/g, (c) => c.toLowerCase());
}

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
 * 이전 계획을 만든다 (Firestore에 접근하지 않는 순수 함수).
 * - 키는 문서 ID로 만든다 (#875 이전 문서는 ID가 닉네임 그대로다)
 * - 같은 키의 문서 중 생성 시각이 가장 이른 문서가 키를 가진다 (같으면 ID 순서)
 * - 가진 문서의 ID가 키가 아니면 키 문서를 그 내용으로 쓴다 (이미 있으면 덮어쓴다)
 * - ID가 키가 아닌 문서는 모두 지운다
 * - 소유자(uid)가 둘 이상인 키는 겹친 계정으로 보고한다
 * @param {{id: string, nickname: (string|undefined), uid: (string|undefined),
 *   createTime: number}[]} docs createTime은 밀리초
 * @return {{writes: {key: string, nickname: string, uid: string}[],
 *   deletes: string[],
 *   overlaps: {key: string, winner: Object, others: Object[]}[]}}
 */
function planMigration(docs) {
  const groups = new Map();
  for (const doc of docs) {
    const key = nicknameKey(doc.id);
    if (!groups.has(key)) groups.set(key, []);
    groups.get(key).push(doc);
  }

  const writes = [];
  const deletes = [];
  const overlaps = [];
  for (const [key, group] of [...groups].sort(([a], [b]) => (a < b ? -1 : 1))) {
    const sorted = [...group].sort((a, b) =>
      a.createTime - b.createTime || (a.id < b.id ? -1 : a.id > b.id ? 1 : 0));
    const winner = sorted[0];
    if (winner.id !== key) {
      writes.push({
        key,
        nickname: winner.nickname || winner.id,
        uid: winner.uid || "",
      });
    }
    for (const doc of group) {
      if (doc.id !== key) deletes.push(doc.id);
    }
    const others = sorted.slice(1).filter((doc) => doc.uid !== winner.uid);
    if (others.length > 0) overlaps.push({key, winner, others});
  }
  return {writes, deletes, overlaps};
}

/**
 * 계획을 사람이 읽을 수 있는 줄로 만든다.
 * @param {Object} plan planMigration의 결과
 * @return {string[]}
 */
function describePlan(plan) {
  const lines = [
    `키 문서 쓰기 ${plan.writes.length}개 · 예전 문서 삭제 ${plan.deletes.length}개 · ` +
      `겹친 키 ${plan.overlaps.length}개`,
  ];
  plan.writes.forEach((w) =>
    lines.push(`  쓰기  nicknames/${w.key} ← ` +
      `{nickname: ${w.nickname}, uid: ${w.uid}}`));
  plan.deletes.forEach((id) => lines.push(`  삭제  nicknames/${id}`));
  plan.overlaps.forEach((o) => {
    lines.push(`  겹침  ${o.key}: 키 소유 ${o.winner.uid} (${o.winner.id})`);
    o.others.forEach((d) => lines.push(`          그대로 둠 ${d.uid} (${d.id})`));
  });
  return lines;
}

/**
 * nicknames 문서를 모두 읽어 계획을 만들고, 확인을 받은 뒤 실행한다.
 * 쓰기는 batch로 나눠 보낸다. 키 문서 쓰기를 먼저 보내고 삭제는 나중에 보내므로,
 * 중간에 실패해도 예전 문서만 남고 키 문서가 빠지는 일은 없다 (다시 실행하면 이어서 처리된다)
 * @param {Object} params
 * @param {FirebaseFirestore.Firestore} params.db
 * @param {boolean} [params.dryRun]
 * @param {function(): Promise<string>} params.confirm 입력값을 돌려준다
 * @param {string} params.project 확인 입력과 비교할 프로젝트 ID
 * @param {function(string): void} [params.print]
 * @return {Promise<{status: string, plan: Object}>}
 */
async function migrateNicknameKeys({
  db, dryRun = false, confirm, project, print = console.log,
}) {
  const snapshot = await db.collection("nicknames").get();
  const plan = planMigration(snapshot.docs.map((doc) => ({
    id: doc.id,
    nickname: doc.get("nickname"),
    uid: doc.get("uid"),
    createTime: doc.createTime.toMillis(),
  })));

  print(`nicknames 문서 ${snapshot.size}개`);
  describePlan(plan).forEach((line) => print(line));

  if (plan.writes.length === 0 && plan.deletes.length === 0) {
    print("바꿀 문서가 없습니다.");
    return {status: "nothing", plan};
  }
  if (dryRun) {
    print("dry-run: 아무것도 쓰지 않았습니다.");
    return {status: "dry-run", plan};
  }
  if ((await confirm()).trim() !== project) {
    print("입력이 없거나 프로젝트 ID와 달라 취소했습니다. 아무것도 쓰지 않았습니다.");
    return {status: "cancelled", plan};
  }

  const collection = db.collection("nicknames");
  const operations = [
    ...plan.writes.map((w) => (batch) =>
      batch.set(collection.doc(w.key), {nickname: w.nickname, uid: w.uid})),
    ...plan.deletes.map((id) => (batch) => batch.delete(collection.doc(id))),
  ];
  for (let i = 0; i < operations.length; i += BATCH_LIMIT) {
    const batch = db.batch();
    operations.slice(i, i + BATCH_LIMIT).forEach((apply) => apply(batch));
    await batch.commit();
  }
  print(`완료: 키 문서 ${plan.writes.length}개 쓰기, 예전 문서 ${plan.deletes.length}개 삭제`);
  return {status: "migrated", plan};
}

/**
 * 터미널에서 프로젝트 ID 입력을 받는다. 입력이 닫히거나 Ctrl+C를 누르면 빈 값 → 취소.
 * (rl.question은 입력이 닫혀도 끝나지 않으므로 close를 따로 받는다. deleteAccountByEmail.js와 같은 방식)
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
            `\n[${target} / ${project}] 위 내용대로 nicknames 문서를 바꿉니다.\n` +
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
  const result = await migrateNicknameKeys({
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
  nicknameKey,
  parseArgs,
  planMigration,
  describePlan,
  migrateNicknameKeys,
};
