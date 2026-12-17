// 화분 종류 (#889, docs/POT_TYPES.md)
// Firestore에 접근하지 않는 순수 함수만 둔다 (유닛 테스트: test/unit/potTypes.test.js)

// 기본 종류. 화분의 potType이 없거나 이 값이면 기본 화분이다.
// profileImg·unlockedProfileLevels·ownedPotTypes에는 id로 나타나지 않는다
const DEFAULT_POT_TYPE = "default";

// 종류 id 형식: 소문자 이름 + 번호, 16자 이하 (예: "cactus1", "xmas1")
// firestore.rules의 isPotTypeId()와 같은 기준이어야 한다
const POT_TYPE_ID_PATTERN = /^[a-z]+[0-9]+$/;
const POT_TYPE_ID_MAX_LENGTH = 16;

// 종류 표. 가격·판매 기간은 서버 값이 기준이다 (#890 구매 함수가 쓴다)
// 앱의 종류 정의와 같은 id·값이어야 한다
// - price: 골드
// - limited: 한정 여부
// - saleEndsAt: 판매 마지막 시각(이 시각까지 판매, ms). null이면 상시 판매
const POT_TYPES = Object.freeze({
  cactus1: Object.freeze({price: 3000, limited: false, saleEndsAt: null}),
  sunflower1: Object.freeze({price: 3000, limited: false, saleEndsAt: null}),
  bamboo1: Object.freeze({price: 3000, limited: false, saleEndsAt: null}),
  // 2027-01-04(월) 23:59 KST까지
  xmas1: Object.freeze({
    price: 5000,
    limited: true,
    saleEndsAt: Date.parse("2027-01-04T23:59:59.999+09:00"),
  }),
});

/**
 * 종류 id 형식인지 (기본 종류 "default"는 아니다).
 * @param {*} value
 * @return {boolean}
 */
function isPotTypeId(value) {
  return typeof value === "string" &&
    value.length <= POT_TYPE_ID_MAX_LENGTH &&
    POT_TYPE_ID_PATTERN.test(value);
}

/**
 * 화분의 potType으로 프로필 해금 레벨을 어디에 올릴지 정한다.
 * - 없거나(undefined·null) "default": 기본 화분 → users.unlockedProfileLevel
 * - 종류 id 형식: users.unlockedProfileLevels[id]
 * - 그 외: null (갱신하지 않음)
 * 종류 표에 없는 id여도 형식이 맞으면 올린다: 표에서 빠진 종류도 산 사람은 계속 키운다
 * @param {*} potType 화분 문서의 potType
 * @return {{kind: "default"} | {kind: "typed", id: string} | null}
 */
function profileUnlockTarget(potType) {
  if (potType === undefined || potType === null ||
      potType === DEFAULT_POT_TYPE) {
    return {kind: "default"};
  }
  if (isPotTypeId(potType)) return {kind: "typed", id: potType};
  return null;
}

/**
 * 그 시각에 판매 중인 종류인지 (#890 구매 함수용).
 * 표에 없는 id·기본 종류는 false
 * @param {string} id 종류 id
 * @param {number} nowMs 기준 시각(ms)
 * @return {boolean}
 */
function isPotTypeOnSale(id, nowMs) {
  if (!Object.prototype.hasOwnProperty.call(POT_TYPES, id)) return false;
  const {saleEndsAt} = POT_TYPES[id];
  return saleEndsAt === null || nowMs <= saleEndsAt;
}

module.exports = {
  DEFAULT_POT_TYPE,
  POT_TYPES,
  isPotTypeId,
  profileUnlockTarget,
  isPotTypeOnSale,
};
