## 📐 데이터 모델

> **최초 작성일**: 2026-09-09
> **최종 수정일**: 2026-12-20

### users
```
users
└── {uid}
    ├── nickname: String
    ├── profileImg: String               ← 고른 프로필 이미지. 기본 화분은 레벨 "0"~"6" (숫자 문자열), 다른 종류는 "<종류 id>:<0~6>" (예: "cactus1:3", #889). 가입 시 ""(선택 전)로만 생성. 바꿀 때만 규칙 검사: 기본은 unlockedProfileLevel(없으면 0) 이하 (#602), 다른 종류는 ownedPotTypes에 있고 unlockedProfileLevels[id](없으면 0) 이하. 예전 형식 "lv.N"은 화면에서 읽기만 함. 게시글·댓글·공부 중 표시·차단 목록에 복사된 값은 해금 레벨을 검사하지 않음 (공부 중 표시는 문자열인지만, 차단 목록은 20자 이하, 게시글·댓글은 검사 없음). 형식은 POT_TYPES.md
    ├── unlockedProfileLevel: Int       ← 기본 화분의 프로필 이미지 해금 최고 레벨 0~6. 가입 시 0, 필드가 없으면 0으로 읽음 (#475). 기본 화분 레벨업 시 트리거(functions unlockProfileLevelOnPotLevelUp)가 min(max(기존 값, 새 레벨), 6)으로 갱신, 내려가지 않음 (#598). 앱은 수정 불가 (#532)
    ├── unlockedProfileLevels: Map<String, Int>?  ← 기본 외 종류의 프로필 해금 최고 레벨 0~6 (키: 종류 id, 없는 키는 0). 그 종류 화분이 레벨업하면 같은 트리거가 같은 계산으로 갱신. 가입 시 null (배포된 1.0.2 이하 앱으로 가입했으면 필드 없음), 앱은 수정 불가 (#889)
    ├── ownedPotTypes: List<String>?     ← 산 화분 종류 id (기본 종류 "default"는 넣지 않음, 없으면 빈 목록). 상점 구매 함수(#890)만 씀. 가입 시 null (배포된 1.0.2 이하 앱으로 가입했으면 필드 없음), 앱은 수정 불가 (#889)
    ├── lastSelectedPotId: String
    ├── isFirstLogin: Boolean?
    ├── totalStudyTime: Long             ← 학습 기록 저장 batch에서만 증가 (#453), 기록 삭제·화분 삭제 batch에서만 감소 (#455)
    ├── lastStudyEndedAt: Timestamp?     ← 마지막 저장 세션의 startedAt + 학습 시간 (세션 겹침 검증, #453)
    ├── lastStudyPotId: String?          ← 마지막 저장 세션의 화분 ID (#453)
    ├── lastStudySessionId: String?      ← 마지막 저장 세션 ID (#453)
    ├── gold: Int                        ← 서버(보상·출석·박스·상점 함수)만 씀, 앱은 가입 시 0으로 생성만 (#532). 상점 구매로 줄고 매일 골드로 늘어남 (#890)
    ├── dailyGoldClaimedDate: String?    ← 상점 매일 골드를 마지막으로 받은 날, 서버 시각 기준 KST "yyyy-MM-dd". functions claimDailyGold만 씀(앱 수정은 규칙이 거부), 앱은 상점 버튼 표시에만 읽음·회원가입 때 null (#890)
    ├── completedPotsCount: Int          ← write-only. 화분 완료 batch에서 +1, 완료된 화분 삭제 batch에서 -1 (#455), 완료 되돌리기 batch에서 -1 (0 이하면 거부, #887)
    ├── lastCompletedPotId: String?      ← 마지막으로 완료한 화분 ID (완료 수 +1 검증, #455). 완료 되돌리기 batch에서 ""로 비움 (#887)
    ├── lastRestoredPotId: String?       ← 마지막으로 완료를 되돌린 화분 ID (완료 수 -1 검증, #887)
    ├── lastDeletedPotId: String?        ← 마지막 기록 삭제·화분 삭제의 화분 ID (학습 시간 차감 검증, #455)
    ├── lastDeletedLogId: String?        ← 마지막 기록 삭제의 기록 ID, 화분 삭제면 "" (#455)
    ├── lastLevelUpPotId: String?        ← 마지막으로 레벨업한 화분 ID (아이템 차감 검증, #456)
    ├── dailyCheckThisMonth              ← 출석은 functions checkAttendance가 갱신, 앱은 가입 시 초기값 생성만 (#531), 규칙으로 앱 수정 거부 (#532)
    │   ├── count: Int                   ← 이번 달 출석 수 (0~28, 달이 바뀐 뒤 첫 출석에서 1로 다시 시작)
    │   ├── lastCheckedDate: String?     ← 마지막 출석일, 서버 시각 기준 KST "yyyy-MM-dd". "오늘 출석했나"·"같은 달인가"는 이 값으로 판단 (#531)
    │   └── lastCheckedAt: Timestamp?    ← 마지막 출석 시각 (기록용, 판단에는 쓰지 않음)
    ├── item                             ← 증가는 서버(보상·출석·박스·상점 함수)만, heart~nutrient(성장 아이템) 감소는 화분 레벨업 batch에서만 (#456). 앱은 가입 시 0으로 생성, box는 수정 불가 (#532). 지급은 종류별 9,999개까지, 넘는 양은 버림. 이미 넘은 값은 줄이지 않음 (#886)
    │   ├── heart: Int
    │   ├── sun: Int
    │   ├── water: Int
    │   ├── fertilizer: Int
    │   ├── nutrient: Int
    │   └── box: Int
    │
    ├── boxOpenings                       ← 보너스 박스 열기 결과 (functions openBonusBoxes만 씀, 앱은 읽기·쓰기 불가, #454)
    │   └── {requestId}                   ← 앱이 보낸 요청 ID (같은 요청은 한 번만 추첨·지급)
    │       ├── count: Int                ← 연 박스 수
    │       ├── items: List<String>       ← 뽑힌 보상의 앱 ItemType 이름 (예: "HEART", "GOLD_300")
    │       └── createdAt: Timestamp
    │
    ├── shopPurchases                     ← 상점 구매 기록 (functions purchaseShopItem만 씀, 앱은 읽기·쓰기 불가, #890). 거절된 요청은 남기지 않음
    │   └── {requestId}                   ← 앱이 보낸 요청 ID (같은 요청은 한 번만 차감·지급)
    │       ├── kind: String              ← "item"(재료) 또는 "potType"(화분 종류)
    │       ├── id: String                ← 재료는 앱 ItemType 이름(예: "HEART"), 화분은 종류 id(예: "cactus1")
    │       ├── quantity: Int             ← 산 개수 (화분은 1)
    │       ├── cost: Int                 ← 뺀 골드
    │       └── createdAt: Timestamp
    │
    └── pots
        └── {potsId}
            ├── id: String
            ├── tag_id: String                ← 대분류 id (예: category_high). 예전 세부 태그는 콘솔에서 직접 대분류로 옮긴다 (#893, 아래 "Tags")
            ├── tag_name: String
            ├── name: String                  ← 1~15자(UTF-16 단위), 앞뒤 공백·줄바꿈 없음 — 생성·이름 변경 시 규칙 검사 (#532). batch 검증 없이 앱이 바꿀 수 있는 화분 필드는 이것과 goalPresets뿐
            ├── imageUrl: String
            ├── potTotalStudyingTime: Long    ← 학습 기록 저장 batch에서만 증가 (#453), 기록 삭제 batch에서만 감소 (#455)
            ├── createdAt: Timestamp?
            ├── completedAt: Timestamp?       ← 화분 완료 batch에서 서버 시각 (#455), 완료 되돌리기 batch에서 null (#887)
            ├── isCompleted: Boolean          ← 화분 완료 batch에서 false → true (#455), 완료 되돌리기 batch에서 true → false (#887)
            ├── lastStudiedAt: Timestamp?     ← 학습 기록 저장 시 서버 시각 (최근 학습순 정렬용)
            ├── lastStudySessionId: String?   ← 마지막 저장 세션 ID (#453)
            ├── lastDeletedLogId: String?     ← 마지막으로 삭제한 기록 ID (학습 시간 차감 검증, #455)
            ├── potLevel: Int                 ← 0으로 생성, 레벨업 batch에서만 +1 (최대 6, 조건 표는 LevelUpCondition.kt, #456)
            ├── potType: String?              ← 화분 종류 id. 없거나 "default"면 기본 화분. 생성 때만 정하고 바꿀 수 없음. 기본이 아니면 users.ownedPotTypes에 있어야 생성 가능 (#889, POT_TYPES.md)
            ├── goalPresets: List<String>?    ← 자주 쓰는 학습 목표 (#895). 최대 20개, 각 1~100자(UTF-16 단위), 중복 없음. 예전 화분은 없을 수 있음(빈 목록으로 읽음). 완료된 화분은 바꿀 수 없음
            │
            └── logs                          ← 화분을 삭제하면 onPotDeleted 트리거가 함께 삭제 (#455)
                └── {logId}                   ← 학습 세션 ID (같은 세션은 한 번만 저장, #453)
                    ├── uid: String           ← #453부터 (쌓인 보상 collectionGroup 조회용)
                    ├── title: String
                    ├── contents: List<String>
                    ├── completedContents: List<Boolean>
                    ├── studyingTime: Long
                    ├── startedAt: Timestamp
                    ├── createAt: Timestamp
                    ├── rewardStatus: String  ← "pending" | "granted" | "none" — 앱은 "pending"으로만 생성 (#453)
                    ├── reward                ← 보상 트리거(functions grantStudyReward)만 씀
                    │   ├── items: List<String>   ← users.item 필드 키
                    │   └── box: Int
                    └── rewardSeen: Boolean   ← 앱이 기록에서 바꿀 수 있는 유일한 필드 (보상을 보여줬으면 true)
```
 
### activities
```
activities
└── {activityId}
    ├── uid: String
    ├── type: String              ← "게시물" | "댓글" | "좋아요" | "북마크"
    ├── title: String
    ├── comment: String?
    ├── commentId: String?
    ├── targetId: String
    └── createAt: Timestamp
```
- 게시글이 지워지면 그 글을 가리키는(`targetId`) activity는 다른 사용자의 댓글·좋아요·북마크까지 트리거(functions `onPostDeleted`)가 모두 지운다 (#980). 앱은 작성자 본인의 게시물·댓글 activity만 바로 지운다 (남의 activity는 보안 규칙상 게시글이 지워진 뒤 지울 수 없음)
- 게시글·댓글이 숨겨지면 함수가 `title`·`comment`를 숨김 문구로 바꾸고, 숨김을 풀면 원래 내용으로 되돌린다 (#635)
 
### posts
```
posts
└── {postId}
    ├── author
    │   ├── id: String
    │   ├── nickname: String
    │   └── profileImg: String
    ├── title: String
    ├── content: String?
    ├── tag                        ← 대분류 태그 (#893, 예전 글도 콘솔에서 직접 옮김). 글 목록 태그 필터는 tag.id로 거른다
    │   ├── id: String
    │   ├── name: String
    │   ├── parentId: String       ← 대분류는 빈 값. 새 앱은 쓰지 않지만, 1.0.2 이하 글 수정 화면은 태그 전체(id·name·parentId·no)가 같아야 선택된 칩을 표시하므로 이전할 때 빈 값·표의 no로 맞춘다
    │   └── no: Int
    ├── commentCount: Int          ← 앱은 쓰지 않음, 댓글 생성·삭제 트리거(functions)가 댓글 수를 세어 저장 (#528)
    ├── likeCount: Int
    ├── likedBy: List<String>
    ├── bookmarkCount: Int
    ├── bookmarkedBy: List<String>
    ├── createdAt: Timestamp
    ├── activityId: String
    ├── isShared: Boolean?
    ├── studyLogs: List<StudyLog>?
    │
    └── comments
        └── {commentId}
            ├── user
            │   ├── uid: String
            │   ├── nickname: String
            │   └── profileImg: String
            ├── content: String
            ├── activityId: String
            └── createdAt: Timestamp
```
- `author`·`user`의 `nickname`·`profileImg`는 쓸 때의 `users` 값을 복사한 것이다. 프로필을 바꾸면 트리거(functions `syncProfileOnUserUpdate`)가 예전 글·댓글과 `studying/{uid}`의 사본을 지금 `users` 값으로 맞춘다 (#670). 글·댓글은 앱이 다시 불러올 때 바뀐 값이 보인다. 공부 화면의 공부 중 카드는 실시간 구독이라 다시 불러오지 않아도 바뀐다
- 차단 목록(`users/{uid}/blocks`)의 `nickname`·`profileImg`는 차단 시점 값이라 바뀌지 않는다
- 게시글·댓글에는 `reportCount: Int`(기각하지 않은 신고 수)와 `isHidden: Boolean`이 있다. 숨긴 글은 공개 문서의 내용이 비어 있고 원래 내용은 `moderation`에 있다 (#635)

### moderation
```
moderation
└── {postId}                       ← 숨긴 게시글의 원래 내용. 숨긴 댓글만 있으면 이 문서는 없다
    ├── original: Map              ← title, content, studyLogs
    ├── authorId: String           ← 작성자 uid. 이 사용자만 읽을 수 있다
    ├── hiddenBy: String           ← "reports"(신고 누적) | "operator"(운영진)
    ├── hiddenAt: Timestamp
    │
    └── hiddenComments
        └── {commentId}            ← 숨긴 댓글. 필드는 같고 original에는 content만 있다
```
- 앱은 쓰지 못한다. 함수가 만들고 지우며, 운영진은 콘솔에서 `hiddenBy`만 바꾼다. 처리 방법과 운영 방법은 `docs/MODERATION.md` (#635)
 
### studying
```
studying
└── {uid}
    ├── nickname: String
    ├── tag: String                ← 화분 태그의 대분류 이름 (#893, 예: 고등·입시). 업데이트하지 않은 앱은 화분 태그 이름을 쓰는데, 이전 뒤에는 그것도 대분류 이름이다
    ├── studyingTime: Long
    ├── profileImg: String
    └── updatedAt: Timestamp       # 마지막 갱신 서버 시각 (#525)
```
- 앱이 타이머 시작·재개 시와 공부 중 10분마다 문서 전체를 다시 쓰고, 일시정지·종료하면 지운다 (학습 목표 입력 중처럼 타이머가 멈춘 동안에는 등록하지 않음)
- 예약 함수 `cleanUpStaleStudying`이 10분마다 `updatedAt`이 25분보다 오래된 문서(없는 문서 포함)를 지운다 (강제 종료 등으로 남은 문서 정리, #615)
- 공부 화면 목록: `tag ==` 내 분류, `studyingTime` 내림차순 (색인 tag ASC + studyingTime DESC). 카드는 5명 + "더 보기"를 보일지 판단할 1명(6명), "더 보기" 창은 20명. 유령을 걸러내려고 7개씩 더 받아 쿼리는 13개·27개 (#893)
- 전체 인원: 개수 세기(`count()`, 서버) `tag ==` 내 분류 그리고 `updatedAt >` (지금 − 25분) (색인 tag ASC + updatedAt ASC). 목록에 보이는 사람이 바뀔 때, 그리고 같은 사람이면 마지막으로 센 뒤 30초가 지나고 목록이 올 때 다시 센다. 목록은 1분 주기와 구독 갱신 때 오므로 보통 1분마다 센다 (#893)
 
### Tags
```
Tags
└── {tagId}
    ├── id: String
    ├── name: String
    ├── parentId: String           ← 대분류 문서에는 없음 (아래)
    └── no: Int
```
- 대분류 10개만 쓴다 (#893). 앱(이 변경 이후 버전)은 이 컬렉션을 읽지 않고 코드의 `TagCategory.ALL`을 쓴다. 이 컬렉션은 업데이트하지 않은 앱이 읽는다
- 대분류 문서에는 `parentId`를 넣지 않는다 (앱은 빈 값으로 읽음). 업데이트하지 않은 앱의 태그 시트는 `parentId`로 묶어 제목을 붙이므로, 모두 빈 값이면 한 묶음으로 `no` 순서대로 한 줄에 나온다. 2026-12-18 노트20의 1.0.2 화면으로 확인했다 (빈 제목 줄 아래 칩 10개가 가로 스크롤 한 줄). 이름을 넣으면 분류마다 제목·칩 한 줄씩 생기고 순서도 섞인다 (옛 코드 기준, 화면으로는 확인 안 함)

| id | name | no (int64) |
|---|---|---|
| category_middle | 중등 | 0 |
| category_high | 고등·입시 | 1 |
| category_univ | 대학·대학원 | 2 |
| category_job | 취업준비 | 3 |
| category_civil | 공무원·고시 | 4 |
| category_certificate | 자격증 | 5 |
| category_language | 어학 | 6 |
| category_self | 자기계발 | 7 |
| category_hobby | 취미 | 8 |
| category_others | 기타 | 9 |

- 예전 세부 문서 32개는 지우고, 그 태그를 쓰던 화분(`tag_id`·`tag_name`)·글(`tag`의 id·name·no, `parentId`는 빈 문자열)을 Firestore 콘솔에서 직접 대분류로 옮긴다 (글의 `updatedAt`은 그대로). `studying`은 옮기지 않는다: 새로 시작하는 세션은 옮긴 화분의 대분류 이름으로 쓴다. 단, 옮기는 순간 업데이트하지 않은 앱으로 진행 중인 세션은 시작할 때 읽은 예전 태그 이름을 세션이 끝날 때까지(타이머 최대 24시간, 일시정지 뒤 재개 포함) 계속 쓰므로 그동안 새 대분류 목록·인원 수에 들어가지 않는다. 세션이 끝나거나 갱신이 멈추면 25분 기준으로 빠진다
- 대응은 예전 문서의 소속 분류(`parentId`)를 따른다. 세부 "자격증"·"언어"·"기타"도 이름이 아니라 소속 분류로 간다. 표에 없는 값은 기타

| 예전 parentId | 예전 태그 id | 대분류 |
|---|---|---|
| 중등 | mid_korean, mid_english, mid_math, mid_social, mid_science, mid_others | category_middle (중등) |
| 고등 | high_korean, high_english, high_math, high_social, high_science, exam_prep, sat_prep, high_others | category_high (고등·입시) |
| 대학교 | univ_humanities, univ_engineering, univ_arts_sports, univ_natural_sciences, univ_medicine, univ_law_school, univ_activities | category_univ (대학·대학원) |
| 취업준비 | job_resume, job_interview, job_portfolio, job_aptitude_test, job_others | category_job (취업준비) |
| 자기계발 | self_certification, self_language_test, self_reading, self_exercise, self_investment, self_others | category_self (자기계발) |

- 이름의 가운뎃점은 `·`(U+00B7)이다. 한글 자판의 `ㆍ`(아래아)와 다르므로 복사해서 넣는다
- 이전 뒤에는 업데이트하지 않은 앱도 대분류만 고를 수 있고, 공부 중 목록(`tag` 이름)·글 필터(`tag.id`)가 새 앱과 같은 값을 쓴다

### nicknames
```
nicknames
└── {닉네임 키}                 # 영문 대문자(A–Z)만 소문자로 바꾼 값 (#875)
    ├── nickname: String       # 등록한 표기 그대로
    └── uid: String            # 소유자
```
- 문서 ID를 키로 써서 영문 대소문자만 다른 닉네임("Tester001"·"tester001")을 같은 닉네임으로 본다. 키는 앱 `NicknameRule.toDuplicateKey`, 보안 규칙 `asciiLower`, 이전 스크립트 `functions/scripts/migrateNicknameKeys.js`가 같은 방식으로 만든다
- 영문 이외 글자(É·Σ 등)와 전각 영문은 키에서 바꾸지 않는다
- 대소문자만 바꾸는 닉네임 변경은 이 문서를 다시 쓰지 않아 `nickname`은 처음 등록한 표기로 남는다 (화면 표시는 `users.nickname`)
- #875 이전 문서는 닉네임 그대로가 ID다. 운영 반영 순서: 보안 규칙 배포 → `migrateNicknameKeys.js` 실행 → 앱 출시 ([FORCE_UPDATE.md](FORCE_UPDATE.md)의 일반 순서와 다르다: 새 앱이 옛 규칙에서 대문자가 든 닉네임을 등록하지 못해 규칙을 먼저 올린다). 이미 겹쳐 등록된 계정은 그대로 두고, 먼저 만든 문서가 키를 가진다
- 이전 스크립트는 소유자의 지금 닉네임(`users.nickname`)과 키가 다른 문서를 남은 문서로 보고 지운다. #875 이전 앱으로 닉네임을 바꿔 남은 키 문서도 다시 실행하면 정리된다
- 겹친 계정 중 키를 갖지 못한 계정은 닉네임을 지켜 줄 문서가 없다. 키를 가진 계정이 닉네임을 바꾸거나 탈퇴하면 다른 사람이 그 닉네임을 등록할 수 있다

### config
```
config
└── app
    ├── minVersionCode: Number     # 이보다 낮은 versionCode는 업데이트 안내 (#662)
    └── message: String            # 업데이트 안내 문구 (선택)
```
- 로그인 전에도 읽기 가능, 앱에서 쓰기 불가 (Firebase 콘솔에서만 수정). 운영 순서는 [FORCE_UPDATE.md](FORCE_UPDATE.md)
