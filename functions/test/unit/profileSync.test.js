// 프로필 변경 판별·수정 값 계산 테스트 (#670)
const {describe, it} = require("node:test");
const assert = require("node:assert");
const {
  buildProfileUpdates, isProfileChanged,
} = require("../../profileSync");

describe("isProfileChanged", () => {
  const before = {nickname: "새싹", profileImg: "1", totalStudyTime: 0};

  it("닉네임이나 이미지가 바뀌면 true", () => {
    assert.strictEqual(
        isProfileChanged(before, {...before, nickname: "나무"}), true);
    assert.strictEqual(
        isProfileChanged(before, {...before, profileImg: "cactus1:3"}), true);
  });

  it("다른 필드만 바뀌면 false", () => {
    const after = {
      ...before, totalStudyTime: 1000, activeSessionToken: "token",
      lastSelectedPotId: "pot1",
    };
    assert.strictEqual(isProfileChanged(before, after), false);
  });
});

describe("buildProfileUpdates", () => {
  it("다른 필드만 경로를 붙여 넣는다", () => {
    const profile = {nickname: "새싹", profileImg: "2"};
    assert.deepStrictEqual(
        buildProfileUpdates(
            profile, {nickname: "새싹", profileImg: "1"}, "author."),
        {"author.profileImg": "2"},
    );
    assert.deepStrictEqual(
        buildProfileUpdates(profile, {nickname: "옛이름", profileImg: "1"}, ""),
        {nickname: "새싹", profileImg: "2"},
    );
  });

  it("이미 같으면 빈 객체", () => {
    const profile = {nickname: "새싹", profileImg: "2"};
    assert.deepStrictEqual(
        buildProfileUpdates(profile, {...profile}, "user."), {});
  });

  it("프로필 값이 문자열이 아니면 그 필드는 건드리지 않는다", () => {
    assert.deepStrictEqual(
        buildProfileUpdates(
            {nickname: "새싹"}, {nickname: "옛이름", profileImg: "1"}, "user."),
        {"user.nickname": "새싹"},
    );
  });
});
