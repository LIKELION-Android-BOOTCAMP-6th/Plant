// users/{uid}, 하위 pots/logs 규칙 테스트
const {describe, it, before, after, beforeEach} = require("node:test");
const assert = require("node:assert");
const {assertFails, assertSucceeds} = require("@firebase/rules-unit-testing");
const {
  Timestamp, deleteDoc, deleteField, doc, getDoc, runTransaction, serverTimestamp, setDoc, updateDoc,
} = require("firebase/firestore");
const {ALICE, BOB, createTestEnv, deletePotBatch, deleteStudyLogBatch, seed} = require("../helpers");

describe("users", () => {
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
      // 프로필 이미지 변경 테스트가 "0"~"3"을 쓰므로 해금 레벨 3으로 둔다 (해금 레벨 검사는 profileImg.test.js, #602)
      await setDoc(doc(db, "users", ALICE), {nickname: "앨리스", gold: 100, totalStudyTime: 60, unlockedProfileLevel: 3});
      await setDoc(doc(db, "users", ALICE, "pots", "pot1"), {potName: "화분", potTotalStudyingTime: 60});
      await setDoc(doc(db, "users", ALICE, "pots", "pot1", "logs", "log1"), {studyingTime: 60});
    });
  });

  const asAlice = () => testEnv.authenticatedContext(ALICE).firestore();
  const asBob = () => testEnv.authenticatedContext(BOB).firestore();
  const asGuest = () => testEnv.unauthenticatedContext().firestore();

  it("본인 문서는 읽고 쓸 수 있다", async () => {
    await assertSucceeds(getDoc(doc(asAlice(), "users", ALICE)));
    await assertSucceeds(updateDoc(doc(asAlice(), "users", ALICE), {profileImg: "3"}));
  });

  // 닉네임 변경은 nicknames 문서 소유 확인 (#535)
  describe("nickname", () => {
    // totalStudyTime 증가는 학습 기록 저장 batch에서만 허용된다 (#453, studyLogs.test.js)
    // 출석·아이템·gold는 앱이 쓸 수 없다 (#532, rewardLock.test.js)
    it("닉네임 외 프로필 필드 쓰기는 닉네임 검사를 하지 않는다 (세션 토큰, 화분 선택 등)", async () => {
      await assertSucceeds(updateDoc(doc(asAlice(), "users", ALICE), {
        "activeSessionToken": "token",
        "lastSelectedPotId": "pot1",
        "profileImg": "2",
      }));
    });

    it("같은 닉네임을 그대로 다시 쓰는 것은 변경이 아니므로 허용", async () => {
      await assertSucceeds(updateDoc(doc(asAlice(), "users", ALICE), {nickname: "앨리스", profileImg: "2"}));
    });

    it("이미 본인 소유인 닉네임 문서가 있으면 그 닉네임으로 바꿀 수 있다", async () => {
      await seed(testEnv, async (db) => {
        await setDoc(doc(db, "nicknames", "새이름"), {nickname: "새이름", uid: ALICE});
      });
      await assertSucceeds(updateDoc(doc(asAlice(), "users", ALICE), {nickname: "새이름", profileImg: "2"}));
    });

    it("nicknames 문서가 없거나 다른 사람 소유인 닉네임으로는 바꿀 수 없다", async () => {
      await seed(testEnv, async (db) => {
        await setDoc(doc(db, "nicknames", "밥"), {nickname: "밥", uid: BOB});
      });
      await assertFails(updateDoc(doc(asAlice(), "users", ALICE), {nickname: "없는이름"}));
      await assertFails(updateDoc(doc(asAlice(), "users", ALICE), {nickname: "밥"}));
    });

    it("닉네임을 빈 값·경로로 쓸 수 없는 값으로 바꾸거나 필드를 지울 수 없다", async () => {
      await assertFails(updateDoc(doc(asAlice(), "users", ALICE), {nickname: ""}));
      await assertFails(updateDoc(doc(asAlice(), "users", ALICE), {nickname: "a/b"}));
      await assertFails(updateDoc(doc(asAlice(), "users", ALICE), {nickname: deleteField()}));
    });

    it("첫 로그인: nicknames 생성과 users 수정을 한 트랜잭션에서 하면 허용 (completeFirstLogin)", async () => {
      await seed(testEnv, async (db) => {
        await setDoc(doc(db, "users", BOB), {nickname: "", isFirstLogin: true});
      });
      const db = asBob();
      await assertSucceeds(runTransaction(db, async (txn) => {
        const userRef = doc(db, "users", BOB);
        const nicknameRef = doc(db, "nicknames", "밥");
        await txn.get(userRef);
        await txn.get(nicknameRef);
        txn.set(nicknameRef, {nickname: "밥", uid: BOB});
        txn.update(userRef, {nickname: "밥", isFirstLogin: false, consentedAt: serverTimestamp()});
      }));
    });

    it("프로필 변경: 새 nicknames 생성 + 이전 nicknames 삭제 + users 수정을 한 트랜잭션에서 하면 허용 (updateProfile)", async () => {
      await seed(testEnv, async (db) => {
        await setDoc(doc(db, "users", ALICE), {nickname: "앨리스", profileImg: "1", unlockedProfileLevel: 3});
        await setDoc(doc(db, "nicknames", "앨리스"), {nickname: "앨리스", uid: ALICE});
      });
      const db = asAlice();
      await assertSucceeds(runTransaction(db, async (txn) => {
        const userRef = doc(db, "users", ALICE);
        const newNicknameRef = doc(db, "nicknames", "새이름");
        const oldNicknameRef = doc(db, "nicknames", "앨리스");
        await txn.get(userRef);
        await txn.get(newNicknameRef);
        txn.set(newNicknameRef, {nickname: "새이름", uid: ALICE});
        txn.delete(oldNicknameRef);
        txn.update(userRef, {nickname: "새이름", profileImg: "2"});
      }));
    });

    it("프로필 변경: 이전 닉네임 문서가 없어도 트랜잭션은 허용 (데이터 어긋남)", async () => {
      await seed(testEnv, async (db) => {
        await setDoc(doc(db, "users", ALICE), {nickname: "옛이름", profileImg: "1", unlockedProfileLevel: 3});
      });
      const db = asAlice();
      await assertSucceeds(runTransaction(db, async (txn) => {
        const userRef = doc(db, "users", ALICE);
        const newNicknameRef = doc(db, "nicknames", "새이름");
        const oldNicknameRef = doc(db, "nicknames", "옛이름");
        await txn.get(userRef);
        await txn.get(newNicknameRef);
        txn.set(newNicknameRef, {nickname: "새이름", uid: ALICE});
        txn.delete(oldNicknameRef);
        txn.update(userRef, {nickname: "새이름", profileImg: "2"});
      }));
    });

    // #875: nicknames 문서 ID는 중복 확인용 키(영문 대문자만 소문자로). 앱의 UserRemoteDataSourceImpl과 같은 쓰기
    it("첫 로그인: 영문 대문자가 든 닉네임은 키 문서를 만들고 users에는 입력한 표기로 저장 (#875)", async () => {
      await seed(testEnv, async (db) => {
        await setDoc(doc(db, "users", BOB), {nickname: "", isFirstLogin: true});
      });
      const db = asBob();
      await assertSucceeds(runTransaction(db, async (txn) => {
        const userRef = doc(db, "users", BOB);
        const nicknameRef = doc(db, "nicknames", "bob01");
        await txn.get(userRef);
        await txn.get(nicknameRef);
        txn.set(nicknameRef, {nickname: "Bob01", uid: BOB});
        txn.update(userRef, {nickname: "Bob01", isFirstLogin: false, consentedAt: serverTimestamp()});
      }));
    });

    it("프로필 변경: 영문 대소문자만 바꾸면 내 키 문서를 그대로 두고 users만 바꿔도 허용 (#875)", async () => {
      await seed(testEnv, async (db) => {
        await setDoc(doc(db, "users", ALICE), {nickname: "Alice", profileImg: "1", unlockedProfileLevel: 3});
        await setDoc(doc(db, "nicknames", "alice"), {nickname: "Alice", uid: ALICE});
      });
      await assertSucceeds(updateDoc(doc(asAlice(), "users", ALICE), {nickname: "ALICE", profileImg: "2"}));
    });

    it("프로필 변경: 다른 사람이 가진 키와 대소문자만 다른 닉네임으로는 바꿀 수 없다 (#875)", async () => {
      await seed(testEnv, async (db) => {
        await setDoc(doc(db, "nicknames", "bob01"), {nickname: "Bob01", uid: BOB});
      });
      // 키 문서는 이미 있어 만들 수 없고, users만 바꾸면 키 문서 소유자가 달라 거부
      await assertFails(updateDoc(doc(asAlice(), "users", ALICE), {nickname: "BOB01"}));
      const db = asAlice();
      await assertFails(runTransaction(db, async (txn) => {
        const userRef = doc(db, "users", ALICE);
        const nicknameRef = doc(db, "nicknames", "bob01");
        await txn.get(userRef);
        await txn.get(nicknameRef);
        txn.set(nicknameRef, {nickname: "BOB01", uid: ALICE});
        txn.update(userRef, {nickname: "BOB01"});
      }));
    });

    it("프로필 변경: 이전 닉네임의 키 문서를 다른 사람이 가졌으면 지우지 않고 바꾸면 허용 (#875 이전에 겹친 계정)", async () => {
      await seed(testEnv, async (db) => {
        await setDoc(doc(db, "users", ALICE), {nickname: "tester001", profileImg: "1", unlockedProfileLevel: 3});
        await setDoc(doc(db, "nicknames", "tester001"), {nickname: "Tester001", uid: BOB});
      });
      const db = asAlice();
      await assertSucceeds(runTransaction(db, async (txn) => {
        const userRef = doc(db, "users", ALICE);
        const newNicknameRef = doc(db, "nicknames", "새이름");
        const oldNicknameRef = doc(db, "nicknames", "tester001");
        await txn.get(userRef);
        await txn.get(newNicknameRef);
        await txn.get(oldNicknameRef); // 소유자가 BOB이라 지우지 않는다
        txn.set(newNicknameRef, {nickname: "새이름", uid: ALICE});
        txn.update(userRef, {nickname: "새이름", profileImg: "2"});
      }));
      // 지우려 하면 소유자가 아니라 거부된다 (앱이 소유자를 확인하는 이유)
      await assertFails(deleteDoc(doc(asAlice(), "nicknames", "tester001")));
    });

    it("프로필 변경: 같은 닉네임을 다른 사용자가 먼저 등록하면 재시도에서 중복으로 판정", async () => {
      await seed(testEnv, async (db) => {
        await setDoc(doc(db, "users", ALICE), {nickname: "앨리스", profileImg: "1", unlockedProfileLevel: 3});
        await setDoc(doc(db, "nicknames", "앨리스"), {nickname: "앨리스", uid: ALICE});
      });
      const db = asAlice();
      let attempts = 0;
      const result = await runTransaction(db, async (txn) => {
        attempts++;
        const userRef = doc(db, "users", ALICE);
        const newRef = doc(db, "nicknames", "새이름");
        await txn.get(userRef);
        if ((await txn.get(newRef)).exists()) return "taken";
        if (attempts === 1) {
          // 첫 시도 도중 BOB이 먼저 등록한 상황
          await seed(testEnv, async (admin) => {
            await setDoc(doc(admin, "nicknames", "새이름"), {nickname: "새이름", uid: BOB});
          });
        }
        txn.set(newRef, {nickname: "새이름", uid: ALICE});
        txn.delete(doc(db, "nicknames", "앨리스"));
        txn.update(userRef, {nickname: "새이름", profileImg: "2"});
        return "updated";
      });
      assert.strictEqual(result, "taken");
      assert.strictEqual(attempts, 2);
    });

    it("첫 로그인: 같은 쓰기에 nicknames 생성이 없으면 거부", async () => {
      await seed(testEnv, async (db) => {
        await setDoc(doc(db, "users", BOB), {nickname: "", isFirstLogin: true});
      });
      await assertFails(updateDoc(doc(asBob(), "users", BOB), {nickname: "밥", isFirstLogin: false, consentedAt: serverTimestamp()}));
    });

    it("빈 닉네임으로 문서를 만들 수 있다 (createUser)", async () => {
      await assertSucceeds(setDoc(doc(asBob(), "users", BOB), {nickname: "", profileImg: "", isFirstLogin: true}));
    });

    it("본인이 선점한 닉네임으로는 문서를 만들 수 있다", async () => {
      await seed(testEnv, async (db) => {
        await setDoc(doc(db, "nicknames", "밥"), {nickname: "밥", uid: BOB});
      });
      await assertSucceeds(setDoc(doc(asBob(), "users", BOB), {nickname: "밥", isFirstLogin: true}));
    });

    it("문서가 없을 때 다른 사람 닉네임으로 만들 수 없다", async () => {
      await seed(testEnv, async (db) => {
        await setDoc(doc(db, "nicknames", "밥"), {nickname: "밥", uid: BOB});
        await deleteDoc(doc(db, "users", ALICE));
      });
      await assertFails(setDoc(doc(asAlice(), "users", ALICE), {nickname: "밥", isFirstLogin: true}));
    });
  });

  // 첫 로그인 필수 동의 (#661): 만 14세 이상·이용약관·개인정보처리방침에 동의해야 앱이 completeFirstLogin을 호출하고,
  // 그 트랜잭션에서 isFirstLogin을 false로 바꾸며 consentedAt에 서버 시각을 쓴다
  describe("첫 로그인 필수 동의 (consentedAt)", () => {
    beforeEach(async () => {
      await seed(testEnv, async (db) => {
        await setDoc(doc(db, "users", BOB), {nickname: "", profileImg: "", isFirstLogin: true});
      });
    });

    const bobRef = () => doc(asBob(), "users", BOB);

    // 앱의 completeFirstLogin과 같은 트랜잭션. userFields로 users에 쓰는 값을 바꾼다
    function completeFirstLoginTxn(userFields) {
      const db = asBob();
      return runTransaction(db, async (txn) => {
        const userRef = doc(db, "users", BOB);
        const nicknameRef = doc(db, "nicknames", "밥");
        await txn.get(userRef);
        await txn.get(nicknameRef);
        txn.set(nicknameRef, {nickname: "밥", uid: BOB});
        txn.update(userRef, {nickname: "밥", ...userFields});
      });
    }

    async function readBob() {
      let data;
      await testEnv.withSecurityRulesDisabled(async (context) => {
        data = (await getDoc(doc(context.firestore(), "users", BOB))).data();
      });
      return data;
    }

    it("동의 시각(서버 시각)과 함께 첫 로그인을 완료하면 허용하고 consentedAt이 저장된다", async () => {
      await assertSucceeds(completeFirstLoginTxn({isFirstLogin: false, consentedAt: serverTimestamp()}));
      const bob = await readBob();
      assert.strictEqual(bob.isFirstLogin, false);
      assert.ok(bob.consentedAt instanceof Timestamp);
    });

    it("consentedAt 없이 첫 로그인을 완료할 수 없다", async () => {
      await assertFails(completeFirstLoginTxn({isFirstLogin: false}));
    });

    it("consentedAt이 서버 시각이 아니면(기기 시각·다른 타입) 거부", async () => {
      await assertFails(completeFirstLoginTxn({isFirstLogin: false, consentedAt: Timestamp.now()}));
      await assertFails(completeFirstLoginTxn({isFirstLogin: false, consentedAt: true}));
    });

    it("첫 로그인 완료 없이 consentedAt만 쓸 수 없다", async () => {
      await assertFails(updateDoc(bobRef(), {consentedAt: serverTimestamp()}));
    });

    it("첫 로그인 완료 뒤에는 consentedAt을 바꾸거나 지울 수 없다", async () => {
      await assertSucceeds(completeFirstLoginTxn({isFirstLogin: false, consentedAt: serverTimestamp()}));
      await assertFails(updateDoc(bobRef(), {consentedAt: serverTimestamp()}));
      await assertFails(updateDoc(bobRef(), {consentedAt: deleteField()}));
      // 다른 프로필 필드 쓰기는 그대로 허용
      await assertSucceeds(updateDoc(bobRef(), {activeSessionToken: "token"}));
    });

    it("첫 로그인 완료 뒤 isFirstLogin을 되돌리거나 지울 수 없다 (다시 동의 시각을 쓰는 우회 차단)", async () => {
      await assertSucceeds(completeFirstLoginTxn({isFirstLogin: false, consentedAt: serverTimestamp()}));
      await assertFails(updateDoc(bobRef(), {isFirstLogin: true}));
      await assertFails(updateDoc(bobRef(), {isFirstLogin: deleteField()}));
    });

    it("첫 로그인 전에도 isFirstLogin을 지워 완료 상태처럼 만들 수 없다", async () => {
      await assertFails(updateDoc(bobRef(), {isFirstLogin: deleteField()}));
      await assertFails(updateDoc(bobRef(), {isFirstLogin: deleteField(), consentedAt: serverTimestamp()}));
    });

    it("문서 생성은 isFirstLogin = true로만 할 수 있다 (완료 상태로 만들어 동의를 건너뛰는 것 차단)", async () => {
      await testEnv.withSecurityRulesDisabled(async (context) => {
        await deleteDoc(doc(context.firestore(), "users", BOB));
      });
      await assertFails(setDoc(bobRef(), {nickname: "", isFirstLogin: false}));
      await assertFails(setDoc(bobRef(), {nickname: ""}));
      await assertFails(setDoc(bobRef(), {nickname: "", isFirstLogin: true, consentedAt: serverTimestamp()}));
      await assertSucceeds(setDoc(bobRef(), {nickname: "", isFirstLogin: true}));
    });
  });

  // 회원탈퇴는 deleteAccount 함수(Admin SDK)가 처리하므로 앱에서 users 문서를 지울 수 없다 (#457)
  it("본인 문서도 삭제할 수 없다", async () => {
    await assertFails(deleteDoc(doc(asAlice(), "users", ALICE)));
  });

  // 화분·기록은 학습 시간 차감과 같은 batch로만 지울 수 있다 (차감량 검증은 potCompleteDelete.test.js, #455)
  it("본인 화분·기록은 학습 시간 차감 batch로 삭제할 수 있다", async () => {
    await assertFails(deleteDoc(doc(asAlice(), "users", ALICE, "pots", "pot1", "logs", "log1")));
    await assertSucceeds(deleteStudyLogBatch(asAlice(), {logId: "log1", time: 60}));
    await assertFails(deleteDoc(doc(asAlice(), "users", ALICE, "pots", "pot1")));
    await assertSucceeds(deletePotBatch(asAlice(), {time: 0}));
  });

  it("다른 사람 문서는 읽을 수도 쓸 수도 없다", async () => {
    await assertFails(getDoc(doc(asBob(), "users", ALICE)));
    await assertFails(updateDoc(doc(asBob(), "users", ALICE), {nickname: "해킹"}));
  });

  it("로그인하지 않으면 읽을 수 없다", async () => {
    await assertFails(getDoc(doc(asGuest(), "users", ALICE)));
  });

  // 기록 생성·화분 학습 시간 검증은 studyLogs.test.js (#453)
  it("pots·logs는 본인만 읽고 쓸 수 있다", async () => {
    await assertSucceeds(getDoc(doc(asAlice(), "users", ALICE, "pots", "pot1")));
    await assertSucceeds(getDoc(doc(asAlice(), "users", ALICE, "pots", "pot1", "logs", "log1")));
    await assertSucceeds(setDoc(doc(asAlice(), "users", ALICE, "pots", "pot2"), {name: "새 화분", potTotalStudyingTime: 0}));
    await assertSucceeds(updateDoc(doc(asAlice(), "users", ALICE, "pots", "pot1"), {name: "이름 변경"}));
    await assertFails(getDoc(doc(asBob(), "users", ALICE, "pots", "pot1")));
    await assertFails(getDoc(doc(asBob(), "users", ALICE, "pots", "pot1", "logs", "log1")));
    await assertFails(setDoc(doc(asBob(), "users", ALICE, "pots", "pot3"), {name: "남의 화분", potTotalStudyingTime: 0}));
    await assertFails(updateDoc(doc(asBob(), "users", ALICE, "pots", "pot1"), {name: "해킹"}));
  });

  // 본인 문서도 프로필 필드 외에는 직접 쓸 수 없다 (#532). 잠근 필드 전체는 rewardLock.test.js
  it("본인도 gold를 임의 값으로 바꿀 수 없다", async () => {
    await assertFails(updateDoc(doc(asAlice(), "users", ALICE), {gold: 999999}));
  });
});
