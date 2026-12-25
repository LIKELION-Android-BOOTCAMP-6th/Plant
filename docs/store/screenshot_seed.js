// 스토어 스크린샷용 예시 데이터를 로컬 에뮬레이터에 넣는다 (#939, docs/PLAY_STORE_LISTING.md 4절 "찍은 방법")
//
// 로컬 에뮬레이터(Auth 9099, Firestore 8080)에만 쓴다. 개발·운영 프로젝트에는 연결하지 않는다.
//   node docs/store/screenshot_seed.js            전체 (계정·화분·학습 기록·게시글·공부 중인 샘플 계정)
//   node docs/store/screenshot_seed.js studying   공부 중인 샘플 계정의 갱신 시각만 다시 씀
// 공부 중 목록은 갱신한 지 25분이 지난 계정을 숨기므로(ObserveStudyingUsersUseCase),
// 학습 화면을 찍기 직전에 studying을 한 번 더 실행한다.
// 내용(닉네임·화분·글)은 같은 폴더의 screenshot_data.json에서 읽는다. 날짜는 실행한 날(한국 시간) 기준으로 만든다.
process.env.FIRESTORE_EMULATOR_HOST = "127.0.0.1:8080";
process.env.FIREBASE_AUTH_EMULATOR_HOST = "127.0.0.1:9099";

const fs = require("fs");
const path = require("path");
// firebase-admin은 functions/node_modules의 것을 쓴다 (functions에서 npm install을 해 둔 상태여야 함)
const req = require("module").createRequire(path.join(__dirname, "../../functions/index.js"));
const {initializeApp} = req("firebase-admin/app");
const {getFirestore, Timestamp, FieldValue} = req("firebase-admin/firestore");
const {getAuth} = req("firebase-admin/auth");

const PROJECT_ID = "demo-plant";
const EMAIL = "me@shot.test";
const PASSWORD = "shot1234";
const DAY_MS = 86400000;
const KST_OFFSET_MS = 9 * 3600000;
// 촬영용 앱이 타이머를 시작할 때 더하는 시간 (1시간 23분 14초). 촬영용 앱 수정은 레포에 없으므로
// docs/PLAY_STORE_LISTING.md 4절 "찍은 방법"의 StudyingViewModel.kt 줄과 같은 값으로 둔다
const SHOT_ADDED_TIME_MS = 4994000;

initializeApp({projectId: PROJECT_ID});
const db = getFirestore();
const D = JSON.parse(fs.readFileSync(path.join(__dirname, "screenshot_data.json"), "utf8"));
const mode = process.argv[2] || "all";

/** 오늘에서 daysAgo일 전의 한국 날짜 "yyyy-MM-dd" */
const kstDate = (daysAgo) => new Date(Date.now() + KST_OFFSET_MS - daysAgo * DAY_MS).toISOString().slice(0, 10);
const kst = (date, hm) => new Date(`${date}T${hm}:00+09:00`);
const ts = (d) => Timestamp.fromDate(d);
const userOf = (uid) => D.users.find((u) => u.uid === uid);
const tagOf = (id) => ({id, name: D.tags[id][0], parentId: "", no: D.tags[id][1]});
const pad = (n) => String(n).padStart(2, "0");

// 실행할 때마다 같은 기록이 나오게 하는 난수
let seed = 7;
const rnd = () => (seed = (seed * 1103515245 + 12345) % 2147483648) / 2147483648;

async function writeStudying() {
  for (const s of D.studying) {
    const u = userOf(s.uid);
    await db.doc(`studying/${s.uid}`).set({
      nickname: u.nickname, tag: D.studyingTag, studyingTime: s.min * 60000,
      profileImg: u.profileImg, updatedAt: FieldValue.serverTimestamp(),
    });
  }
}

async function writeLog(potId, id, title, goals, start, min) {
  // 1시간 이상인 기록만 보상이 있다 (functions/calculations.js computeStudyReward).
  // 예시 기록은 모두 3시간 미만이라 1시간 단계의 보상(정성 1, 박스 1)만 넣는다
  const rewarded = min >= 60;
  const doc = {
    uid: "me", title, contents: goals.map((g) => g[0]), completedContents: goals.map((g) => g[1]),
    studyingTime: min * 60000, startedAt: ts(start), createAt: ts(new Date(start.getTime() + min * 60000)),
    rewardStatus: rewarded ? "granted" : "none", rewardSeen: true,
  };
  if (rewarded) doc.reward = {items: ["heart"], box: 1};
  await db.doc(`users/me/pots/${potId}/logs/${id}`).set(doc);
}

async function writeAll() {
  try {
    await getAuth().deleteUser("me");
  } catch (e) {
    // 처음 실행이면 계정이 없다
  }
  await getAuth().createUser({uid: "me", email: EMAIL, password: PASSWORD});

  const today = kstDate(0);
  let total = 0;
  for (const p of D.pots) {
    const time = Math.round(p.hours * 3600000);
    total += time;
    await db.doc(`users/me/pots/${p.id}`).set({
      tag_id: p.tag, tag_name: D.tags[p.tag][0], name: p.name, potTotalStudyingTime: time,
      createdAt: ts(kst(p.created, "10:00")),
      completedAt: p.completed ? ts(kst(p.completed, "21:00")) : null,
      isCompleted: !!p.completed,
      lastStudiedAt: ts(kst(p.completed || kstDate(p.id === D.mainPotId ? 0 : 2), "15:45")),
      potLevel: p.level, potType: p.type, goalPresets: p.presets,
    });
  }

  // 지난 24일의 기록. 쉬는 날을 넣어 오늘까지 4일 연속이 되게 한다 (리포트의 "연속")
  const active = D.pots.filter((p) => !p.completed);
  let n = 0;
  for (let daysAgo = 24; daysAgo >= 1; daysAgo--) {
    if ([19, 12, 5, 4].includes(daysAgo)) continue;
    const count = 1 + Math.floor(rnd() * 3);
    let hour = 8 + Math.floor(rnd() * 3);
    for (let i = 0; i < count; i++) {
      const pot = i === 0 ? active[0] : active[Math.floor(rnd() * active.length)];
      const min = 25 + Math.floor(rnd() * 80);
      const title = pot.titles[Math.floor(rnd() * pot.titles.length)];
      const start = kst(kstDate(daysAgo), `${pad(hour)}:${pad(Math.floor(rnd() * 6) * 10)}`);
      await writeLog(pot.id, `seed${n++}`, title, [[title, true]], start, min);
      hour += 3 + Math.floor(rnd() * 2);
    }
  }
  // 오늘 기록 (홈의 "오늘 학습 시간", 리포트 일간). screenshot_data.json의 today는 시간 순서로 적는다
  // (마지막 줄의 끝 시각을 lastStudyEndedAt으로 쓴다)
  let lastEnd = null;
  for (const t of D.today) {
    const start = kst(today, t.start);
    await writeLog(D.mainPotId, `seed${n++}`, t.title, t.goals, start, t.min);
    lastEnd = new Date(start.getTime() + t.min * 60000);
  }
  // 보안 규칙(firestore.rules userStudySaved)은 lastStudyEndedAt보다 먼저 시작한 기록을 거부한다.
  // 촬영용 앱은 더한 시간만큼 시작 시각을 앞당기므로, 아래 시각 뒤에 "공부 시작"을 눌러야 저장된다
  const studyStartAfter = new Date(lastEnd.getTime() + SHOT_ADDED_TIME_MS);
  if (Date.now() < studyStartAfter.getTime()) {
    // 초를 올림한 시:분 (17:08:14이면 17:09)
    const hm = new Date(studyStartAfter.getTime() + KST_OFFSET_MS + 59999).toISOString().slice(11, 16);
    console.warn(`주의: 학습 화면·결과 화면은 한국 시간 ${hm} 이후에 "공부 시작"을 눌러야 저장돼요. ` +
        "그 전에 찍으려면 screenshot_data.json의 today를 앞당기세요.");
  }

  // 어제까지 출석한 상태라, 앱을 열면 출석 창이 "출석하기" 버튼과 함께 뜬다
  const yesterday = kstDate(1);
  if (yesterday.slice(0, 7) !== today.slice(0, 7)) {
    console.warn("주의: 오늘이 1일이라 출석판이 빈 판으로 나와요 (앱은 지난달 출석을 이번 달에 세지 않아요).");
  }
  await db.doc("users/me").set({
    nickname: D.me.nickname, profileImg: D.me.profileImg, unlockedProfileLevel: 6,
    unlockedProfileLevels: {cactus1: 2}, ownedPotTypes: ["cactus1"],
    lastSelectedPotId: D.mainPotId, isFirstLogin: false, consentedAt: ts(kst("2026-06-01", "09:00")),
    activeSessionToken: null, totalStudyTime: total,
    lastStudyEndedAt: ts(lastEnd), lastStudyPotId: D.mainPotId, lastStudySessionId: `seed${n - 1}`,
    gold: 2350, dailyGoldClaimedDate: null, completedPotsCount: 1, lastCompletedPotId: "pot_hist",
    dailyCheckThisMonth: {count: 10, lastCheckedDate: yesterday, lastCheckedAt: ts(kst(yesterday, "08:20"))},
    item: {heart: 14, sun: 9, water: 7, fertilizer: 4, nutrient: 2, box: 1},
  });
  await db.doc(`nicknames/${D.me.nickname}`).set({nickname: D.me.nickname, uid: "me"});

  const now = Date.now();
  for (const p of D.posts) {
    const a = userOf(p.by);
    const logs = (p.logs || []).map((l, i) => {
      const startedAt = now - l.daysAgo * DAY_MS - (p.minAgo + 200 + i) * 60000;
      return {
        id: `${p.id}_log${i}`, title: l.title, contents: l.goals.map((g) => g[0]),
        completedContents: l.goals.map((g) => g[1]), studyingTime: l.min * 60000,
        startedAt, createAt: startedAt + l.min * 60000, selected: false,
      };
    });
    await db.doc(`posts/${p.id}`).set({
      author: {id: a.uid, nickname: a.nickname, profileImg: a.profileImg},
      title: p.title, content: p.content, tag: tagOf(p.tag),
      // comments가 있는 글은 screenshot_data.json의 comment를 그 개수와 같게 둔다.
      // 댓글 수 트리거(syncCommentCountOnCreate)는 댓글 문서가 처음 생길 때만 다시 센다
      commentCount: p.comment, likeCount: p.like, likedBy: [], bookmarkCount: p.bookmark, bookmarkedBy: [],
      createdAt: ts(new Date(now - p.minAgo * 60000)), activityId: `act_${p.id}`,
      isShared: p.shared, updatedAt: null, reportCount: 0, isHidden: false,
      studyLogs: p.shared ? logs : null,
    });
    let c = 0;
    for (const [uid, content] of p.comments || []) {
      const u = userOf(uid);
      await db.doc(`posts/${p.id}/comments/c${c}`).set({
        user: {uid, nickname: u.nickname, profileImg: u.profileImg}, content, activityId: `act_${p.id}_c${c}`,
        createdAt: ts(new Date(now - (p.minAgo - 5 - c * 6) * 60000)), reportCount: 0, isHidden: false,
      });
      c++;
    }
  }
  await writeStudying();
}

(mode === "studying" ? writeStudying() : writeAll()).then(
    () => {
      console.log(`완료: ${mode} (로그인 계정 ${EMAIL})`);
      process.exit(0);
    },
    (e) => {
      console.error(e);
      process.exit(1);
    },
);
