// nicknames, feedbacks, studying, Tags 규칙 테스트
const {describe, it, before, after, beforeEach} = require("node:test");
const {assertFails, assertSucceeds} = require("@firebase/rules-unit-testing");
const {deleteDoc, doc, getDoc, runTransaction, serverTimestamp, setDoc, updateDoc, writeBatch} = require("firebase/firestore");
const {ALICE, BOB, createTestEnv, nicknameKey, seed} = require("../helpers");

describe("기타 컬렉션", () => {
  let testEnv;
  before(async () => {
    testEnv = await createTestEnv();
  });
  after(async () => {
    await testEnv.cleanup();
  });
  beforeEach(async () => {
    await testEnv.clearFirestore();
    await seed(testEnv, async (db) => {
      await setDoc(doc(db, "nicknames", "앨리스"), {nickname: "앨리스", uid: ALICE});
      await setDoc(doc(db, "Tags", "tag1"), {name: "공부"});
    });
  });

  const asAlice = () => testEnv.authenticatedContext(ALICE).firestore();
  const asBob = () => testEnv.authenticatedContext(BOB).firestore();
  const asGuest = () => testEnv.unauthenticatedContext().firestore();

  describe("nicknames", () => {
    it("빈 닉네임은 본인 uid로 선점할 수 있다", async () => {
      await assertSucceeds(setDoc(doc(asBob(), "nicknames", "밥"), {nickname: "밥", uid: BOB}));
    });

    it("이미 있는 닉네임은 덮어쓸 수 없다", async () => {
      await assertFails(setDoc(doc(asBob(), "nicknames", "앨리스"), {nickname: "앨리스", uid: BOB}));
    });

    it("다른 사람 uid로 선점하거나 문서 ID와 닉네임이 다르면 거부", async () => {
      await assertFails(setDoc(doc(asBob(), "nicknames", "밥"), {nickname: "밥", uid: ALICE}));
      await assertFails(setDoc(doc(asBob(), "nicknames", "밥"), {nickname: "다른이름", uid: BOB}));
    });

    it("소유자만 삭제할 수 있다", async () => {
      await assertFails(deleteDoc(doc(asBob(), "nicknames", "앨리스")));
      await assertSucceeds(deleteDoc(doc(asAlice(), "nicknames", "앨리스")));
    });

    // 문서 ID는 중복 확인용 키 (#875): 영문 대문자(A–Z)만 소문자로 바꾼 값
    it("영문 대소문자만 다른 닉네임은 같은 키라 선점할 수 없다 (#875)", async () => {
      await seed(testEnv, async (db) => {
        await setDoc(doc(db, "nicknames", "tester001"), {nickname: "Tester001", uid: ALICE});
      });
      for (const nickname of ["tester001", "TESTER001", "Tester001"]) {
        await assertFails(setDoc(doc(asBob(), "nicknames", "tester001"), {nickname, uid: BOB}));
      }
    });

    it("문서 ID가 닉네임의 키와 같아야 선점할 수 있다 (#875)", async () => {
      // 키가 아닌 ID(옛 앱처럼 닉네임 그대로)로는 거부 — 대문자를 넣어 중복 확인을 피하지 못하게
      await assertFails(setDoc(doc(asBob(), "nicknames", "Tester002"), {nickname: "Tester002", uid: BOB}));
      await assertFails(setDoc(doc(asBob(), "nicknames", "tester002"), {nickname: "Tester003", uid: BOB}));
      await assertSucceeds(setDoc(doc(asBob(), "nicknames", "tester002"), {nickname: "Tester002", uid: BOB}));
    });

    it("영문 이외 글자는 키에서 바꾸지 않는다 (#875, 알려진 한계: É와 é는 다른 닉네임)", async () => {
      await assertFails(setDoc(doc(asBob(), "nicknames", "école"), {nickname: "École", uid: BOB}));
      await assertSucceeds(setDoc(doc(asBob(), "nicknames", "École"), {nickname: "École", uid: BOB}));
      await assertSucceeds(setDoc(doc(asBob(), "nicknames", "straße"), {nickname: "STRAßE", uid: BOB}));
    });

    it("nickname 필드가 문자열이 아니면 거부 (#875)", async () => {
      await assertFails(setDoc(doc(asBob(), "nicknames", "123"), {nickname: 123, uid: BOB}));
    });

    // 닉네임 형식 검사 (#535) — 앱(NicknameRule)이 허용하는 닉네임은 규칙도 허용해야 한다
    // 허용·거부 값은 앱 유닛 테스트(app/src/test/.../domain/util/NicknameRuleTest.kt)와 같은 값을 쓴다. 한쪽을 바꾸면 함께 바꿀 것
    const register = (nickname) =>
      setDoc(doc(asBob(), "nicknames", nicknameKey(nickname)), {nickname, uid: BOB});

    it("정상 닉네임(공백 1칸, 키보드 자모, 숫자만, ASCII 기호 포함)은 선점할 수 있다", async () => {
      const allowed = [
        "새싹",
        "새 싹",
        "ㅋㅋ", // 키보드 자모 U+3131–318E
        "Plant_01",
        "123", // 숫자만
        "^^하하", // ^는 수식 기호(\p{Sk})라 이모지로 보지 않음
      ];
      for (const nickname of allowed) {
        await assertSucceeds(register(nickname));
      }
    });

    it("이모지·기타 기호가 하나라도 있으면 거부 (#738)", async () => {
      const blocked = [
        "🌱🌱", // 이모지만
        "🌱새싹", // 글자와 섞인 이모지
        "1🌱",
        "❤️하트", // 기타 기호 + 모양 선택 문자 U+FE0F
        "❤하트", // 모양 선택 문자 없는 기타 기호
        "1️⃣번", // 키캡 (숫자 + U+FE0F + U+20E3)
        "1⃣번", // 모양 선택 문자 없는 키캡
        "👍🏻좋아", // 피부색 변경 문자
        "👨‍👩‍👧가족", // 결합 문자 ZWJ U+200D
        "❤️‍🔥불꽃", // 모양 선택 문자 뒤 ZWJ
        "🇰🇷한국", // 국기 (지역 표시 문자 2개)
        "별★", "하트♥", "©하나", "36.5°", "㉠하나", // 기타 기호
        "‼️새싹", // 기타 기호가 아닌 이모지(문장 부호 U+203C) + 모양 선택 문자 U+FE0F
      ];
      for (const nickname of blocked) {
        await assertFails(register(nickname));
      }
    });

    it("앞뒤 공백·연속 공백이 있으면 거부", async () => {
      for (const nickname of ["새싹 ", " 새싹", "새  싹", "\t새싹"]) {
        await assertFails(register(nickname));
      }
    });

    it("보이지 않는 문자·일반 공백 외 공백 문자가 있으면 거부", async () => {
      const blocked = [
        "ㅤ새싹", // 한글 채움 문자
        "ᅟ새싹", // 한글 초성 채움 문자
        "새​싹", // 폭 없는 공백
        "새⁠싹", // 단어 결합 문자
        "‮새싹", // 방향 제어 문자
        "﻿새싹", // BOM
        "새­싹", // 소프트 하이픈
        "새 싹", // 줄바꿈 없는 공백
        "새　싹", // 전각 공백
        "새⠀싹", // 점자 공백
        "새\n싹", // 제어 문자
        "새\u0007싹", // 제어 문자
        "새싹", // 사용자 정의 영역
        "새\u{F0000}싹", // 보조 사용자 정의 영역
        "새\u{E0041}싹", // 태그 문자
        "새\u{1D173}싹", // 음악 서식 문자
      ];
      for (const nickname of blocked) {
        await assertFails(register(nickname));
      }
    });

    it("분리형 한글 자모가 있으면 거부 (앱은 NFC로 완성형으로 합친 뒤 저장)", async () => {
      const blocked = [
        "새싹", // 자모로 나뉜 "새싹"
        "새ᄀ", // 혼자 있는 초성 — "새ㄱ"처럼 보임
        "새ꥠ싹", // 옛한글 초성 확장
        "새ힰ싹", // 옛한글 중성 확장
      ];
      for (const nickname of blocked) {
        await assertFails(register(nickname));
      }
    });

    // 이모지를 허용하던 때는 이 값들을 규칙에서 통과시켰다. 이모지를 쓸 수 없게 되어 위치와 상관없이 막는다 (#738)
    it("글자 사이의 결합 문자(ZWJ)·모양 선택 문자(VS)가 있으면 거부", async () => {
      await assertFails(register("새‍싹"));
      await assertFails(register("새️싹"));
      await assertFails(register("새\u{E0100}싹")); // 보조 모양 선택 문자
    });

    it("규칙 이전에 만들어진 형식 위반 닉네임 문서도 소유자는 삭제할 수 있다 (users 문서 없음)", async () => {
      await seed(testEnv, async (db) => {
        await setDoc(doc(db, "nicknames", "앨리스 "), {nickname: "앨리스 ", uid: ALICE});
      });
      await assertSucceeds(deleteDoc(doc(asAlice(), "nicknames", "앨리스 ")));
    });
  });

  // 삭제 후 내 users.nickname이 아직 그 닉네임이면 거부 — 다른 사람이 같은 닉네임을 등록하지 못하게 (#549)
  // 닉네임 변경 트랜잭션 자체(새 닉네임 생성 + 이전 닉네임 삭제 + users 수정)는 users.test.js의 updateProfile 테스트에서 함께 확인
  describe("nicknames 삭제 시 users.nickname 확인", () => {
    beforeEach(async () => {
      await seed(testEnv, async (db) => {
        await setDoc(doc(db, "users", ALICE), {nickname: "앨리스", profileImg: "1", unlockedProfileLevel: 3});
      });
    });

    it("users.nickname이 아직 그 닉네임이면 닉네임 문서만 지울 수 없다", async () => {
      await assertFails(deleteDoc(doc(asAlice(), "nicknames", "앨리스")));
    });

    it("같은 트랜잭션에서 users.nickname을 바꾸지 않고 이전 닉네임만 지우면 거부", async () => {
      const db = asAlice();
      await assertFails(runTransaction(db, async (txn) => {
        const userRef = doc(db, "users", ALICE);
        await txn.get(userRef);
        txn.delete(doc(db, "nicknames", "앨리스"));
        txn.update(userRef, {profileImg: "2"});
      }));
    });

    it("같은 배치에서 users.nickname을 본인 소유가 아닌 닉네임으로 바꾸며 지우는 우회는 거부 (users 규칙)", async () => {
      await seed(testEnv, async (db) => {
        await setDoc(doc(db, "nicknames", "밥"), {nickname: "밥", uid: BOB});
      });
      const db = asAlice();
      for (const nickname of ["밥", "없는이름"]) {
        const batch = writeBatch(db);
        batch.delete(doc(db, "nicknames", "앨리스"));
        batch.update(doc(db, "users", ALICE), {nickname});
        await assertFails(batch.commit());
      }
    });

    it("users 문서가 없으면 지울 수 있다 (회원탈퇴 후 남은 문서 정리)", async () => {
      await seed(testEnv, async (db) => {
        await deleteDoc(doc(db, "users", ALICE));
      });
      await assertSucceeds(deleteDoc(doc(asAlice(), "nicknames", "앨리스")));
    });

    it("데이터 어긋남: users.nickname이 다른 값이면 주인 없는 내 닉네임 문서를 정리할 수 있다", async () => {
      await seed(testEnv, async (db) => {
        await setDoc(doc(db, "users", ALICE), {nickname: "새이름", profileImg: "1"});
      });
      await assertSucceeds(deleteDoc(doc(asAlice(), "nicknames", "앨리스")));
    });

    it("데이터 어긋남: users에 nickname 필드가 없어도 지울 수 있다", async () => {
      await seed(testEnv, async (db) => {
        await setDoc(doc(db, "users", ALICE), {profileImg: "1"});
      });
      await assertSucceeds(deleteDoc(doc(asAlice(), "nicknames", "앨리스")));
    });

    it("없는 닉네임 문서는 users.nickname이 그 닉네임이어도 지울 수 있다 (기존처럼 허용)", async () => {
      await seed(testEnv, async (db) => {
        await setDoc(doc(db, "users", ALICE), {nickname: "유령", profileImg: "1"});
      });
      await assertSucceeds(deleteDoc(doc(asAlice(), "nicknames", "유령")));
    });

    it("users.nickname의 키가 그 문서 ID면 대소문자가 달라도 지울 수 없다 (#875)", async () => {
      await seed(testEnv, async (db) => {
        await setDoc(doc(db, "users", ALICE), {nickname: "ALICE", profileImg: "1"});
        await setDoc(doc(db, "nicknames", "alice"), {nickname: "Alice", uid: ALICE});
      });
      await assertFails(deleteDoc(doc(asAlice(), "nicknames", "alice")));
    });

    it("#875 이전 형식(대문자가 든 ID) 내 문서는 사용 중이어도 지울 수 있다 (키와 달라 새 규칙의 중복 확인에 쓰이지 않음)", async () => {
      await seed(testEnv, async (db) => {
        await setDoc(doc(db, "users", ALICE), {nickname: "Alice", profileImg: "1"});
        await setDoc(doc(db, "nicknames", "Alice"), {nickname: "Alice", uid: ALICE});
      });
      await assertSucceeds(deleteDoc(doc(asAlice(), "nicknames", "Alice")));
    });

    it("다른 사람 소유 닉네임 문서는 내 users.nickname과 상관없이 거부", async () => {
      await seed(testEnv, async (db) => {
        await setDoc(doc(db, "nicknames", "밥"), {nickname: "밥", uid: BOB});
        await setDoc(doc(db, "users", BOB), {nickname: "다른이름"});
      });
      await assertFails(deleteDoc(doc(asAlice(), "nicknames", "밥")));
    });
  });

  describe("feedbacks", () => {
    const feedback = (reporterId) => ({
      type: "bug", reporterId, category: "ui_bug", description: "버튼이 안 눌려요",
      appVersion: "1.0.0", createdAt: serverTimestamp(), status: "pending",
    });

    it("본인 명의 제보는 만들 수 있다", async () => {
      await assertSucceeds(setDoc(doc(asAlice(), "feedbacks", "f1"), feedback(ALICE)));
    });

    it("다른 사람 명의 제보는 거부", async () => {
      await assertFails(setDoc(doc(asAlice(), "feedbacks", "f1"), feedback(BOB)));
    });

    // 입력값 검사 (#634) — 앱 기준: 설명·재현 경로 각 1000자 (DESCRIPTION_MAX_LENGTH, REPRODUCTION_STEPS_MAX_LENGTH),
    // 자동 수집 정보(deviceModel·androidVersion·appVersion)는 100자 상한. 길이는 String.length처럼 UTF-16 단위
    const aliceFeedback = () => doc(asAlice(), "feedbacks", "f1");
    // 앱(Feedback.toFirestoreMap)이 버그 제보에 보내는 필드 전체
    const bugReport = (overrides = {}) => ({
      ...feedback(ALICE), reproductionSteps: "설정 > 버튼 누르기", deviceModel: "SM-S918N", androidVersion: "35",
      ...overrides,
    });

    it("개선사항 제안(선택 필드 없음)은 만들 수 있다", async () => {
      await assertSucceeds(setDoc(aliceFeedback(), {...feedback(ALICE), type: "improvement", category: "new_feature"}));
    });

    it("앱 상한 안의 값(설명·재현 경로 1000자, 자동 수집 정보 100자)은 허용", async () => {
      await assertSucceeds(setDoc(aliceFeedback(), bugReport({
        description: "가".repeat(1000), reproductionSteps: "가".repeat(999) + "a",
        deviceModel: "a".repeat(100), androidVersion: "1".repeat(100), appVersion: "1".repeat(100),
      })));
      await testEnv.clearFirestore();
      // 🌱(U+1F331)는 UTF-16 2자: 500개 = 1000
      await assertSucceeds(setDoc(aliceFeedback(), bugReport({description: "🌱".repeat(500)})));
    });

    it("설명이 비었거나 1000자를 넘거나 문자열이 아니면 거부", async () => {
      await assertFails(setDoc(aliceFeedback(), bugReport({description: ""})));
      await assertFails(setDoc(aliceFeedback(), bugReport({description: "가".repeat(1001)})));
      await assertFails(setDoc(aliceFeedback(), bugReport({description: "가".repeat(999) + "🌱"})));
      await assertFails(setDoc(aliceFeedback(), bugReport({description: 1})));
    });

    it("재현 경로가 1000자를 넘거나 문자열이 아니면 거부", async () => {
      await assertFails(setDoc(aliceFeedback(), bugReport({reproductionSteps: "가".repeat(1001)})));
      await assertFails(setDoc(aliceFeedback(), bugReport({reproductionSteps: 1})));
    });

    it("자동 수집 정보가 100자를 넘거나 문자열이 아니면 거부", async () => {
      for (const field of ["deviceModel", "androidVersion", "appVersion"]) {
        await assertFails(setDoc(aliceFeedback(), bugReport({[field]: "a".repeat(101)})));
        await assertFails(setDoc(aliceFeedback(), bugReport({[field]: 35})));
      }
    });

    it("제보는 아무도 읽을 수 없다 (운영진은 콘솔에서 확인)", async () => {
      await seed(testEnv, async (db) => {
        await setDoc(doc(db, "feedbacks", "f1"), {...feedback(ALICE), createdAt: new Date()});
      });
      await assertFails(getDoc(doc(asAlice(), "feedbacks", "f1")));
    });
  });

  describe("studying", () => {
    // 앱(StudyingRemoteDataSourceImpl.saveStudyingUser)이 보내는 필드와 같게 둔다 (#525)
    const studyingUser = (overrides = {}) => ({
      nickname: "앨리스", profileImg: "", tag: "공부", studyingTime: 60000,
      updatedAt: serverTimestamp(), ...overrides,
    });
    const aliceStudying = () => doc(asAlice(), "studying", ALICE);
    const HOUR_MS = 60 * 60 * 1000;
    const MINUTE_MS = 60 * 1000;
    // 학습 기록 규칙(maxStudyingTimeMs)과 같은 세션 최대 시간
    const MAX_STUDYING_TIME_MS = 24 * HOUR_MS;

    // 닉네임·프로필 이미지는 users 문서 값과 같아야 한다 (#624)
    beforeEach(async () => {
      await seed(testEnv, async (db) => {
        await setDoc(doc(db, "users", ALICE), {nickname: "앨리스", profileImg: ""});
      });
    });

    /** minutesAgo분 전에 studyingTime으로 갱신된 공부 중 표시를 미리 넣는다 */
    async function seedStudying(studyingTime, minutesAgo) {
      await seed(testEnv, async (db) => {
        await setDoc(doc(db, "studying", ALICE), {
          ...studyingUser({studyingTime}), updatedAt: new Date(Date.now() - minutesAgo * MINUTE_MS),
        });
      });
    }

    it("본인 문서만 쓸 수 있고, 로그인하면 누구나 읽을 수 있다", async () => {
      await assertSucceeds(setDoc(aliceStudying(), studyingUser()));
      await assertFails(setDoc(doc(asBob(), "studying", ALICE), studyingUser()));
      await assertSucceeds(getDoc(doc(asBob(), "studying", ALICE)));
      await assertFails(getDoc(doc(asGuest(), "studying", ALICE)));
    });

    it("이미 있는 문서도 set으로 다시 쓸 수 있다 (10분마다 갱신, updatedAt 없는 예전 문서 덮어쓰기)", async () => {
      await seed(testEnv, async (db) => {
        await setDoc(doc(db, "studying", ALICE), {nickname: "앨리스", profileImg: "", tag: "공부", studyingTime: 0});
      });
      await assertSucceeds(setDoc(aliceStudying(), studyingUser({studyingTime: 120000})));
    });

    it("updatedAt이 없거나 서버 시각이 아니면 거부", async () => {
      const {updatedAt, ...withoutUpdatedAt} = studyingUser();
      await assertFails(setDoc(aliceStudying(), withoutUpdatedAt));
      await assertFails(setDoc(aliceStudying(), studyingUser({updatedAt: new Date()})));
    });

    it("예전 앱의 update(studyingTime, tag만)는 updatedAt이 없어 거부", async () => {
      await seed(testEnv, async (db) => {
        await setDoc(doc(db, "studying", ALICE), {nickname: "앨리스", profileImg: "", tag: "공부", studyingTime: 0});
      });
      await assertFails(updateDoc(aliceStudying(), {studyingTime: 60000, tag: "공부"}));
    });

    it("허용하지 않은 필드가 있거나 필드가 빠지면 거부", async () => {
      await assertFails(setDoc(aliceStudying(), studyingUser({extra: true})));
      const {nickname, ...withoutNickname} = studyingUser();
      await assertFails(setDoc(aliceStudying(), withoutNickname));
    });

    it("필드 타입이 맞지 않거나 학습 시간이 음수면 거부", async () => {
      await assertFails(setDoc(aliceStudying(), studyingUser({studyingTime: -1})));
      await assertFails(setDoc(aliceStudying(), studyingUser({studyingTime: "60000"})));
      await assertFails(setDoc(aliceStudying(), studyingUser({tag: 1})));
    });

    it("본인 문서만 지울 수 있다", async () => {
      await seed(testEnv, async (db) => {
        await setDoc(doc(db, "studying", ALICE), {...studyingUser(), updatedAt: new Date()});
      });
      await assertFails(deleteDoc(doc(asBob(), "studying", ALICE)));
      await assertSucceeds(deleteDoc(aliceStudying()));
    });

    // ----- 표시용 필드 검증 (#624) -----

    it("다른 사람 닉네임이나 내 것이 아닌 프로필 이미지로는 쓸 수 없다 (생성·갱신)", async () => {
      await assertFails(setDoc(aliceStudying(), studyingUser({nickname: "밥"})));
      await assertFails(setDoc(aliceStudying(), studyingUser({profileImg: "6"})));
      await seedStudying(60000, 10);
      await assertFails(setDoc(aliceStudying(), studyingUser({nickname: "밥"})));
    });

    it("닉네임을 바꾼 뒤에는 새 닉네임으로 쓸 수 있다", async () => {
      await seed(testEnv, async (db) => {
        await setDoc(doc(db, "users", ALICE), {nickname: "새앨리스", profileImg: "2"});
      });
      await assertFails(setDoc(aliceStudying(), studyingUser()));
      await assertSucceeds(setDoc(aliceStudying(), studyingUser({nickname: "새앨리스", profileImg: "2"})));
    });

    it("새로 만들 때 학습 시간은 24시간까지 허용 (일시정지 후 재개는 누적값으로 다시 만든다)", async () => {
      await assertSucceeds(setDoc(aliceStudying(), studyingUser({studyingTime: MAX_STUDYING_TIME_MS})));
    });

    it("학습 시간이 24시간을 넘으면 거부 (생성·갱신)", async () => {
      await assertFails(setDoc(aliceStudying(), studyingUser({studyingTime: MAX_STUDYING_TIME_MS + 1})));
      await assertFails(setDoc(aliceStudying(), studyingUser({studyingTime: 1000 * HOUR_MS})));
      // 갱신은 흐른 시간이 충분해도 24시간을 넘을 수 없다
      await seedStudying(MAX_STUDYING_TIME_MS - MINUTE_MS, 30);
      await assertFails(setDoc(aliceStudying(), studyingUser({studyingTime: MAX_STUDYING_TIME_MS + 1})));
    });

    it("갱신은 이전 쓰기 뒤 흐른 시간만큼 늘어나면 허용 (10분 주기 갱신)", async () => {
      await seedStudying(HOUR_MS, 10);
      await assertSucceeds(setDoc(aliceStudying(), studyingUser({studyingTime: HOUR_MS + 10 * MINUTE_MS})));
    });

    it("연결이 끊겼다가 다시 연결된 뒤 갱신은 끊긴 동안 흐른 시간까지 허용", async () => {
      await seedStudying(HOUR_MS, 40);
      await assertSucceeds(setDoc(aliceStudying(), studyingUser({studyingTime: HOUR_MS + 40 * MINUTE_MS})));
    });

    it("이전 쓰기가 늦게 반영된 만큼(1분 이내)은 흐른 시간보다 더 늘어나도 허용", async () => {
      await seedStudying(HOUR_MS, 10);
      await assertSucceeds(setDoc(aliceStudying(), studyingUser({studyingTime: HOUR_MS + 10 * MINUTE_MS + 50 * 1000})));
    });

    it("흐른 시간 + 1분보다 많이 늘어나면 거부", async () => {
      await seedStudying(HOUR_MS, 10);
      await assertFails(setDoc(aliceStudying(), studyingUser({studyingTime: HOUR_MS + 12 * MINUTE_MS})));
      await assertFails(setDoc(aliceStudying(), studyingUser({studyingTime: 20 * HOUR_MS})));
    });

    it("시간이 그대로이거나 줄어드는 갱신은 허용 (일시정지 직후, 새 세션이 남은 문서를 덮어씀)", async () => {
      await seedStudying(HOUR_MS, 0);
      await assertSucceeds(setDoc(aliceStudying(), studyingUser({studyingTime: HOUR_MS})));
      await assertSucceeds(setDoc(aliceStudying(), studyingUser({studyingTime: 0})));
    });

    it("updatedAt이 없는 예전 문서를 덮어쓸 때는 24시간 상한만 적용", async () => {
      await seed(testEnv, async (db) => {
        await setDoc(doc(db, "studying", ALICE), {nickname: "앨리스", profileImg: "", tag: "공부", studyingTime: 0});
      });
      await assertSucceeds(setDoc(aliceStudying(), studyingUser({studyingTime: 5 * HOUR_MS})));
      await assertFails(setDoc(aliceStudying(), studyingUser({studyingTime: MAX_STUDYING_TIME_MS + 1})));
    });
  });

  describe("Tags", () => {
    it("로그인하면 읽기만 가능하고 쓰기는 불가", async () => {
      await assertSucceeds(getDoc(doc(asAlice(), "Tags", "tag1")));
      await assertFails(setDoc(doc(asAlice(), "Tags", "tag2"), {name: "새 태그"}));
      await assertFails(getDoc(doc(asGuest(), "Tags", "tag1")));
    });
  });
});
