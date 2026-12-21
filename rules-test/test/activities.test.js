// activities/{activityId} 규칙 테스트 (#625) — 커뮤니티 > 내 활동 목록
// 앱 쓰기 경로: CommunityRemoteDataSourceImpl의 savePost, addComment, updateComment, deleteComment,
// updateActivityTitle, deleteActivity, deleteActivityByType, createActivity
const {describe, it, before, after, beforeEach} = require("node:test");
const {assertFails, assertSucceeds} = require("@firebase/rules-unit-testing");
const {
  addDoc, collection, deleteDoc, doc, getDoc, serverTimestamp, setDoc, updateDoc, writeBatch,
} = require("firebase/firestore");
const {ALICE, BOB, createTestEnv, seed} = require("../helpers");

const CAROL = "carol";

// users 문서 프로필 — 게시글·댓글 작성 규칙(matchesMyProfile)이 이 값과 비교한다 (#624)
const PROFILES = {
  [ALICE]: {nickname: "앨리스", profileImg: "1"},
  [BOB]: {nickname: "밥", profileImg: "1"},
  [CAROL]: {nickname: "캐럴", profileImg: "1"},
};

// 앱이 새 게시글을 만들 때 보내는 값 (CreatePostUseCase → PostDto, savePost가 activityId를 채움)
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
    activityId: "",
    ...overrides,
  };
}

// 앱이 새 댓글을 만들 때 보내는 값 (AddCommentUseCase → CommentDto, addComment가 activityId·commentId를 채움)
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

// 앱이 보내는 activity (CommunityActivity 팩토리 → CommunityActivityDto)
// id는 @DocumentId라 저장되지 않고, createAt은 @ServerTimestamp라 null이면 serverTimestamp로 간다
function activity(uid, type, overrides = {}) {
  return {
    uid,
    type,
    title: "제목",
    targetId: "post1",
    comment: null,
    commentId: null,
    createAt: serverTimestamp(),
    ...overrides,
  };
}

const commentActivity = (uid, commentId, overrides = {}) =>
  activity(uid, "댓글", {comment: "안녕", commentId, ...overrides});

describe("activities", () => {
  let testEnv;
  before(async () => {
    testEnv = await createTestEnv();
  });
  after(async () => {
    await testEnv.cleanup();
  });
  beforeEach(async () => {
    await testEnv.clearFirestore();
    // 앨리스의 게시글(post1)과 그 activity(postAct), 밥이 단 댓글(c1)과 그 activity(commentAct),
    // 밥의 좋아요 activity(likeAct)
    await seed(testEnv, async (db) => {
      for (const uid of [ALICE, BOB, CAROL]) {
        await setDoc(doc(db, "users", uid), PROFILES[uid]);
      }
      await setDoc(doc(db, "posts", "post1"), {...newPost(ALICE, {activityId: "postAct"}), createdAt: new Date()});
      await setDoc(doc(db, "posts", "post1", "comments", "c1"),
        {...newComment(BOB, {activityId: "commentAct"}), createdAt: new Date()});
      await setDoc(doc(db, "activities", "postAct"), {...activity(ALICE, "게시물"), createAt: new Date()});
      await setDoc(doc(db, "activities", "commentAct"), {...commentActivity(BOB, "c1"), createAt: new Date()});
      await setDoc(doc(db, "activities", "likeAct"), {...activity(BOB, "좋아요"), createAt: new Date()});
    });
  });

  const as = (uid) => testEnv.authenticatedContext(uid).firestore();
  const asGuest = () => testEnv.unauthenticatedContext().firestore();

  // 게시글 작성 batch (savePost)
  function savePostBatch(db, {uid = BOB, postId = "post2", activityId = "a2", post = {}, act = {}} = {}) {
    const batch = writeBatch(db);
    batch.set(doc(db, "posts", postId), newPost(uid, {activityId, ...post}));
    batch.set(doc(db, "activities", activityId), activity(uid, "게시물", {targetId: postId, ...act}));
    return batch.commit();
  }

  // 댓글 작성 batch (addComment)
  function addCommentBatch(db, {uid = BOB, commentId = "c2", activityId = "a2", comment = {}, act = {}} = {}) {
    const batch = writeBatch(db);
    batch.set(doc(db, "posts", "post1", "comments", commentId), newComment(uid, {activityId, ...comment}));
    batch.set(doc(db, "activities", activityId), commentActivity(uid, commentId, act));
    return batch.commit();
  }

  describe("읽기 (기존과 같음)", () => {
    it("본인과 대상 게시글 작성자는 읽을 수 있고, 제3자·비로그인은 읽을 수 없다", async () => {
      await assertSucceeds(getDoc(doc(as(BOB), "activities", "commentAct")));
      await assertSucceeds(getDoc(doc(as(ALICE), "activities", "commentAct")));
      await assertFails(getDoc(doc(as(CAROL), "activities", "commentAct")));
      await assertFails(getDoc(doc(asGuest(), "activities", "commentAct")));
    });
  });

  describe("게시글 activity 생성 (savePost batch)", () => {
    it("앱의 게시글 작성 batch(게시글 + activity)는 허용", async () => {
      await assertSucceeds(savePostBatch(as(BOB)));
    });

    it("activity 제목이 게시글 제목과 다르면 거부", async () => {
      await assertFails(savePostBatch(as(BOB), {act: {title: "다른 제목"}}));
    });

    it("게시글의 activityId가 이 activity가 아니면 거부", async () => {
      await assertFails(savePostBatch(as(BOB), {post: {activityId: "other"}}));
    });

    it("게시글 없이 activity만 만들 수 없다 (없는 게시글)", async () => {
      await assertFails(setDoc(doc(as(BOB), "activities", "a2"),
        activity(BOB, "게시물", {targetId: "no-post"})));
    });

    it("남의 게시글을 가리키는 게시글 activity는 거부 (게시글의 activityId가 다른 activity)", async () => {
      // post1은 앨리스 게시글이고 activityId는 postAct — activityId가 달라서 거부된다
      await assertFails(setDoc(doc(as(BOB), "activities", "postAct2"), activity(BOB, "게시물")));
    });

    it("남의 게시글이 가리키는 ID로 다시 만들어도 거부 (작성자 확인)", async () => {
      // 앨리스가 자기 activity(postAct)를 지운 뒤라 activityId는 맞고, 작성자만 다르다
      await seed(testEnv, (db) => deleteDoc(doc(db, "activities", "postAct")));
      await assertFails(setDoc(doc(as(BOB), "activities", "postAct"), activity(BOB, "게시물")));
      await assertSucceeds(setDoc(doc(as(ALICE), "activities", "postAct"), activity(ALICE, "게시물")));
    });

    it("게시글 activity에 comment·commentId를 넣으면 거부", async () => {
      await assertFails(savePostBatch(as(BOB), {act: {comment: "x"}}));
      await assertFails(savePostBatch(as(BOB), {act: {commentId: "c9"}}));
    });
  });

  describe("댓글 activity 생성 (addComment batch)", () => {
    it("앱의 댓글 작성 batch(댓글 + activity)는 허용", async () => {
      await assertSucceeds(addCommentBatch(as(BOB)));
    });

    // 제목은 화면에 있던 게시글 제목이라 비교하지 않는다 — 그사이 작성자가 제목을 바꿔도 댓글이 거부되면 안 된다
    it("activity 제목이 게시글 제목과 달라도 허용 (그사이 제목이 바뀐 경우)", async () => {
      await assertSucceeds(addCommentBatch(as(BOB), {act: {title: "바뀌기 전 제목"}}));
    });

    it("activity 제목이 빈 값이어도 허용 (CommunityDetailViewModel은 게시글 값이 없으면 \"\"를 보냄)", async () => {
      await assertSucceeds(addCommentBatch(as(BOB), {act: {title: ""}}));
    });

    it("댓글 없이 activity만 만들 수 없다", async () => {
      await assertFails(setDoc(doc(as(BOB), "activities", "a2"), commentActivity(BOB, "no-comment")));
    });

    it("activity의 comment가 댓글 내용과 다르면 거부", async () => {
      await assertFails(addCommentBatch(as(BOB), {act: {comment: "임의 문구"}}));
    });

    it("댓글의 activityId가 이 activity가 아니면 거부", async () => {
      await assertFails(addCommentBatch(as(BOB), {comment: {activityId: "other"}}));
    });

    it("남의 댓글(이미 있는 c1)을 가리키는 activity는 거부 (댓글의 activityId가 다른 activity)", async () => {
      // c1은 밥의 댓글이고 activityId는 commentAct — activityId가 달라서 거부된다
      await assertFails(setDoc(doc(as(CAROL), "activities", "a3"), commentActivity(CAROL, "c1")));
    });

    it("남의 댓글이 가리키는 ID로 다시 만들어도 거부 (작성자 확인)", async () => {
      // 밥이 자기 activity(commentAct)를 지운 뒤라 activityId·내용은 맞고, 작성자만 다르다
      await seed(testEnv, (db) => deleteDoc(doc(db, "activities", "commentAct")));
      await assertFails(setDoc(doc(as(CAROL), "activities", "commentAct"), commentActivity(CAROL, "c1")));
      await assertSucceeds(setDoc(doc(as(BOB), "activities", "commentAct"), commentActivity(BOB, "c1")));
    });
  });

  describe("좋아요·북마크 activity 생성 (createActivity)", () => {
    for (const type of ["좋아요", "북마크"]) {
      it(`${type}: 있는 게시글이면 허용`, async () => {
        await assertSucceeds(addDoc(collection(as(CAROL), "activities"), activity(CAROL, type)));
      });

      it(`${type}: 없는 게시글이면 거부`, async () => {
        await assertFails(addDoc(collection(as(CAROL), "activities"),
          activity(CAROL, type, {targetId: "no-post"})));
      });

      it(`${type}: comment·commentId를 넣으면 거부`, async () => {
        await assertFails(addDoc(collection(as(CAROL), "activities"), activity(CAROL, type, {comment: "x"})));
        await assertFails(addDoc(collection(as(CAROL), "activities"), activity(CAROL, type, {commentId: "c1"})));
      });
    }
  });

  describe("생성 공통 필드 검사", () => {
    const add = (db, data) => addDoc(collection(db, "activities"), data);

    it("다른 사람 uid로는 만들 수 없다", async () => {
      await assertFails(add(as(CAROL), activity(BOB, "좋아요")));
    });

    it("비로그인은 만들 수 없다", async () => {
      await assertFails(add(asGuest(), activity(CAROL, "좋아요")));
    });

    it("허용 외 type은 거부", async () => {
      await assertFails(add(as(CAROL), activity(CAROL, "신고")));
      await assertFails(add(as(CAROL), activity(CAROL, "")));
    });

    it("허용 외 필드를 추가하면 거부 (@DocumentId인 id 포함)", async () => {
      await assertFails(add(as(CAROL), activity(CAROL, "좋아요", {extra: 1})));
      await assertFails(add(as(CAROL), activity(CAROL, "좋아요", {id: ""})));
    });

    it("필드가 빠지면 거부", async () => {
      const {comment: _omit, ...withoutComment} = activity(CAROL, "좋아요");
      await assertFails(add(as(CAROL), withoutComment));
    });

    it("작성 시각은 서버 시각만 (기기 시각이면 거부)", async () => {
      await assertFails(add(as(CAROL), activity(CAROL, "좋아요", {createAt: new Date()})));
      await assertFails(add(as(CAROL), activity(CAROL, "좋아요", {createAt: null})));
    });

    it("제목은 문자열이고 50자 이하", async () => {
      await assertSucceeds(add(as(CAROL), activity(CAROL, "좋아요", {title: "가".repeat(50)})));
      await assertFails(add(as(CAROL), activity(CAROL, "좋아요", {title: "가".repeat(51)})));
      await assertFails(add(as(CAROL), activity(CAROL, "좋아요", {title: 1})));
    });

    it("targetId가 비었으면 거부", async () => {
      await assertFails(add(as(CAROL), activity(CAROL, "좋아요", {targetId: ""})));
    });
  });

  describe("수정", () => {
    it("이슈 재현: uid를 다른 사람으로 바꾸고 임의 문구를 넣는 수정은 거부", async () => {
      await assertFails(updateDoc(doc(as(BOB), "activities", "likeAct"), {
        uid: ALICE, type: "댓글", title: "임의 문구", comment: "임의 문구",
      }));
    });

    it("uid만 바꾸는 수정도 거부", async () => {
      await assertFails(updateDoc(doc(as(BOB), "activities", "commentAct"), {uid: ALICE}));
    });

    it("앱의 댓글 수정 batch(댓글 content + activity comment)는 허용", async () => {
      const db = as(BOB);
      const batch = writeBatch(db);
      batch.update(doc(db, "posts", "post1", "comments", "c1"), "content", "고친 댓글");
      batch.update(doc(db, "activities", "commentAct"), "comment", "고친 댓글");
      await assertSucceeds(batch.commit());
    });

    it("댓글 activity의 comment가 100자를 넘으면 거부", async () => {
      await assertFails(updateDoc(doc(as(BOB), "activities", "commentAct"), {comment: "가".repeat(101)}));
    });

    it("앱의 게시글 제목 수정(updateActivityTitle, title만)은 허용", async () => {
      await assertSucceeds(updateDoc(doc(as(ALICE), "activities", "postAct"), {title: "고친 제목"}));
    });

    it("게시글 activity의 title이 50자를 넘으면 거부", async () => {
      await assertFails(updateDoc(doc(as(ALICE), "activities", "postAct"), {title: "가".repeat(51)}));
    });

    it("종류에 맞지 않는 필드 수정은 거부 (게시글 activity의 comment, 댓글·좋아요 activity의 title)", async () => {
      await assertFails(updateDoc(doc(as(ALICE), "activities", "postAct"), {comment: "x"}));
      await assertFails(updateDoc(doc(as(BOB), "activities", "commentAct"), {title: "x"}));
      await assertFails(updateDoc(doc(as(BOB), "activities", "likeAct"), {title: "x"}));
    });

    it("type·targetId·commentId·createAt 수정은 거부", async () => {
      const ref = doc(as(BOB), "activities", "commentAct");
      await assertFails(updateDoc(ref, {type: "좋아요"}));
      await assertFails(updateDoc(ref, {targetId: "post2"}));
      await assertFails(updateDoc(ref, {commentId: "c9"}));
      await assertFails(updateDoc(ref, {createAt: serverTimestamp()}));
      await assertFails(updateDoc(ref, {comment: "고친 댓글", extra: 1}));
    });

    it("남의 activity는 수정할 수 없다 (게시글 작성자 포함)", async () => {
      await assertFails(updateDoc(doc(as(ALICE), "activities", "commentAct"), {comment: "x"}));
      await assertFails(updateDoc(doc(as(CAROL), "activities", "commentAct"), {comment: "x"}));
    });
  });

  describe("삭제 (기존과 같음)", () => {
    it("본인은 삭제할 수 있다", async () => {
      await assertSucceeds(deleteDoc(doc(as(BOB), "activities", "likeAct")));
    });

    it("대상 게시글 작성자는 삭제할 수 있다", async () => {
      await assertSucceeds(deleteDoc(doc(as(ALICE), "activities", "commentAct")));
    });

    it("제3자는 삭제할 수 없다", async () => {
      await assertFails(deleteDoc(doc(as(CAROL), "activities", "commentAct")));
    });
  });
});
