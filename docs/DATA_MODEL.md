## 📐 데이터 모델

> **최초 작성일**: 2026-09-09
>
> Firestore 컬렉션·필드 설명의 원본이다. PRD·SYSTEM_FLOW·USER_FLOW에는 필드 목록을 다시 적지 않고 이 문서를 링크한다. [POT_TYPES.md](POT_TYPES.md)·[MODERATION.md](MODERATION.md)·[FORCE_UPDATE.md](FORCE_UPDATE.md)에는 그 기능의 필드 설명이 있으므로 필드를 바꾸면 함께 고친다.
> 접근 권한은 `firestore.rules`, 함수가 쓰는 시점은 [SYSTEM_FLOW.md](SYSTEM_FLOW.md#2-7-cloud-functions-목록)를 본다.

### users
```
users
└── {uid}
    ├── nickname: String
    ├── profileImg: String               ← 고른 프로필 이미지. 기본 화분은 레벨 "0"~"6" (숫자 문자열), 다른 종류는 "<종류 id>:<0~6>" (예: "cactus1:3", #889). 가입 시 ""(선택 전)로만 생성. 바꿀 때만 규칙 검사: 기본은 unlockedProfileLevel(없으면 0) 이하 (#602), 다른 종류는 ownedPotTypes에 있고 unlockedProfileLevels[id](없으면 0) 이하. 예전 형식 "lv.N"은 화면에서 읽기만 함. 게시글·댓글·공부 중 표시·차단 목록에 복사된 값은 해금 레벨을 따로 검사하지 않음. 게시글·댓글을 만들 때와 공부 중 표시를 쓸 때는 내 users 문서의 값과 같아야 하고 (#624), 차단 목록은 20자 이하 문자열인지만 검사. 형식은 POT_TYPES.md
    ├── unlockedProfileLevel: Int       ← 기본 화분의 프로필 이미지 해금 최고 레벨 0~6. 가입 시 0, 필드가 없으면 0으로 읽음 (#475). 기본 화분 레벨업 시 트리거(functions unlockProfileLevelOnPotLevelUp)가 min(max(기존 값, 새 레벨), 6)으로 갱신, 내려가지 않음 (#598). 앱은 수정 불가 (#532)
    ├── unlockedProfileLevels: Map<String, Int>?  ← 기본 외 종류의 프로필 해금 최고 레벨 0~6 (키: 종류 id, 없는 키는 0). 그 종류 화분이 레벨업하면 같은 트리거가 같은 계산으로 갱신. 가입 시 null (배포된 1.0.2 이하 앱으로 가입했으면 필드 없음), 앱은 수정 불가 (#889)
    ├── ownedPotTypes: List<String>?     ← 산 화분 종류 id (기본 종류 "default"는 넣지 않음, 없으면 빈 목록). 상점 구매 함수(#890)만 씀. 가입 시 null (배포된 1.0.2 이하 앱으로 가입했으면 필드 없음), 앱은 수정 불가 (#889)
    ├── lastSelectedPotId: String
    ├── isFirstLogin: Boolean?           ← 가입 시 true, 첫 로그인 완료(닉네임 설정 + 필수 동의)에서 false. true → false로만 바꿀 수 있음 (#661)
    ├── consentedAt: Timestamp?          ← 필수 항목(만 14세 이상·이용약관·개인정보처리방침) 동의 시각, 서버 시각. isFirstLogin을 false로 바꾸는 쓰기에서 한 번만 생기고 이후 바꿀 수 없음. 앱은 읽지 않음 (#661)
    ├── activeSessionToken: String?      ← 마지막으로 로그인(온라인 자동 로그인 포함)한 기기의 세션 토큰. 이 기기의 토큰이 아닌 다른 토큰으로 바뀌면 다른 기기에서 로그인한 것으로 보고 로그아웃. 사용자가 직접 로그아웃하면 null로 바꾸고, 세션 만료로 로그아웃될 때는 그대로 둠. null은 다른 기기 로그인으로 보지 않음
    ├── totalStudyTime: Long             ← 학습 기록 저장 batch에서만 증가 (#453), 기록 삭제·화분 삭제 batch에서만 감소 (#455)
    ├── lastStudyEndedAt: Timestamp?     ← 마지막 저장 세션의 startedAt + 학습 시간 (세션 겹침 검증, #453)
    ├── lastStudyPotId: String?          ← 마지막 저장 세션의 화분 ID (#453)
    ├── lastStudySessionId: String?      ← 마지막 저장 세션 ID (#453)
    ├── gold: Int                        ← 서버(출석·박스·상점 함수)만 씀, 앱은 가입 시 0으로 생성만 (#532). 상점 구매로 줄고 출석·박스·매일 골드로 늘어남 (#890)
    ├── dailyGoldClaimedDate: String?    ← 상점 매일 골드를 마지막으로 받은 날, 서버 시각 기준 KST "yyyy-MM-dd". functions claimDailyGold만 씀(앱 수정은 규칙이 거부), 앱은 상점 버튼 표시에만 읽음·회원가입 때 null (#890)
    ├── completedPotsCount: Int          ← write-only. 가입 때는 없고 첫 화분 완료 때 생김 (없으면 0으로 봄). 화분 완료 batch에서 +1, 완료된 화분 삭제 batch에서 -1 (#455), 완료 되돌리기 batch에서 -1 (0 이하면 거부, #887)
    ├── lastCompletedPotId: String?      ← 마지막으로 완료한 화분 ID (완료 수 +1 검증, #455). 완료 되돌리기 batch에서 ""로 비움 (#887)
    ├── lastRestoredPotId: String?       ← 마지막으로 완료를 되돌린 화분 ID (완료 수 -1 검증, #887)
    ├── lastDeletedPotId: String?        ← 마지막 기록 삭제·화분 삭제의 화분 ID (학습 시간 차감 검증, #455)
    ├── lastDeletedLogId: String?        ← 마지막 기록 삭제의 기록 ID, 화분 삭제면 "" (#455)
    ├── lastLevelUpPotId: String?        ← 마지막으로 레벨업한 화분 ID (아이템 차감 검증, #456)
    ├── dailyCheckThisMonth              ← 출석은 functions checkAttendance가 갱신, 앱은 가입 시 초기값 생성만 (#531), 규칙으로 앱 수정 거부 (#532)
    │   ├── count: Int                   ← 이번 달 출석 수 (0~28, 달이 바뀐 뒤 첫 출석에서 1로 다시 시작)
    │   ├── lastCheckedDate: String?     ← 마지막 출석일, 서버 시각 기준 KST "yyyy-MM-dd". "오늘 출석했나"·"같은 달인가"는 이 값으로 판단 (#531)
    │   └── lastCheckedAt: Timestamp?    ← 마지막 출석 시각 (기록용, 판단에는 쓰지 않음)
    ├── item                             ← 증가는 서버(보상·출석·박스·상점 함수)만, heart~nutrient(성장 아이템) 감소는 화분 레벨업 batch에서만 (#456). 앱은 가입 시 0으로 생성, box는 수정 불가 (#532). 종류별 9,999개까지. 학습 보상·출석·박스는 넘는 양을 버리고, 상점은 넘는 구매를 거절함. 이미 넘은 값은 줄이지 않음 (#886)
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
    ├── blocks                            ← 차단한 사용자 (#660). 본인만 읽기·쓰기
    │   └── {blockedUid}                  ← 차단한 사용자의 uid. 자기 자신은 차단할 수 없음
    │       ├── blockedUid: String        ← 문서 ID와 같은 값 (탈퇴할 때 남의 차단 목록에서 찾는 용도)
    │       ├── nickname: String          ← 차단 시점 값, 50자 이하
    │       ├── profileImg: String        ← 차단 시점 값, 20자 이하
    │       └── createdAt: Timestamp      ← 서버 시각
    │
    └── pots
        └── {potsId}
            ├── tag_id: String                ← 대분류 id (예: category_high). 예전 세부 태그는 콘솔에서 직접 대분류로 옮긴다 (#893, 아래 "Tags")
            ├── tag_name: String
            ├── name: String                  ← 1~15자(UTF-16 단위), 앞뒤 공백·줄바꿈 없음 — 생성·이름 변경 시 규칙 검사 (#532). batch 검증 없이 앱이 바꿀 수 있는 화분 필드는 이것과 goalPresets뿐
            ├── potTotalStudyingTime: Long    ← 학습 기록 저장 batch에서만 증가 (#453), 기록 삭제 batch에서만 감소 (#455)
            ├── createdAt: Timestamp?         ← 서버 시각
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
                    ├── title: String         ← 100자 이하
                    ├── contents: List<String>          ← 학습 목표. 최대 10개, 각 100자 이하
                    ├── completedContents: List<Boolean> ← 목표별 완료 여부. contents와 개수가 같음
                    ├── studyingTime: Long    ← 밀리초. 1 이상, 24시간 이하
                    ├── startedAt: Timestamp  ← 학습 시작 시각 (기기 시각)
                    ├── createAt: Timestamp   ← 저장 시각 (기기 시각. 필드 이름이 createdAt이 아님)
                    ├── rewardStatus: String  ← "pending" | "granted" | "none" — 앱은 "pending"으로만 생성 (#453)
                    ├── reward                ← 보상 트리거(functions grantStudyReward)만 씀. 보상이 지급된 기록(rewardStatus "granted")에만 있음
                    │   ├── items: List<String>   ← users.item 필드 키
                    │   └── box: Int
                    └── rewardSeen: Boolean   ← 앱이 기록에서 바꿀 수 있는 유일한 필드 (보상을 보여줬으면 true)
```

**앱 모델에서 `@DocumentId`가 붙은 값(`users.uid`, `pots.id`, `posts.postId` 등)은 필드로 저장하지 않는다.** 문서 ID를 읽어 채운 값이다. `blocks.blockedUid`는 문서 ID와 같은 값을 따로 저장하는 필드다.

**logs 저장 제한** (`firestore.rules`)
- 앱은 학습 기록을 화분·유저 누적 시간과 같은 batch로만 만들 수 있다. 값 제한은 위 표시와 같고, 시간은 아래를 함께 본다 (글자 수는 UTF-16 단위)
- 시작한 지 7일이 지난 기록은 저장할 수 없다. 오프라인으로 저장한 기록도 서버에 닿는 시각으로 판단한다 (#633)
- 종료 시각(`startedAt` + `studyingTime`)은 서버 시각보다 5분 넘게 뒤일 수 없다
- 마지막으로 저장한 세션의 종료 시각(`users.lastStudyEndedAt`)보다 먼저 시작한 기록은 거부한다. 시간이 겹치지 않아도, 먼저 공부한 기록이 나중 기록보다 늦게 도착하면 거부된다 (#453)
 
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
    └── createAt: Timestamp       ← 서버 시각
```
- 게시글이 지워지면 그 글을 가리키는(`targetId`) activity는 다른 사용자의 댓글·좋아요·북마크까지 트리거(functions `onPostDeleted`)가 모두 지운다 (#980). 앱은 작성자 본인의 게시물·댓글 activity만 바로 지운다 (남의 activity는 보안 규칙상 게시글이 지워진 뒤 지울 수 없음)
- 게시글이 숨겨지면 함수가 그 글을 가리키는 모든 activity의 `title`을, 댓글이 숨겨지면 그 댓글 activity의 `comment`를 숨김 문구로 바꾸고, 숨김을 풀면 게시글·댓글의 원래 제목·내용을 넣는다 (#635)
 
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
    │   ├── parentId: String       ← 대분류는 빈 값. 새 앱은 빈 값으로 저장만 하고 화면이나 판단에 쓰지 않지만, 1.0.2 이하 글 수정 화면은 태그 전체(id·name·parentId·no)가 같아야 선택된 칩을 표시하므로 이전할 때 빈 값·표의 no로 맞춘다
    │   └── no: Int
    ├── commentCount: Int          ← 앱은 글을 만들 때 0만 넣고, 이후에는 댓글 생성·삭제 트리거(functions)가 댓글 수를 세어 저장 (#528)
    ├── likeCount: Int
    ├── likedBy: List<String>
    ├── bookmarkCount: Int
    ├── bookmarkedBy: List<String>
    ├── createdAt: Timestamp       ← 서버 시각
    ├── activityId: String
    ├── isShared: Boolean?
    ├── updatedAt: Timestamp?      ← 작성자가 글을 수정한 시각 (기기 시각). 수정한 적이 없으면 null. 값이 있으면 화면에 "(수정됨)" 표시
    ├── reportCount: Int           ← 기각하지 않은 신고 수. 신고할 때 앱이 +1, 이후 트리거가 신고 문서를 세어 맞춤 (#635)
    ├── isHidden: Boolean          ← 신고 누적 또는 운영진이 숨긴 글이면 true (#635)
    ├── studyLogs: List<Map>?      ← 공유한 학습 기록의 사본 (아래)
    │
    └── comments
        └── {commentId}
            ├── user
            │   ├── uid: String
            │   ├── nickname: String
            │   └── profileImg: String
            ├── content: String        ← 100자 이하
            ├── activityId: String
            ├── createdAt: Timestamp   ← 서버 시각
            ├── reportCount: Int       ← 게시글과 같음
            └── isHidden: Boolean      ← 게시글과 같음
```
- 제목은 50자, 본문은 1,000자 이하다. 공유 글은 `content`에 추가 내용이 들어가고, 입력하지 않으면 비어 있다
- `studyLogs`의 항목은 앱의 `StudyLogEmbedDto`다. `logs` 문서와 달리 시각이 `Timestamp`가 아니라 밀리초(`Long`)다

| 필드 | 타입 | 설명 |
|---|---|---|
| `id` | String | 원본 학습 기록 ID |
| `title` | String | 기록 제목 |
| `contents` | List&lt;String&gt; | 학습 목표 |
| `completedContents` | List&lt;Boolean&gt; | 목표별 완료 여부 |
| `studyingTime` | Long | 학습 시간 (밀리초) |
| `startedAt` | Long | 시작 시각 (epoch 밀리초) |
| `createAt` | Long? | 저장 시각 (epoch 밀리초) |
| `selected` | Boolean | 지금 앱은 항상 `false`로 저장하고, 읽은 값도 쓰지 않는다 |

- `author`·`user`의 `nickname`·`profileImg`는 쓸 때의 `users` 값을 복사한 것이다. 프로필을 바꾸면 트리거(functions `syncProfileOnUserUpdate`)가 예전 글·댓글과 `studying/{uid}`의 사본을 지금 `users` 값으로 맞춘다 (#670). 글·댓글은 앱이 다시 불러올 때 바뀐 값이 보인다. 공부 화면의 공부 중 카드는 실시간 구독이라 다시 불러오지 않아도 바뀐다
- 차단 목록(`users/{uid}/blocks`)의 `nickname`·`profileImg`는 차단 시점 값이라 바뀌지 않는다
- 숨긴 글(`isHidden = true`)은 공개 문서의 내용이 비어 있고 원래 내용은 `moderation`에 있다 (#635)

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
- 앱은 쓰지 못한다. 함수가 만들고 지우며, 운영진은 콘솔에서 `hiddenBy`만 바꾼다. 처리 방법과 운영 방법은 [MODERATION.md](MODERATION.md) (#635)
 
### reports
```
reports
└── {신고자 uid}_{대상 ID}          ← 같은 대상을 두 번 신고할 수 없음. 신고자가 탈퇴하면 자동 ID 문서로 옮김
    ├── targetType: String         ← "post" | "comment"
    ├── targetId: String           ← 게시글 또는 댓글 ID
    ├── parentPostId: String?      ← 댓글 신고면 그 댓글이 달린 게시글 ID
    ├── reporterId: String         ← 신고자 uid
    ├── reason: String             ← "abuse"(욕설/비방) | "spam"(스팸/광고) | "inappropriate"(부적절한 콘텐츠) | "copyright"(저작권 등 권리 침해) | "other"(기타)
    ├── detail: String?            ← 상세 내용, 200자 이하
    ├── createdAt: Timestamp       ← 서버 시각
    └── status: String             ← "pending"으로 생성. 운영진이 콘솔에서 기각하거나, 운영진이 글·댓글의 숨김을 풀면 함수가 남은 신고를 "dismissed"로 바꿈
```
- 앱은 본인이 쓴 신고만 읽고, 수정·삭제할 수 없다. 신고 문서 생성과 대상의 `reportCount` +1을 batch 하나로 보낸다

### feedbacks
```
feedbacks
└── {자동 ID}
    ├── type: String               ← "bug"(버그 제보) | "improvement"(개선 사항 제안)
    ├── reporterId: String
    ├── category: String           ← bug: "ui_bug" | "feature_error" | "other"
    │                                 improvement: "ui_improvement" | "new_feature" | "convenience" | "other"
    ├── description: String        ← 1~1,000자
    ├── reproductionSteps: String? ← 재현 경로, 1,000자 이하
    ├── deviceModel: String?
    ├── androidVersion: String?
    ├── appVersion: String
    ├── createdAt: Timestamp       ← 서버 시각
    └── status: String             ← "pending"으로 생성
```
- 앱은 만들 수만 있고 읽지 못한다 (운영진이 콘솔에서 확인). `?` 필드는 값이 없으면 넣지 않는다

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
- 앱이 타이머 시작·재개 시와 공부 중 10분마다 문서 전체를 다시 쓰고, 일시정지하면 10초 뒤(화면이 안 보이면 바로), 종료하면 바로 지운다 (학습 목표 입력 중처럼 타이머가 멈춘 동안에는 등록하지 않음)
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
    ├── minVersionCode: Number
    └── message: String?
```
- 최소 지원 버전 확인용이다 (#662). 필드 설명·앱 동작·값을 올리는 순서는 [FORCE_UPDATE.md](FORCE_UPDATE.md)

### 색인

원본은 `firestore.indexes.json`이다. 새 색인이 필요하면 이 파일에 추가하고 배포한다.

**복합 색인 (7개)**

| 컬렉션 | 필드 | 쓰는 곳 |
|---|---|---|
| `activities` | `type` ↑, `uid` ↑, `createAt` ↓ | 내 활동 목록 |
| `logs` (컬렉션 그룹) | `uid` ↑, `rewardStatus` ↑, `rewardSeen` ↑ | 홈의 쌓인 학습 보상 |
| `posts` | `isShared` ↑, `createdAt` ↓ | 글 목록 (공유글만) |
| `posts` | `tag.id` ↑, `createdAt` ↓ | 글 목록 (태그) |
| `posts` | `isShared` ↑, `tag.id` ↑, `createdAt` ↓ | 글 목록 (공유글만 + 태그) |
| `studying` | `tag` ↑, `studyingTime` ↓ | 함께 공부하는 사용자 목록 |
| `studying` | `tag` ↑, `updatedAt` ↑ | 함께 공부하는 전체 인원 수 |

**컬렉션 그룹 단일 필드 색인 (3개)**

| 컬렉션 그룹 | 필드 | 쓰는 곳 |
|---|---|---|
| `logs` | `rewardStatus` | 지급되지 않은 보상 다시 처리 (`retryPendingStudyRewards`) |
| `comments` | `user.uid` | 내 댓글 찾기 (`deleteAccount`, `syncProfileOnUserUpdate`) |
| `blocks` | `blockedUid` | 남의 차단 목록에서 탈퇴한 사용자 찾기 (`deleteAccount`) |

### 회원 탈퇴 시 남는 데이터

탈퇴하면 본인 데이터는 지우고, 아래 문서만 작성자를 알 수 없게 바꿔 남긴다. 삭제 순서는 [SYSTEM_FLOW.md](SYSTEM_FLOW.md#회원-탈퇴).

| 문서 | 남기는 값 |
|---|---|
| 남의 글에 쓴 댓글 | `content` = `"- 삭제된 댓글입니다. -"`, `user` = `{uid: "", nickname: "(알 수 없음)", profileImg: ""}` |
| 그 댓글이 숨겨져 있을 때의 `moderation` 보관 문서 | `original.content`도 같은 문구, `authorId` = `""` |
| 내가 한 신고 (`reports`) | 자동 ID 문서로 옮기고 `reporterId` = `""` |
| 내가 보낸 제보 (`feedbacks`) | `reporterId` = `""`, `deviceModel`·`androidVersion` 삭제 |
