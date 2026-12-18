// 상점 구매·매일 골드 (#890)
// Firestore에 접근하지 않는 순수 함수와 표만 둔다 (유닛 테스트: test/unit/shop.test.js)
// 트랜잭션(읽기 → 판정 → 쓰기)은 index.js의 purchaseShopItem·claimDailyGold가 한다
const {ITEM_COUNT_LIMIT, toKstDateKey} = require("./calculations");
const {POT_TYPES, isPotTypeOnSale} = require("./potTypes");

// 상품 종류 (요청의 kind)
const SHOP_KIND = Object.freeze({
  ITEM: "item",
  POT_TYPE: "potType",
});

// 재료 가격표 (원본은 서버, docs/PRD.md 가격표)
// 키: 앱 ItemType 이름(요청의 id), field: users.item 필드 키, price: 1개 골드
// 앱 ItemType.price는 표시용 사본 → 바꾸면 함께 바꿀 것
// 보너스 박스(BOX)는 PRD 가격표에 없어 팔지 않는다
const SHOP_ITEMS = Object.freeze({
  HEART: Object.freeze({field: "heart", price: 50}),
  SUN: Object.freeze({field: "sun", price: 100}),
  WATER: Object.freeze({field: "water", price: 250}),
  FERTILIZER: Object.freeze({field: "fertilizer", price: 450}),
  NUTRIENT: Object.freeze({field: "nutrient", price: 950}),
});

// 매일 받는 골드. 앱 DAILY_GOLD_AMOUNT(표시용)와 같아야 한다
const DAILY_GOLD_AMOUNT = 100;

const DAILY_GOLD_STATUS = Object.freeze({
  SUCCESS: "SUCCESS",
  ALREADY_CLAIMED: "ALREADY_CLAIMED",
});

// requestId는 문서 ID로 쓰므로 "/" 등을 막는다 (앱은 UUID를 보낸다)
const SHOP_REQUEST_ID_PATTERN = /^[A-Za-z0-9_-]{1,64}$/;

// 거절 사유. code는 HttpsError 코드, message는 앱이 그대로 보여 주는 문구
const SHOP_REJECTION = Object.freeze({
  NOT_ENOUGH_GOLD: Object.freeze({
    code: "failed-precondition", message: "골드가 부족해요.",
  }),
  ITEM_LIMIT: Object.freeze({
    code: "failed-precondition",
    message: "재료는 종류별로 " +
      `${ITEM_COUNT_LIMIT.toLocaleString("en-US")}개까지 가질 수 있어요.`,
  }),
  ALREADY_OWNED: Object.freeze({
    code: "failed-precondition", message: "이미 가진 화분이에요.",
  }),
  NOT_ON_SALE: Object.freeze({
    code: "failed-precondition", message: "판매 기간이 끝난 화분이에요.",
  }),
});

/**
 * 숫자로 저장된 개수·골드를 읽는다. 없거나 숫자가 아니면 0.
 * @param {*} value
 * @return {number}
 */
function toAmount(value) {
  return typeof value === "number" && Number.isFinite(value) ? value : 0;
}

/**
 * 구매 요청 값을 검사해 정리한다. 형식이 틀리면 null (invalid-argument로 거부).
 * - 재료: id는 SHOP_ITEMS의 키, quantity는 1~ITEM_COUNT_LIMIT 정수
 * - 화분 종류: id는 POT_TYPES의 키, quantity는 없거나 1
 * @param {*} data Callable 요청 데이터
 * @return {{kind: string, id: string, quantity: number, requestId: string}
 *   | null}
 */
function parseShopPurchaseRequest(data) {
  const {kind, id, quantity, requestId} = data || {};
  if (typeof requestId !== "string" ||
      !SHOP_REQUEST_ID_PATTERN.test(requestId)) {
    return null;
  }
  if (kind === SHOP_KIND.ITEM) {
    if (typeof id !== "string" ||
        !Object.prototype.hasOwnProperty.call(SHOP_ITEMS, id)) {
      return null;
    }
    if (!Number.isInteger(quantity) || quantity < 1 ||
        quantity > ITEM_COUNT_LIMIT) {
      return null;
    }
    return {kind, id, quantity, requestId};
  }
  if (kind === SHOP_KIND.POT_TYPE) {
    if (typeof id !== "string" ||
        !Object.prototype.hasOwnProperty.call(POT_TYPES, id)) {
      return null;
    }
    if (quantity !== undefined && quantity !== null && quantity !== 1) {
      return null;
    }
    return {kind, id, quantity: 1, requestId};
  }
  return null;
}

/**
 * 사용자 문서 값으로 구매할 수 있는지 판정하고, 저장할 값을 만든다.
 * - 재료: 사면 9,999개(#886)를 넘으면 거절한다 (골드만 빠지고 재료가 버려지는 일을 막는다)
 * - 화분 종류: 이미 가졌으면 거절, 판매 기간이 아니면 거절 (가진 종류 확인이 먼저)
 * - 골드가 가격보다 적으면 거절
 * @param {*} user 트랜잭션에서 읽은 사용자 문서 데이터
 * @param {{kind: string, id: string, quantity: number}} purchase
 *   parseShopPurchaseRequest 결과
 * @param {number} nowMs 서버 시각(ms). 한정 판매 기간 판정용
 * @return {{rejection: Object} | {cost: number, updates: Object}}
 *   updates: users/{uid}에 update할 값 (필드 경로 → 값)
 */
function decideShopPurchase(user, purchase, nowMs) {
  const data = user || {};
  const gold = toAmount(data.gold);

  if (purchase.kind === SHOP_KIND.ITEM) {
    const {field, price} = SHOP_ITEMS[purchase.id];
    const item = data.item !== null && typeof data.item === "object" ?
      data.item : {};
    const owned = toAmount(item[field]);
    if (owned + purchase.quantity > ITEM_COUNT_LIMIT) {
      return {rejection: SHOP_REJECTION.ITEM_LIMIT};
    }
    const cost = price * purchase.quantity;
    if (gold < cost) return {rejection: SHOP_REJECTION.NOT_ENOUGH_GOLD};
    return {
      cost,
      updates: {
        "gold": gold - cost,
        [`item.${field}`]: owned + purchase.quantity,
      },
    };
  }

  const ownedPotTypes = Array.isArray(data.ownedPotTypes) ?
    data.ownedPotTypes : [];
  if (ownedPotTypes.includes(purchase.id)) {
    return {rejection: SHOP_REJECTION.ALREADY_OWNED};
  }
  if (!isPotTypeOnSale(purchase.id, nowMs)) {
    return {rejection: SHOP_REJECTION.NOT_ON_SALE};
  }
  const cost = POT_TYPES[purchase.id].price;
  if (gold < cost) return {rejection: SHOP_REJECTION.NOT_ENOUGH_GOLD};
  return {
    cost,
    updates: {
      gold: gold - cost,
      ownedPotTypes: [...ownedPotTypes, purchase.id],
    },
  };
}

/**
 * 매일 골드를 오늘 받을 수 있는지 판정한다. 하루 시작은 KST 00:00 (출석과 같은 기준).
 * @param {*} lastClaimedDate users.dailyGoldClaimedDate 값 (KST "yyyy-MM-dd")
 * @param {number} nowMs 서버 시각(ms)
 * @return {{status: string, todayKey: string}}
 */
function decideDailyGold(lastClaimedDate, nowMs) {
  const todayKey = toKstDateKey(nowMs);
  const status = lastClaimedDate === todayKey ?
    DAILY_GOLD_STATUS.ALREADY_CLAIMED : DAILY_GOLD_STATUS.SUCCESS;
  return {status, todayKey};
}

module.exports = {
  SHOP_KIND,
  SHOP_ITEMS,
  SHOP_REJECTION,
  DAILY_GOLD_AMOUNT,
  DAILY_GOLD_STATUS,
  parseShopPurchaseRequest,
  decideShopPurchase,
  decideDailyGold,
};
