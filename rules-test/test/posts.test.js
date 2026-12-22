// posts/{postId}, 하위 comments 규칙 테스트
const {describe, it, before, after, beforeEach} = require("node:test");
const assert = require("node:assert");
const {assertFails, assertSucceeds} = require("@firebase/rules-unit-testing");
const {
  arrayUnion, collection, collectionGroup, deleteDoc, doc, getDoc, getDocs, increment, query, runTransaction, serverTimestamp, setDoc, updateDoc, where, writeBatch,
} = require("firebase/firestore");
const {ALICE, BOB, createTestEnv, seed} = require("../helpers");

// 테스트 사용자의 users 문서 프로필 (#624) — 게시글·댓글의 작성자 닉네임·프로필 이미지는 이 값과 같아야 한다
// 밥은 예전 형식 이미지("lv.2")로 둔다: 규칙은 형식이 아니라 users 문서 값과 같은지만 본다
const PROFILES = {
  [ALICE]: {nickname: "앨리스", profileImg: "1"},
  [BOB]: {nickname: "밥", profileImg: "lv.2"},
};

// 앱이 새 게시글을 만들 때 보내는 초기값 (CreatePostUseCase → PostDto, createdAt은 @ServerTimestamp)
function newPost(authorId, overrides = {}) {
  return {
    author: {id: authorId, ...PROFILES[authorId]},
    title: "제목",
    content: "내용",
    createdAt: serverTimestamp(),
    likeCount: 0,
    commentCount: 0,
    bookmarkCount: 0,
    reportCount: 0,
    isHidden: false,
    likedBy: [],
    bookmarkedBy: [],
    ...overrides,
  };
}

// 앱이 새 댓글을 만들 때 보내는 값 (AddCommentUseCase → CommentDto, createdAt은 @ServerTimestamp)
function newComment(uid, overrides = {}) {
  return {
    user: {uid, ...PROFILES[uid]},
    content: "안녕",
    activityId: "",
    createdAt: serverTimestamp(),
    reportCount: 0,
    isHidden: false,
    ...overrides,
  };
}

describe("posts", () => {
  let testEnv;
  before(async () => {
    testEnv = await createTestEnv();
  });
  after(async () => {
    await testEnv.cleanup();
  });
  beforeEach(async () => {
    await testEnv.clearFirestore();
    // 앨리스가 쓴 게시글 + 밥이 그 게시글에 단 댓글
    await seed(testEnv, async (db) => {
      await setDoc(doc(db, "users", ALICE), PROFILES[ALICE]);
      await setDoc(doc(db, "users", BOB), PROFILES[BOB]);
      await setDoc(doc(db, "posts", "post1"), newPost(ALICE));
      await setDoc(doc(db, "posts", "post1", "comments", "c1"), {
        user: {uid: BOB}, content: "댓글", reportCount: 0, isHidden: false,
      });
    });
  });

  const asAlice = () => testEnv.authenticatedContext(ALICE).firestore();
  const asBob = () => testEnv.authenticatedContext(BOB).firestore();
  const asGuest = () => testEnv.unauthenticatedContext().firestore();

  describe("게시글", () => {
    it("로그인하면 읽을 수 있고, 비로그인은 읽을 수 없다", async () => {
      await assertSucceeds(getDoc(doc(asBob(), "posts", "post1")));
      await assertFails(getDoc(doc(asGuest(), "posts", "post1")));
    });

    it("초기값으로 본인 명의 게시글을 만들 수 있다", async () => {
      await assertSucceeds(setDoc(doc(asBob(), "posts", "post2"), newPost(BOB)));
    });

    it("다른 사람 명의나 조작된 초기값으로는 만들 수 없다", async () => {
      await assertFails(setDoc(doc(asBob(), "posts", "post2"), newPost(ALICE)));
      await assertFails(setDoc(doc(asBob(), "posts", "post2"), newPost(BOB, {likeCount: 100})));
      await assertFails(setDoc(doc(asBob(), "posts", "post2"), newPost(BOB, {isHidden: true})));
    });

    it("작성자만 본문을 수정·삭제할 수 있다", async () => {
      await assertSucceeds(updateDoc(doc(asAlice(), "posts", "post1"), {title: "수정"}));
      await assertFails(updateDoc(doc(asBob(), "posts", "post1"), {title: "남의 글 수정"}));
      await assertFails(deleteDoc(doc(asBob(), "posts", "post1")));
      await assertSucceeds(deleteDoc(doc(asAlice(), "posts", "post1")));
    });

    // 앱의 게시글 삭제(CommunityRemoteDataSourceImpl.deletePost)는 조회한 댓글과 게시글을 batch 하나로 지운다 (#983)
    // 예전 Firestore의 쓰기 한도(500건)는 없어졌지만, 규칙의 문서 조회 한도(batch 하나에 20번)는 남아 있다.
    // 댓글 삭제 규칙은 모두 같은 게시글을 조회해 한도에 걸리지 않는다. 댓글이나 댓글 작성자마다 다른 문서를 조회하게 바꾸면 이 테스트가 실패한다
    // 게시글까지 세면 쓰기는 댓글 수 + 1건: 댓글 499개 = 500건, 500개 = 501건
    for (const commentCount of [0, 499, 500]) {
      it(`작성자는 댓글이 ${commentCount}개인 게시글을 댓글까지 한 batch로 지울 수 있다`, async () => {
        await seed(testEnv, async (db) => {
          const batch = writeBatch(db);
          batch.set(doc(db, "posts", "many"), newPost(ALICE));
          for (let i = 0; i < commentCount; i++) {
            // 작성자 본인 댓글과 남의 댓글을 섞는다 (규칙에서 통과하는 조건이 다르다)
            // 남의 댓글은 작성자를 모두 다르게 둔다 (작성자 문서를 조회하는 규칙으로 바뀌어도 한도에 걸리게)
            batch.set(doc(db, "posts", "many", "comments", `c${i}`), newComment(i % 5 === 0 ? ALICE : `user${i}`));
          }
          await batch.commit();
        });
        const db = asAlice();
        const commentsRef = collection(db, "posts", "many", "comments");
        const comments = await getDocs(commentsRef);
        assert.strictEqual(comments.size, commentCount);

        const batch = writeBatch(db);
        comments.docs.forEach((comment) => batch.delete(comment.ref));
        batch.delete(doc(db, "posts", "many"));
        await assertSucceeds(batch.commit());

        assert.strictEqual((await getDocs(commentsRef)).size, 0);
        assert.strictEqual((await getDoc(doc(db, "posts", "many"))).exists(), false);
      });
    }

    it("작성자도 본문 외 필드(likeCount 등)는 직접 바꿀 수 없다", async () => {
      await assertFails(updateDoc(doc(asAlice(), "posts", "post1"), {title: "수정", likeCount: 50}));
    });

    // 앱의 공유 글 수정은 title·content·updatedAt만 보낸다 (CommunityRemoteDataSourceImpl.updatePost, #729)
    it("공유 글 작성자는 제목·추가 내용을 수정할 수 있다 (내용 변경, 지움, null)", async () => {
      await seed(testEnv, async (db) => {
        await setDoc(doc(db, "posts", "shared1"), newPost(ALICE, {
          isShared: true, content: "추가 내용", studyLogs: [{title: "기록"}],
        }));
      });
      const ref = doc(asAlice(), "posts", "shared1");
      await assertSucceeds(updateDoc(ref, {title: "수정", content: "바꾼 내용", updatedAt: new Date()}));
      await assertSucceeds(updateDoc(ref, {title: "수정", content: "", updatedAt: new Date()}));
      await assertSucceeds(updateDoc(ref, {title: "수정", content: null, updatedAt: new Date()}));
    });

    it("공유 글도 다른 사람은 수정할 수 없고, 작성자도 학습 기록은 바꿀 수 없다", async () => {
      await seed(testEnv, async (db) => {
        await setDoc(doc(db, "posts", "shared1"), newPost(ALICE, {
          isShared: true, content: "추가 내용", studyLogs: [{title: "기록"}],
        }));
      });
      await assertFails(updateDoc(doc(asBob(), "posts", "shared1"),
        {title: "남의 글 수정", content: "바꾼 내용", updatedAt: new Date()}));
      await assertFails(updateDoc(doc(asAlice(), "posts", "shared1"),
        {title: "수정", content: "바꾼 내용", studyLogs: [], updatedAt: new Date()}));
    });
  });

  describe("좋아요", () => {
    it("다른 사람 글에 본인 uid 추가 + 1 증가는 허용", async () => {
      await assertSucceeds(updateDoc(doc(asBob(), "posts", "post1"), {
        likedBy: arrayUnion(BOB), likeCount: increment(1),
      }));
    });

    it("카운트를 1보다 크게 올리거나 남의 uid를 넣으면 거부", async () => {
      await assertFails(updateDoc(doc(asBob(), "posts", "post1"), {
        likedBy: arrayUnion(BOB), likeCount: increment(2),
      }));
      await assertFails(updateDoc(doc(asBob(), "posts", "post1"), {
        likedBy: arrayUnion("someone"), likeCount: increment(1),
      }));
    });

    it("본인 게시글에는 좋아요를 누를 수 없다", async () => {
      await assertFails(updateDoc(doc(asAlice(), "posts", "post1"), {
        likedBy: arrayUnion(ALICE), likeCount: increment(1),
      }));
    });
  });

  describe("신고", () => {
    function reportDoc(reporterId, targetId) {
      return {
        targetType: "post", targetId, parentPostId: targetId, reporterId,
        reason: "spam", detail: "", createdAt: serverTimestamp(), status: "pending",
      };
    }

    it("신고 문서 생성과 함께 reportCount +1은 허용 (batch)", async () => {
      const db = asBob();
      const batch = writeBatch(db);
      batch.set(doc(db, "reports", `${BOB}_post1`), reportDoc(BOB, "post1"));
      batch.update(doc(db, "posts", "post1"), {reportCount: increment(1)});
      await assertSucceeds(batch.commit());
    });

    it("권리 침해(copyright) 사유와 상세 내용으로 신고할 수 있다 (#638)", async () => {
      const db = asBob();
      const batch = writeBatch(db);
      batch.set(doc(db, "reports", `${BOB}_post1`), {
        ...reportDoc(BOB, "post1"), reason: "copyright", detail: "https://example.com/original",
      });
      batch.update(doc(db, "posts", "post1"), {reportCount: increment(1)});
      await assertSucceeds(batch.commit());
    });

    it("신고 문서 없이 reportCount만 올리면 거부", async () => {
      await assertFails(updateDoc(doc(asBob(), "posts", "post1"), {reportCount: increment(1)}));
    });

    it("신고 문서 ID는 {신고자uid}_{대상id} 형식이어야 한다", async () => {
      await assertFails(setDoc(doc(asBob(), "reports", "random-id"), reportDoc(BOB, "post1")));
    });

    // 입력값 검사 (#634) — 앱 기준: ReportReason.firestoreKey, 상세 200자(limitLength, String.length = UTF-16 단위)
    const bobReport = () => doc(asBob(), "reports", `${BOB}_post1`);

    it("앱의 신고 사유 값은 모두 허용", async () => {
      for (const reason of ["abuse", "spam", "inappropriate", "copyright", "other"]) {
        await testEnv.clearFirestore();
        await assertSucceeds(setDoc(bobReport(), {...reportDoc(BOB, "post1"), reason}));
      }
    });

    it("앱 목록에 없는 사유이거나 사유가 없으면 거부", async () => {
      await assertFails(setDoc(bobReport(), {...reportDoc(BOB, "post1"), reason: "아무 값"}));
      await assertFails(setDoc(bobReport(), {...reportDoc(BOB, "post1"), reason: 1}));
      const {reason, ...withoutReason} = reportDoc(BOB, "post1");
      await assertFails(setDoc(bobReport(), withoutReason));
    });

    it("상세 내용은 없거나(null, 키 생략) 200자 이하면 허용", async () => {
      await assertSucceeds(setDoc(bobReport(), {...reportDoc(BOB, "post1"), detail: null}));
      await testEnv.clearFirestore();
      const {detail, ...withoutDetail} = reportDoc(BOB, "post1");
      await assertSucceeds(setDoc(bobReport(), withoutDetail));
      await testEnv.clearFirestore();
      await assertSucceeds(setDoc(bobReport(), {...reportDoc(BOB, "post1"), reason: "other", detail: "가".repeat(200)}));
      await testEnv.clearFirestore();
      // 🌱(U+1F331)는 UTF-16 2자: 100개 = 200
      await assertSucceeds(setDoc(bobReport(), {...reportDoc(BOB, "post1"), reason: "other", detail: "🌱".repeat(100)}));
    });

    it("상세 내용이 200자를 넘거나 문자열이 아니면 거부", async () => {
      await assertFails(setDoc(bobReport(), {...reportDoc(BOB, "post1"), reason: "other", detail: "가".repeat(201)}));
      await assertFails(setDoc(bobReport(), {...reportDoc(BOB, "post1"), reason: "other", detail: "가".repeat(199) + "🌱"}));
      await assertFails(setDoc(bobReport(), {...reportDoc(BOB, "post1"), reason: "other", detail: 1}));
      await assertFails(setDoc(bobReport(), {...reportDoc(BOB, "post1"), reason: "other", detail: ["상세"]}));
    });

    it("다른 사람의 신고 문서는 읽을 수 없다", async () => {
      await seed(testEnv, async (db) => {
        await setDoc(doc(db, "reports", `${BOB}_post1`), {...reportDoc(BOB, "post1"), createdAt: new Date()});
      });
      await assertSucceeds(getDoc(doc(asBob(), "reports", `${BOB}_post1`)));
      await assertFails(getDoc(doc(asAlice(), "reports", `${BOB}_post1`)));
    });
  });

  // 숨긴 글의 원래 내용은 함수가 moderation으로 옮기고 공개 문서는 비운다
  describe("숨긴 게시글·댓글 (#635)", () => {
    beforeEach(async () => {
      await seed(testEnv, async (db) => {
        await updateDoc(doc(db, "posts", "post1"), {title: "", content: "", isHidden: true});
        await updateDoc(doc(db, "posts", "post1", "comments", "c1"), {content: "", isHidden: true});
        await setDoc(doc(db, "moderation", "post1"), {original: {title: "제목"}, authorId: ALICE});
        await setDoc(doc(db, "moderation", "post1", "hiddenComments", "c1"), {original: {content: "댓글"}, authorId: BOB});
      });
    });

    const hiddenComments = (db) => collection(db, "moderation", "post1", "hiddenComments");

    it("보관한 원래 내용은 그 글·댓글의 작성자 본인만 읽는다", async () => {
      // 앨리스 = 게시글 작성자, 밥 = 댓글 작성자. 게시글 작성자도 남의 숨긴 댓글은 읽지 못한다
      await assertSucceeds(getDoc(doc(asAlice(), "moderation", "post1")));
      await assertSucceeds(getDoc(doc(hiddenComments(asBob()), "c1")));
      for (const db of [asBob(), asGuest()]) {
        await assertFails(getDoc(doc(db, "moderation", "post1")));
      }
      for (const db of [asAlice(), asGuest()]) {
        await assertFails(getDoc(doc(hiddenComments(db), "c1")));
      }
    });

    it("숨긴 댓글 목록은 내 uid 조건으로만 조회할 수 있다", async () => {
      const mine = await assertSucceeds(getDocs(query(hiddenComments(asBob()), where("authorId", "==", BOB))));
      assert.strictEqual(mine.size, 1);
      await assertFails(getDocs(hiddenComments(asBob())));
      await assertFails(getDocs(query(hiddenComments(asAlice()), where("authorId", "==", BOB))));
    });

    it("작성자 정보가 없거나 익명화된 보관 문서는 아무도 읽지 못한다", async () => {
      await seed(testEnv, async (db) => {
        await setDoc(doc(hiddenComments(db), "c2"), {original: {content: "댓글"}, authorId: ""});
        await setDoc(doc(hiddenComments(db), "c3"), {original: {content: "댓글"}});
      });
      for (const db of [asAlice(), asBob(), asGuest()]) {
        await assertFails(getDoc(doc(hiddenComments(db), "c2")));
        await assertFails(getDoc(doc(hiddenComments(db), "c3")));
      }
    });

    it("보관한 원래 내용은 작성자도 쓸 수 없고, 컬렉션 전체 조회도 막힌다", async () => {
      for (const db of [asAlice(), asBob(), asGuest()]) {
        await assertFails(getDocs(collection(db, "moderation")));
        await assertFails(getDocs(collectionGroup(db, "hiddenComments")));
        await assertFails(updateDoc(doc(hiddenComments(db), "c1"), {original: {}}));
        await assertFails(setDoc(doc(db, "moderation", "post1"), {original: {}}));
        await assertFails(deleteDoc(doc(db, "moderation", "post1")));
      }
    });

    it("공개 문서는 숨김 표시를 위해 계속 읽을 수 있다", async () => {
      await assertSucceeds(getDoc(doc(asBob(), "posts", "post1")));
      await assertSucceeds(getDocs(collection(asBob(), "posts", "post1", "comments")));
    });

    it("작성자도 숨긴 글·댓글의 내용을 고치거나 숨김을 풀 수 없다", async () => {
      await assertFails(updateDoc(doc(asAlice(), "posts", "post1"), {title: "다시", content: "씀"}));
      await assertFails(updateDoc(doc(asAlice(), "posts", "post1"), {isHidden: false}));
      await assertFails(updateDoc(doc(asBob(), "posts", "post1", "comments", "c1"), {content: "다시 씀"}));
    });

    it("작성자는 숨긴 글·댓글을 지울 수 있다", async () => {
      await assertSucceeds(deleteDoc(doc(asBob(), "posts", "post1", "comments", "c1")));
      await assertSucceeds(deleteDoc(doc(asAlice(), "posts", "post1")));
    });

    it("숨긴 글·댓글을 지운 뒤 보관 문서가 남아 있는 동안은 같은 ID로 다시 만들 수 없다", async () => {
      const post = doc(asAlice(), "posts", "post1");
      const comment = doc(asBob(), "posts", "post1", "comments", "c1");
      await assertSucceeds(deleteDoc(comment));
      await assertFails(setDoc(comment, newComment(BOB)));
      await seed(testEnv, (db) => deleteDoc(doc(hiddenComments(db), "c1")));
      await assertSucceeds(setDoc(comment, newComment(BOB)));

      await assertSucceeds(deleteDoc(post));
      await assertFails(setDoc(post, newPost(ALICE)));
      await seed(testEnv, (db) => deleteDoc(doc(db, "moderation", "post1")));
      await assertSucceeds(setDoc(post, newPost(ALICE)));
    });
  });

  it("문서 ID가 128자를 넘는 게시글·댓글은 만들 수 없다 (#635)", async () => {
    // 너무 긴 ID는 함수가 신고를 조회하지 못해 숨길 수 없다
    for (const [path, data] of [
      [["posts"], newPost(ALICE)],
      [["posts", "post1", "comments"], newComment(ALICE)],
    ]) {
      await assertSucceeds(setDoc(doc(asAlice(), ...path, "가".repeat(128)), data));
      await assertFails(setDoc(doc(asAlice(), ...path, "a".repeat(129)), data));
    }
  });

  describe("댓글", () => {
    it("본인 명의 댓글은 만들 수 있고, 다른 사람 명의는 거부", async () => {
      await assertSucceeds(setDoc(doc(asAlice(), "posts", "post1", "comments", "c2"), newComment(ALICE)));
      await assertFails(setDoc(doc(asAlice(), "posts", "post1", "comments", "c3"), newComment(BOB)));
    });

    it("댓글 작성자는 내용만 수정할 수 있다", async () => {
      await assertSucceeds(updateDoc(doc(asBob(), "posts", "post1", "comments", "c1"), {content: "수정"}));
      await assertFails(updateDoc(doc(asBob(), "posts", "post1", "comments", "c1"), {isHidden: true}));
      await assertFails(updateDoc(doc(asAlice(), "posts", "post1", "comments", "c1"), {content: "남의 댓글 수정"}));
    });

    // 회원탈퇴 시 익명화는 deleteAccount 함수(Admin SDK)가 처리한다 → 앱 예외 제거 (#457, #431)
    it("댓글 작성자도 익명화 형태(content + user)로는 수정할 수 없다", async () => {
      await assertFails(updateDoc(doc(asBob(), "posts", "post1", "comments", "c1"), {
        content: "- 삭제된 댓글입니다. -",
        user: {uid: "", nickname: "(알 수 없음)", profileImg: ""},
      }));
      await assertFails(updateDoc(doc(asBob(), "posts", "post1", "comments", "c1"), {
        user: {uid: ALICE},
      }));
    });

    it("댓글 작성자는 본인 댓글을 삭제할 수 있다", async () => {
      await assertSucceeds(deleteDoc(doc(asBob(), "posts", "post1", "comments", "c1")));
    });

    // 게시글 삭제(deletePost) 시 남의 댓글까지 지우는 데 필요 (#457에서도 유지)
    it("게시글 작성자는 남의 댓글을 삭제할 수 있다", async () => {
      await assertSucceeds(deleteDoc(doc(asAlice(), "posts", "post1", "comments", "c1")));
    });

    it("제3자는 댓글을 삭제할 수 없다", async () => {
      const carol = testEnv.authenticatedContext("carol").firestore();
      await assertFails(deleteDoc(doc(carol, "posts", "post1", "comments", "c1")));
    });

    // 앱이 실제로 보내는 쓰기(CommunityRemoteDataSourceImpl)가 새 규칙에서 막히지 않는지 (#528)
    // activity 규칙 테스트는 activities.test.js (#625). id는 @DocumentId라 저장되지 않는다
    function commentActivity(uid, commentId) {
      return {
        uid, type: "댓글", title: "제목", targetId: "post1",
        comment: "안녕", commentId, createAt: serverTimestamp(),
      };
    }

    it("앱의 댓글 작성 batch(댓글 + activity, commentCount 없음)는 허용", async () => {
      const db = asBob();
      const batch = writeBatch(db);
      batch.set(doc(db, "posts", "post1", "comments", "c2"), newComment(BOB, {activityId: "a2", commentId: "c2"}));
      batch.set(doc(db, "activities", "a2"), commentActivity(BOB, "c2"));
      await assertSucceeds(batch.commit());
    });

    it("앱의 댓글 삭제 트랜잭션(댓글 + activity 삭제, commentCount 없음)은 허용", async () => {
      await seed(testEnv, async (db) => {
        await setDoc(doc(db, "activities", "a1"), {...commentActivity(BOB, "c1"), createAt: new Date()});
      });
      const db = asBob();
      await assertSucceeds(runTransaction(db, async (txn) => {
        const commentRef = doc(db, "posts", "post1", "comments", "c1");
        const snapshot = await txn.get(commentRef);
        if (!snapshot.exists()) throw new Error("댓글이 없음");
        txn.delete(commentRef);
        txn.delete(doc(db, "activities", "a1"));
      }));
    });

    it("삭제된(없는) 게시글에는 댓글을 만들 수 없다", async () => {
      await assertFails(setDoc(doc(asBob(), "posts", "no-post", "comments", "c2"), newComment(BOB)));
    });

    // commentCount는 댓글 생성·삭제 트리거(Admin SDK)만 쓴다 (#528)
    it("commentCount는 누구도 직접 바꿀 수 없다 (+1/-1, 작성자 포함)", async () => {
      await assertFails(updateDoc(doc(asBob(), "posts", "post1"), {commentCount: increment(1)}));
      await assertFails(updateDoc(doc(asBob(), "posts", "post1"), {commentCount: increment(-1)}));
      await assertFails(updateDoc(doc(asAlice(), "posts", "post1"), {commentCount: increment(1)}));
    });

    it("댓글 작성 batch에 commentCount +1을 함께 넣으면 거부 (예전 앱 방식)", async () => {
      const db = asBob();
      const batch = writeBatch(db);
      batch.set(doc(db, "posts", "post1", "comments", "c2"), newComment(BOB));
      batch.update(doc(db, "posts", "post1"), {commentCount: increment(1)});
      await assertFails(batch.commit());
    });
  });

  // 표시용 필드 검증 (#624): 작성자 닉네임·프로필 이미지, 작성 시각, 길이
  describe("게시글 표시용 필드 (#624)", () => {
    const bobPost = () => doc(asBob(), "posts", "post2");
    const anHourAgo = () => new Date(Date.now() - 60 * 60 * 1000);
    const anHourLater = () => new Date(Date.now() + 60 * 60 * 1000);

    it("다른 사람 닉네임이나 내 것이 아닌 프로필 이미지로는 만들 수 없다", async () => {
      await assertFails(setDoc(bobPost(), newPost(BOB, {author: {id: BOB, nickname: "앨리스", profileImg: "lv.2"}})));
      await assertFails(setDoc(bobPost(), newPost(BOB, {author: {id: BOB, nickname: "밥", profileImg: "6"}})));
      await assertFails(setDoc(bobPost(), newPost(BOB, {author: {id: BOB, nickname: "운영자", profileImg: "lv.2"}})));
    });

    it("작성자 닉네임·프로필 이미지가 빠지면 거부", async () => {
      await assertFails(setDoc(bobPost(), newPost(BOB, {author: {id: BOB, profileImg: "lv.2"}})));
      await assertFails(setDoc(bobPost(), newPost(BOB, {author: {id: BOB, nickname: "밥"}})));
    });

    it("닉네임을 바꾼 뒤에는 새 닉네임으로만 쓸 수 있다", async () => {
      await seed(testEnv, async (db) => {
        await updateDoc(doc(db, "users", BOB), {nickname: "새밥"});
      });
      await assertFails(setDoc(bobPost(), newPost(BOB)));
      await assertSucceeds(setDoc(bobPost(), newPost(BOB, {author: {id: BOB, nickname: "새밥", profileImg: "lv.2"}})));
    });

    it("users 문서에 프로필 이미지 필드가 없으면 빈 값('')으로 본다 (앱 UserDto 기본값)", async () => {
      await seed(testEnv, async (db) => {
        await setDoc(doc(db, "users", BOB), {nickname: "밥"});
      });
      await assertSucceeds(setDoc(bobPost(), newPost(BOB, {author: {id: BOB, nickname: "밥", profileImg: ""}})));
    });

    it("users 문서가 없으면 거부", async () => {
      const carol = testEnv.authenticatedContext("carol").firestore();
      await assertFails(setDoc(doc(carol, "posts", "post3"), newPost("carol", {author: {id: "carol", nickname: "", profileImg: ""}})));
    });

    it("작성 시각은 서버 시각만 허용 (없음, 과거, 미래 거부)", async () => {
      const {createdAt, ...withoutCreatedAt} = newPost(BOB);
      await assertFails(setDoc(bobPost(), withoutCreatedAt));
      await assertFails(setDoc(bobPost(), newPost(BOB, {createdAt: anHourAgo()})));
      await assertFails(setDoc(bobPost(), newPost(BOB, {createdAt: anHourLater()})));
      await assertFails(setDoc(bobPost(), newPost(BOB, {createdAt: new Date()})));
    });

    it("제목 50자·본문 1000자까지 허용 (UTF-16 단위)", async () => {
      await assertSucceeds(setDoc(bobPost(), newPost(BOB, {title: "가".repeat(50), content: "가".repeat(1000)})));
      await testEnv.clearFirestore();
      await seed(testEnv, async (db) => {
        await setDoc(doc(db, "users", BOB), PROFILES[BOB]);
      });
      // 🌱(U+1F331)는 UTF-16 2자: 25개 = 50, 500개 = 1000
      await assertSucceeds(setDoc(bobPost(), newPost(BOB, {title: "🌱".repeat(25), content: "🌱".repeat(500)})));
    });

    it("제목 50자·본문 1000자를 넘거나 문자열이 아니면 거부", async () => {
      await assertFails(setDoc(bobPost(), newPost(BOB, {title: "가".repeat(51)})));
      await assertFails(setDoc(bobPost(), newPost(BOB, {title: "가".repeat(49) + "🌱"})));
      await assertFails(setDoc(bobPost(), newPost(BOB, {content: "가".repeat(1001)})));
      await assertFails(setDoc(bobPost(), newPost(BOB, {title: 1})));
      await assertFails(setDoc(bobPost(), newPost(BOB, {content: ["내용"]})));
      const {title, ...withoutTitle} = newPost(BOB);
      await assertFails(setDoc(bobPost(), withoutTitle));
    });

    // 앱의 공유 글: 추가 내용이 없으면 content가 null (Post.createShared), 학습 기록은 검사하지 않는다
    it("공유 글은 추가 내용 없이(null) 학습 기록과 함께 만들 수 있다", async () => {
      await assertSucceeds(setDoc(bobPost(), newPost(BOB, {
        content: null, isShared: true, studyLogs: [{title: "기록", contents: ["목표"], studyingTime: 60000}],
      })));
    });

    it("수정에도 같은 길이 상한을 적용한다", async () => {
      const ref = doc(asAlice(), "posts", "post1");
      await assertSucceeds(updateDoc(ref, {title: "가".repeat(50), content: "가".repeat(1000), updatedAt: new Date()}));
      await assertFails(updateDoc(ref, {title: "가".repeat(51), content: "내용", updatedAt: new Date()}));
      await assertFails(updateDoc(ref, {title: "제목", content: "가".repeat(1001), updatedAt: new Date()}));
    });

    it("다른 사람이 좋아요·북마크하는 쓰기는 길이·프로필 검사와 상관없다", async () => {
      // 예전에 만들어진 긴 글에도 좋아요를 누를 수 있어야 한다
      await seed(testEnv, async (db) => {
        await updateDoc(doc(db, "posts", "post1"), {content: "가".repeat(2000)});
      });
      await assertSucceeds(updateDoc(doc(asBob(), "posts", "post1"), {
        likedBy: arrayUnion(BOB), likeCount: increment(1),
      }));
    });
  });

  describe("댓글 표시용 필드 (#624)", () => {
    const bobComment = () => doc(asBob(), "posts", "post1", "comments", "c2");

    it("다른 사람 닉네임이나 내 것이 아닌 프로필 이미지로는 만들 수 없다", async () => {
      await assertFails(setDoc(bobComment(), newComment(BOB, {user: {uid: BOB, nickname: "운영자", profileImg: "lv.2"}})));
      await assertFails(setDoc(bobComment(), newComment(BOB, {user: {uid: BOB, nickname: "밥", profileImg: "6"}})));
      await assertFails(setDoc(bobComment(), newComment(BOB, {user: {uid: BOB}})));
    });

    it("작성 시각은 서버 시각만 허용 (없음, 과거, 미래 거부)", async () => {
      const {createdAt, ...withoutCreatedAt} = newComment(BOB);
      await assertFails(setDoc(bobComment(), withoutCreatedAt));
      await assertFails(setDoc(bobComment(), newComment(BOB, {createdAt: new Date(0)})));
      await assertFails(setDoc(bobComment(), newComment(BOB, {createdAt: new Date(Date.now() + 60 * 60 * 1000)})));
    });

    it("내용은 100자까지 허용하고, 넘거나 문자열이 아니면 거부", async () => {
      await assertSucceeds(setDoc(bobComment(), newComment(BOB, {content: "가".repeat(100)})));
      await assertFails(setDoc(doc(asBob(), "posts", "post1", "comments", "c3"), newComment(BOB, {content: "가".repeat(101)})));
      await assertFails(setDoc(doc(asBob(), "posts", "post1", "comments", "c3"), newComment(BOB, {content: "가".repeat(99) + "🌱"})));
      await assertFails(setDoc(doc(asBob(), "posts", "post1", "comments", "c3"), newComment(BOB, {content: 1})));
    });

    it("수정에도 같은 길이 상한을 적용한다", async () => {
      const ref = doc(asBob(), "posts", "post1", "comments", "c1");
      await assertSucceeds(updateDoc(ref, {content: "가".repeat(100)}));
      await assertFails(updateDoc(ref, {content: "가".repeat(101)}));
    });
  });

  // likes 하위 컬렉션(예전 좋아요 방식)은 앱이 쓰지 않아 규칙을 제거함 (#457)
  describe("likes", () => {
    beforeEach(async () => {
      await seed(testEnv, async (db) => {
        await setDoc(doc(db, "posts", "post1", "likes", BOB), {uid: BOB});
      });
    });

    it("본인 문서·게시글 작성자 모두 삭제할 수 없다", async () => {
      await assertFails(deleteDoc(doc(asBob(), "posts", "post1", "likes", BOB)));
      await assertFails(deleteDoc(doc(asAlice(), "posts", "post1", "likes", BOB)));
    });

    it("읽기·생성도 거부", async () => {
      await assertFails(getDoc(doc(asBob(), "posts", "post1", "likes", BOB)));
      await assertFails(setDoc(doc(asAlice(), "posts", "post1", "likes", ALICE), {uid: ALICE}));
    });
  });
});
