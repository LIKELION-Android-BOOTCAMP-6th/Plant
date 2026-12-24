# 화분 종류 (설계)

> 기본 화분 외에 여러 종류의 화분을 키우고, 종류마다 레벨업한 그림을 프로필 사진으로 쓸 수 있게 한다 (#889).
> 구매는 상점(#890)에서만 한다. 이 문서는 데이터 구조·보안 규칙·서버 함수·옛 앱과의 호환·배포 순서를 정한다.
>
> **작성일**: 2026-12-17 · 줄 번호는 develop `c94ba311` 기준

## 종류 표

| id | 이름 | 구분 | 가격 | 판매 기간 | 그림 |
|---|---|---|---|---|---|
| `default` | 기본 화분 | 기본 (모두 가짐) | - | - | `ic_pot_lv0..6.png` |
| `cactus1` | 선인장 | 일반 | 3,000골드 | 상시 | `ic_pot_cactus1_lv0..6.png` |
| `sunflower1` | 해바라기 | 일반 | 3,000골드 | 상시 | `ic_pot_sunflower1_lv0..6.png` |
| `bamboo1` | 대나무 | 일반 | 3,000골드 | 상시 | `ic_pot_bamboo1_lv0..6.png` |
| `xmas1` | 크리스마스 트리 | 한정 | 5,000골드 | 출시 ~ **2027-01-04(월) 23:59 KST** | `ic_pot_xmas1_lv0..6.png` |

- id 규칙: 소문자 이름 + 번호 (`[a-z]+[0-9]+`), 16자 이하. 같은 식물의 다른 디자인은 번호를 올린다 (예: `cactus2`)
  - 번호는 1부터 쓰고 0으로 시작하지 않는다. 배포된 앱은 `profileImg`에서 숫자만 뽑아 레벨로 읽어서, `"cactus0:3"`은 "03" → lv3 그림으로 잘못 보인다 (번호가 1 이상이면 두 자리 이상이 되어 기본 lv0으로 보인다, 아래 호환 표)
  - 기본 종류만 예외로 `default`이다. 기본 종류는 `profileImg`·`unlockedProfileLevels`에 id로 나타나지 않는다 (아래 참고)
- 표는 앱(종류 정의 한 곳)과 서버(functions)에 같은 값으로 둔다
  - 가격·판매 기간은 **서버 값이 기준**이다. 구매는 #890의 서버 함수가 처리한다
  - 보안 규칙에는 이 표를 두지 않는다 (레벨업 재료 개수만 종류별로 둔다, 아래 "레벨업 재료"). 서버가 쓴 "가진 종류"(`ownedPotTypes`)와 "해금 레벨"(`unlockedProfileLevels`)만 확인한다
- 판매 기간이 끝나도 이미 산 사람은 그 종류로 계속 화분을 만들고 키운다
- 그림: 480×480, `drawable-xhdpi`, 기존 `ic_pot_lv`처럼 그림 전체를 세로 가운데 정렬. 로그인 화면 애니메이션용 `ic_pot_growth_lv*`는 기본 화분만 쓰므로 종류별로 만들지 않는다

## 레벨업 재료 (#1023)

- 레벨업에 필요한 재료 개수는 종류마다 다르다. 누적 학습 시간과 레벨별 골드 환산 합계는 모든 종류가 같다. 개수는 [PRD의 레벨업 요구 조건](PRD.md#레벨업-요구-조건)에 있다
- 표는 앱(`domain/model/LevelUpCondition.kt`의 `PotLevelConditions`)과 보안 규칙(`firestore.rules`의 `levelUpRequiredItems`)에 같은 값으로 둔다. `rules-test/test/potLevelUp.test.js`가 앱 파일을 읽어 모든 종류·레벨에서 비교한다
- `potType`이 없거나 `"default"`이거나 모르는 종류면 앱과 규칙 모두 기본 화분의 표를 쓴다
- 두 표가 다르면 규칙이 레벨업을 거부한다. 레벨과 재료는 batch 하나라 재료만 줄지는 않는다
- 새 종류를 추가할 때는 두 표에 함께 넣는다 (앱은 빠뜨리면 컴파일되지 않는다). 재료가 기본 화분과 다르면, 그 종류를 모르는 예전 앱에서는 기본 표로 요청해 레벨업이 거부된다

## 데이터

### users/{uid}

| 필드 | 타입 | 내용 | 쓰는 쪽 |
|---|---|---|---|
| `ownedPotTypes` | List&lt;String&gt;? | 산 종류 id 목록. `default`는 넣지 않는다. 없으면 빈 목록 | 서버만 (#890 구매 함수) |
| `unlockedProfileLevels` | Map&lt;String, Int&gt;? | 기본 외 종류의 프로필 해금 최고 레벨 0~6. 키가 없으면 0 | 서버만 (해금 트리거) |
| `unlockedProfileLevel` | Int | **그대로 둔다.** 기본 종류의 해금 레벨 | 서버만 (지금과 같음) |
| `profileImg` | String | 기본 `"0"`~`"6"`, 다른 종류 `"<id>:<0~6>"` (아래 형식) | 앱 (규칙 검사) |

- `unlockedProfileLevel`을 맵으로 옮기지 않는 이유
  - 운영 데이터를 옮기는 작업이 필요 없다
  - 배포된 앱과 지금 규칙(`firestore.rules`의 `isValidProfileImg`)이 이 필드로 프로필을 검사하므로, 그대로 두면 옛 앱이 계속 동작한다
- 가입(`createUser`)할 때 두 새 필드는 없음(null)이나 빈 값으로만 만들 수 있다 (규칙 `isInitialUser`)

### users/{uid}/pots/{potId}

| 필드 | 타입 | 내용 |
|---|---|---|
| `potType` | String? | 종류 id. 없거나 `"default"`면 기본 종류. 만들 때만 정하고 바꿀 수 없다 |

- 새 앱은 항상 `potType`을 쓴다 (기본 종류는 `"default"`). 옛 앱이 만든 화분과 지금 있는 화분은 필드가 없다

## `profileImg` 형식

| 종류 | 값 | 예시 |
|---|---|---|
| 기본 | 레벨 숫자 한 자리 (지금과 같음) | `"3"` |
| 기본 외 | `<id>:<레벨>` | `"cactus1:3"`, `"xmas1:6"` |

- 지금 저장된 값(기본 종류, 옛 형식 `"lv.N"`, 가입 직후 `""`)은 바꾸지 않는다
- 앱의 해석 순서 (만들기·해석은 한 곳에 두고 단위 테스트한다)
  1. `:`가 있으면 앞은 id, 뒤는 레벨. 형식이 맞지 않으면 기본 lv0
  2. `:`가 없으면 지금처럼 숫자만 뽑아 기본 종류의 레벨로 읽는다 (`ProfileImage.kt:18`)
  3. 앱이 모르는 id(앱보다 새 종류)는 기본 화분의 같은 레벨로 그린다
- 글 작성자(`posts.author`), 댓글 작성자(`comments.user`), 공부 중 목록(`studying`), 차단 목록(`users/{uid}/blocks`)은 이 문자열을 그대로 복사한다 → 종류가 함께 따라가고, 복사하는 코드는 바꾸지 않는다
- 길이: id 16자 + 2 = 최대 18자. 차단 목록 규칙(`isValidBlock`)의 제한을 10자에서 20자로 늘렸다

## 보안 규칙

| 대상 | 바꾸는 것 |
|---|---|
| 프로필 변경 `isValidProfileImg` | `"[0-6]"`은 지금처럼 `unlockedProfileLevel` 이하. `[a-z]+[0-9]+:[0-6]`은 id가 `ownedPotTypes`에 있고 레벨이 `unlockedProfileLevels[id]`(없으면 0) 이하. 둘 다 수정 전 유저 문서에서 읽어 추가 읽기가 없다. id 형식은 `isPotTypeId`, 가진 종류는 `ownsPotType`, 해금 레벨은 `unlockedLevelOf` |
| 가입 `isInitialUser` | `hasOnly` 목록에 `ownedPotTypes`·`unlockedProfileLevels`를 넣고, 값은 없음(null)이나 빈 값만 허용. rules-test `appNewUser()`도 함께 고친다 |
| 화분 생성 (`pots/{potId}`의 `allow create`, 종류 검사는 `isValidNewPotType`) | `keys().hasOnly`를 추가한다: 배포된 앱이 쓰는 9개(`tag_id`, `tag_name`, `name`, `potTotalStudyingTime`, `createdAt`, `completedAt`, `isCompleted`, `lastStudiedAt`, `potLevel`)와 `potType`. `potType`은 없음, `"default"`, 또는 형식이 맞고 유저 문서의 `ownedPotTypes`에 있는 id만. 기본 종류일 때는 유저 문서를 읽지 않는다 |
| 차단 목록 `isValidBlock` | `profileImg.size() <= 10` → `<= 20` |

바꾸지 않는 것

- 화분 수정: 이름 변경·학습 저장·완료·기록 삭제·레벨업 경로마다 바꿀 수 있는 필드가 `hasOnly`로 정해져 있어 `potType`은 이미 바꿀 수 없다. 테스트만 추가한다
- 유저 수정: 앱의 일반 쓰기(`userProfileFieldsOnly`)와 batch 경로가 모두 필드를 정해 두어서 새 필드 두 개는 앱이 쓸 수 없다
- 공부 중 목록은 문자열인지만, 글·댓글 작성자는 검사하지 않으므로 그대로다

## 서버 함수

- 해금 트리거 `unlockProfileLevelOnPotLevelUp` (`functions/index.js`)
  - 레벨업한 화분의 `potType`으로 나눈다
    - 없거나 `"default"`: 지금처럼 `unlockedProfileLevel`을 올린다
    - id 형식: `unlockedProfileLevels.<id>`를 올린다. 계산은 `computeUnlockedProfileLevel`(`functions/calculations.js`)을 그대로 쓰고, 저장값으로 맵의 그 키 값을 넘긴다. 맵이 없거나 null(가입 직후)이면 그 키만 있는 맵으로 쓴다
    - 그 외 값: 경고 로그만 남기고 끝낸다
    - 나누는 기준은 `functions/potTypes.js`의 `profileUnlockTarget`
  - 화분 생성 규칙이 가진 종류만 허용하므로, 트리거는 가진 종류인지 다시 보지 않는다
- 종류 표(가격·판매 기간·한정 여부)는 `functions/potTypes.js`의 `POT_TYPES`에 둔다. 판매 중인지는 `isPotTypeOnSale`. #890의 구매 함수가 쓴다
  - 구매: 잔액 확인 → 골드 차감 → `ownedPotTypes`에 id 추가를 한 트랜잭션에서 한다. 이미 가진 종류나 판매 기간 밖의 요청은 거부한다
  - #890에서 `purchaseShopItem`(`functions/index.js`)으로 구현했다. 판정은 `functions/shop.js`의 `decideShopPurchase`
- 상점(#890)은 판매 기간 안의 종류만 보여 준다(`PotType.isOnSale`). 한정판은 기간이 끝나면 가진 사람에게도 상점에서는 보이지 않는다
- 회원탈퇴는 유저 문서를 지우므로 추가할 것이 없다

## 앱

- 종류 정의: `domain/type/PotType.kt` (id, 이름, 가격, 한정 여부·판매 기간). 레벨별 그림은 `presentation/core/extension/PotTypeExt.kt`의 `potResId`
- `profileImg` 만들기·해석: `domain/model/PotImage.kt` (`toProfileImg`, `parse`). 프로필 그림을 그리는 곳은 모두 `ProfileImage`를 거쳐 이 함수로 읽는다
- `PotDto.potType`(새 화분은 항상 씀, 기본은 `"default"`), `UserDto.ownedPotTypes`·`unlockedProfileLevels` (회원가입 때 null로 보냄)
- 화분 그림은 `PotGrowthImage(potType, level)`, 프로필 그림은 `ProfileImage(profileImg)`로 나눴다. 화분이 보이는 곳(홈 카드, 내 화분, 학습 결과·공유 이미지, 새 화분)에 종류를 넘긴다
  - 이동 경로 `Studying`·`StudyResult`에 `potType`(종류 id, 기본값 `"default"`)을 더했다. 기본값은 업데이트 전에 저장된 화면 상태를 복원할 때를 위한 것이다
- 프로필 후보(`GetProfileImageLevelListUseCase`): 기본 `0..unlockedProfileLevel` + 가진 종류마다 `0..unlockedProfileLevels[id]`. 편집 창은 종류가 둘 이상이면 종류 이름으로 묶어 보여 준다
- 새 화분 만들기(`ObserveSelectablePotTypesUseCase`): 기본 + 가진 종류 중에서 고른다. 가진 종류가 없으면 고르는 칸이 보이지 않는다(예전 화면 그대로)
- 앱이 모르는 종류(앱보다 새 종류)는 화분·프로필 모두 기본 화분 그림으로 그리고, 고르는 목록에는 넣지 않는다

## 배포된 앱(1.0.2 이하)과의 호환

| 옛 앱 동작 | 결과 |
|---|---|
| 화분 생성 (`potType` 없음) | 통과, 기본 종류 |
| 프로필 변경 `"0"`~`"6"` | 지금처럼 `unlockedProfileLevel`로 검사 |
| 새 형식 프로필 보기 (`"cactus1:3"`) | 숫자만 뽑으면 13 → 매핑 밖이라 기본 lv0 그림. 틀리지만 오류는 없다 |
| 새 형식 값을 차단 목록에 복사 | 20자로 늘린 뒤라 통과 (규칙을 앱 출시보다 먼저 배포해야 한다) |
| 종류가 있는 화분 보기 | 모르는 필드라 무시하고 기본 그림 |
| 종류가 있는 화분 레벨업 | 옛 앱은 기본 화분의 재료 개수로 요청한다. 재료가 같은 Lv.0 → 1은 통과하고 트리거가 맞는 해금 값을 올린다. Lv.1부터는 재료가 달라 규칙이 거부하고 재료는 줄지 않는다 (#1023) |

- 옛 앱에는 상점이 없어 새 형식 값을 만들 수 없다. 종류가 있는 화분도 새 앱에서 만든 뒤 옛 앱으로 볼 때만 나온다
- 출시 뒤 최소 지원 버전을 올려 정리한다 ([FORCE_UPDATE.md](FORCE_UPDATE.md))

## 배포 순서

1. 규칙·함수를 개발 프로젝트에 배포하고 확인한다 ([FIREBASE_PROJECTS.md](FIREBASE_PROJECTS.md))
2. 운영 규칙·함수를 배포한다. 위 호환 표의 옛 앱 동작이 통과하는 규칙이어야 한다. 종류가 있는 화분의 Lv.1 이후 레벨업만 예외로 거부된다 (#1023)
3. 앱을 출시한다 (#890 상점 포함). 크리스마스 판매가 2027-01-04에 끝나므로 그 전에 출시한다
4. 새 버전이 테스터에게 퍼진 뒤 `config/app`의 `minVersionCode`를 올린다

## 테스트

- rules-test (`potType.test.js`, `profileImg.test.js`, `rewardLock.test.js`, `blocks.test.js`)
  - 프로필: 기본 숫자, 가진 종류·해금 레벨 이하 통과 / 안 가진 종류, 해금 레벨 초과, 형식 오류 거부
  - 가입: 새 필드 없음·빈 값 통과, 값이 있으면 거부 (`appNewUser()` 수정)
  - 화분 생성: `potType` 없음·`"default"`·가진 종류 통과 / 안 가진 종류, 목록 밖 필드 거부 / 배포된 앱의 9개 필드 통과
  - 화분 수정: `potType` 변경 거부
  - 차단 목록: 18자 `profileImg` 통과, 21자 거부
  - 유저 수정: `ownedPotTypes`·`unlockedProfileLevels`를 앱이 쓰면 거부
- 레벨업 재료: 규칙은 `potLevelUp.test.js`(종류·레벨별 경계값, 다른 종류의 표 거부), 앱은 `PotLevelConditionsTest`
- functions: 기본·종류 있는 화분·잘못된 `potType`의 해금 갱신 (`test/integration/unlockProfileLevel.test.js`), 종류 표·id 형식·판매 기간 (`test/unit/potTypes.test.js`)
- 앱 단위 테스트: `profileImg` 만들기·해석 (옛 형식, 빈 값, 모르는 id, 형식 오류, `PotImageTest`), 종류 표 (`PotTypeTest`), 변환 (`PotMapperTest`, `UserMapperTest`), 프로필 후보 (`GetProfileImageLevelListUseCaseTest`), 새 화분 종류 고르기 (`NewBornTreeViewModelTest`)
