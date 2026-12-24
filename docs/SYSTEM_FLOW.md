# Plant System Flow (아키텍처 · 데이터 흐름)

> **최초 작성일**: 2026-09-11
>
> 처리 흐름과 Cloud Functions 설명의 원본이다. 필드는 [DATA_MODEL.md](DATA_MODEL.md), 보상·확률·레벨 표는 [PRD.md](PRD.md)를 본다.

## 목차

1. [아키텍처 개요](#1-아키텍처-개요)
2. [핵심 시스템 플로우](#2-핵심-시스템-플로우)
3. [예외 처리 아키텍처](#3-예외-처리-아키텍처)

---

## 1. 아키텍처 개요

### 1-1. 3계층 Clean Architecture

```
┌─────────────────────────────────────────────────────────┐
│                   Presentation Layer                    │
│                                                         │
│   Screen (Compose)  ←──StateFlow──  ViewModel (@Hilt)   │
│   사용자 입력  ────────────────────▶  UseCase 호출        │
│                                     UiState 관리        │
├─────────────────────────────────────────────────────────┤
│                     Domain Layer                        │
│                                                         │
│   UseCase            Repository (Interface)             │
│   비즈니스 로직       데이터 접근 추상화                    │
│                                                         │
│   Model              Result<T>                          │
│   순수 도메인 모델     성공/실패 래퍼                       │
├─────────────────────────────────────────────────────────┤
│                      Data Layer                         │
│                                                         │
│   Repository (Impl)     DataSource                      │
│   데이터 조합/변환       Remote (Firebase)                │
│                          Local (DataStore)              │
│   Mapper                                                │
│   DTO ↔ Domain 변환                                      │
└─────────────────────────────────────────────────────────┘
```

### 1-2. 단방향 데이터 흐름 (UDF)

```
┌─────────┐   이벤트    ┌───────────┐   UseCase    ┌────────────┐   Repository  ┌────────────┐
│         │ ─────────▶ │           │ ──────────▶  │            │ ────────────▶ │            │
│   UI    │            │ ViewModel │              │  UseCase   │               │    Data    │
│(Compose)│ ◀───────── │           │ ◀──────────  │            │ ◀──────────── │   Source   │
│         │  StateFlow │           │   Result<T>  │            │   Result<T>   │            │
└─────────┘            └───────────┘              └────────────┘               └────────────┘
```

**핵심 원칙**:
- UI → ViewModel: **이벤트** (버튼 탭, 입력 등)
- ViewModel → UI: **StateFlow** (단방향, UI는 상태를 구독만 함)
- ViewModel → UseCase: 비즈니스 로직 위임
- UseCase → Repository: 데이터 접근 (인터페이스를 통해)
- Data Layer: Firebase/DataStore에서 데이터를 가져와 Domain Model로 변환

### 1-3. 실시간 구독 흐름 (Flow)

```
Firestore Collection/Document
  │ addSnapshotListener
  │
  ▼
RemoteDataSource
  │ callbackFlow { ... }
  │
  ▼
Repository Impl
  │ Flow<List<DTO>> → Flow<Result<List<DomainModel>>>  (Mapper 적용. 공부 중 사용자·학습 보상은 Result로 감싸지 않음)
  │
  ▼
ViewModel
  │ .collect { }로 UiState 갱신, 또는 .stateIn(viewModelScope)
  │
  ▼
UI (자동 리컴포지션)
```

**실시간 구독 사용처:**

| 데이터 | 구독 메서드 | 사용 화면 |
|--------|-----------|----------|
| 화분 목록 | `PotRepository.getPots()` | 홈, 내 화분, 자주 쓰는 목표, 게시글 작성(공부 기록 불러오기) |
| 학습 기록 | `StudyLogRepository.getStudyLogs()` | 화분 상세, 게시글 작성(공부 기록 불러오기) |
| 함께 공부하는 사용자 | `StudyingRepository.observeStudyingUser()` | 학습 |
| 방금 저장한 학습의 보상 | `StudyingRepository.observeStudyReward()` | 학습 결과 |
| 아직 못 본 학습 보상 | `StudyingRepository.observeUnseenStudyRewards()` | 홈 |
| 내 활동 | `CommunityRepository.observeActivity()` | 내 활동 |
| 차단 목록 | `BlockRepository.observeBlockedUsers()` | 커뮤니티 목록, 게시글 상세, 차단 목록 |
| 현재 유저 | `UserRepository.currentUser` | 전역 (StateFlow) |

게시글 목록·상세는 구독하지 않고 조회한다.

### 1-4. 오프라인 우선과 서버 역할

앱은 인터넷이 끊겨도 공부하고 화분을 관리할 수 있어야 한다. 그래서 서버가 꼭 판정해야 하는 일만 함수에 맡긴다.

| 방식 | 하는 일 | 오프라인 |
|------|---------|----------|
| 앱의 batch + 보안 규칙 | 학습 기록 저장·삭제, 화분 완료·다시 키우기·삭제·레벨업 | 기기에 먼저 반영되고 연결되면 서버로 전송 |
| 앱의 단일 쓰기 + 보안 규칙 | 화분 만들기·이름 변경, 자주 쓰는 목표, 대표 화분, 차단, 제보·제안 | 위와 같음 |
| Firestore 트리거 | 학습 보상, 프로필 이미지 해금, 댓글 수, 신고 누적 숨김, 사본·하위 데이터 정리 | 쓰기가 서버에 도착하면 실행 |
| Callable 함수 | 출석, 보너스박스 개봉, 상점 구매, 매일 골드, 회원 탈퇴 | 사용 불가 (안내) |
| 앱의 트랜잭션 | 첫 로그인 완료, 프로필 변경, 좋아요·북마크, 댓글 삭제 | 사용 불가 |

- 보안 규칙은 batch의 문서들을 함께 검사한다. 예를 들어 화분의 학습 시간은 같은 batch에 새 학습 기록이 있을 때, 그 기록의 시간만큼만 늘릴 수 있다
- **다시 키우기**(완료 되돌리기, #887)도 batch 하나다. 화분은 `isCompleted = false`·`completedAt = null`, 유저는 `completedPotsCount` -1·`lastCompletedPotId = ""`·`lastRestoredPotId = potId`로 바꾼다. 규칙은 `potRestored`·`userPotRestored`가 검사한다
- 게시글 등록·수정과 댓글 등록·수정은 batch나 단일 쓰기지만, 오프라인이면 앱이 보내지 않고 안내한다 (#641)

---

## 2. 핵심 시스템 플로우

### 2-1. 인증 · 세션 시스템

로그인은 Google 로그인만 있다.

```
1. Credential Manager → Google idToken 획득
2. Firebase Auth → idToken으로 인증 → uid 발급
3. users/{uid} 조회, 없으면 생성 (빈 닉네임, isFirstLogin = true)
4. 새 세션 토큰을 users.activeSessionToken에 저장 (중복 로그인 감지용)
5. UserRepository.startUserSession(user) → users/{uid} 실시간 구독 시작
6. isFirstLogin이면 → 닉네임 설정 + 필수 동의 (트랜잭션 하나)
   ├─ nicknames/{닉네임 키} 중복 검사 + 등록 (키: 영문 대문자만 소문자로 바꾼 값)
   └─ users: nickname, isFirstLogin = false, consentedAt = 서버 시각
```

필수 동의는 만 14세 이상, 이용약관, 개인정보처리방침 3개다 (#661). 모두 동의해야 저장할 수 있고, 규칙은 `isFirstLogin`을 `false`로 바꾸는 쓰기에 `consentedAt`이 함께 있는지 확인한다.

#### 세션 생명주기

```
앱 시작 (SplashViewModel)
  │
  ▼
1. 최소 지원 버전 확인 (CheckAppVersionUseCase, config/app)
  ├─ 지금 버전이 더 낮음 → 업데이트 안내만 표시 (로그인 확인도 하지 않음)
  └─ 통과, 또는 확인할 수 없음
       │
       ▼
2. 자동 로그인 확인 (CheckAutoLoginUseCase)
  ├─ NotLoggedIn (로그인 정보 없음 / 유저 문서 없음 / 첫 로그인 미완료) → 로그인 화면
  ├─ 유저 정보 조회 실패 → 로그인 화면
  ├─ SessionExpired → 로그인 화면 + 만료 안내
  └─ LoggedIn → startUserSession(user) → 홈
       │
       ▼
     앱 사용 중 (users/{uid} 구독으로 currentUser 갱신)
       ├─ 로그아웃 → 세션 토큰 비우기 → endUserSession() → signOut() → 로그인 화면
       ├─ 회원 탈퇴 → 아래 "회원 탈퇴"
       └─ 세션 만료 → 아래 3-4
```

- 업데이트 안내의 조건과 값을 올리는 순서는 [FORCE_UPDATE.md](FORCE_UPDATE.md)에 있다
- 자동 로그인은 서버의 유저 문서를 먼저 읽고, 받지 못하면 기기 캐시로 진행한다. 캐시로 들어갔을 때는 세션 토큰을 새로 만들지 않는다. 오프라인에서 만든 토큰이 나중에 전송되면 다른 기기를 로그아웃시키기 때문이다

#### 중복 로그인 감지

한 계정은 한 기기에서만 쓴다. 로그인하거나 온라인에서 자동 로그인할 때마다 새 토큰을 `users.activeSessionToken`에 쓰고, 유저 문서 구독이 이 기기의 토큰이 아닌 다른 토큰을 받으면(null 제외) `DUPLICATE_LOGIN`으로 세션을 만료시킨다. 토큰 저장에 실패하면 로그인은 허용하고 그 세션의 감지만 끈다.

#### 회원 탈퇴

앱은 재인증과 함수 호출만 하고, 데이터는 `deleteAccount` 함수가 지운다 (#457).

```
확인 창 2번 → Google 계정 선택
  │
  ▼
endUserSession()  ← 재인증 실패로 SDK가 로그아웃하거나 유저 문서가 지워져도
  │                  세션 만료로 처리하지 않게 먼저 끊음
  ▼
reauthenticateWithGoogle → refreshIdToken → Callable deleteAccount (재인증 후 5분 이내)
  │
  ├─ 성공, 또는 Auth 계정이 이미 없음 → 기기 정리 → 로그인 화면
  ├─ 실패, 유저 문서는 지워지고 Auth 계정은 남음 → 세션을 끊어 둔 채 같은 화면에서 다시 시도 (#904)
  └─ 그 밖의 실패 → startUserSession()으로 되돌리고 안내 (유저 문서가 지워진 뒤 다시 시도한 경우에는 세션을 끊어 둔 채 안내). 처리 중 기기의 로그인이 풀렸으면 실패 안내 대신 세션 만료로 처리 (3-4)
```

서버의 삭제 순서 (`functions/accountDeletion.js`). 모든 단계는 다시 실행해도 안전하고, 이미 지운 단계는 건너뛴다.

1. 내 화분과 학습 기록
2. 내 게시글과 그 글의 댓글·활동 기록·숨김 보관 문서
3. 내 활동 기록
4. 남의 글에 쓴 내 댓글 익명화
5. 남의 글에 남긴 좋아요, 북마크 제거
6. `studying/{uid}`
7. 내가 한 신고, 내가 보낸 제보 익명화
8. `nicknames`
9. `users/{uid}`와 남은 하위 컬렉션
10. 남의 차단 목록에 있는 나
11. Firebase Auth 계정 (마지막. 먼저 지우면 앱이 다시 호출할 수 없음)

익명화한 뒤 남는 값은 [DATA_MODEL.md](DATA_MODEL.md#회원-탈퇴-시-남는-데이터)에 있다.

#### EnsureCurrentUser 가드

`currentUser`가 필요한 UseCase는 대부분 실행 전 `EnsureCurrentUserUseCase`를 호출해 세션이 살아 있는지 확인한다. ViewModel이 직접 부르기도 한다. 차단 목록 구독은 유저가 없으면 만료를 알리지 않고 빈 목록을 내보낸다.

- `currentUser != null` → 계속 실행
- `currentUser == null` → `notifySessionExpired()`로 만료를 알리고 `AppError.UnknownUser` 반환 → 로그인 화면 이동 + 만료 안내

### 2-2. 학습 시스템

```
홈 [공부 시작] → StudyingScreen
  │
  ├─ 진입 → 로컬 DataStore에 세션 백업 저장
  │         + 학습 목표 입력 창 (선택, 최대 10개 × 100자)
  │           · 입력하는 동안 타이머 정지, 공부 중 표시 등록 안 함
  │           · 자주 쓰는 목표 불러오기: 화분의 goalPresets, 캐시 우선
  │
  ├─ 시작·재개 → studying/{uid} 공부 중 표시 등록, 포그라운드 서비스 시작
  │
  ├─ 진행 중
  │   ├─ 30초마다 → 로컬 백업의 학습 시간 갱신
  │   ├─ 10분마다 → studying/{uid} 다시 쓰기 (같은 대분류 학습자에게 표시)
  │   └─ 24시간 도달 → 자동 일시정지 + 안내 (#623)
  │
  ├─ 일시정지 → 바로 로컬 백업, 10초 뒤 studying/{uid} 삭제 (화면이 안 보이면 바로)
  │
  └─ [학습 종료] → 목표 확인 창 → [종료]
       │
       ├─ StudySessionController.finish(): 타이머 정리, 종료 상태로 로컬 백업, studying/{uid} 삭제 요청
       └─ FinishStudyingUseCase: batch 하나 (#453)
            ├─ logs/{sessionId} 생성 (rewardStatus = "pending")
            ├─ pots: 누적 학습 시간, 최근 학습 시각, 마지막 세션 ID
            └─ users: 총 학습 시간, 마지막 세션의 종료 시각·화분 ID·세션 ID
                 │
                 ├─ 저장됨 → 로컬 백업 삭제 → 결과 화면
                 ├─ 오프라인 등으로 미확인 → 로컬 백업 유지 → 결과 화면
                 ├─ 저장할 수 없다고 확인된 기록 (삭제·완료된 화분, 시작한 지 7일 경과, 마지막으로 저장한 기록이 끝나기 전에 시작한 기록 등) → 로컬 백업 삭제 → 안내
                 └─ 그 밖의 실패 (사유를 알 수 없는 규칙 거부 포함) → 로컬 백업 유지 → 안내 (홈 복구 창에서 다시 저장)

서버: logs 생성 → grantStudyReward 트리거 → 보상 지급 (2-6)
```

- **세션 ID가 기록의 문서 ID다.** 같은 세션을 여러 번 보내도 기록은 하나만 생긴다
- **`StudySessionController`** (싱글톤)가 세션 상태를 들고 있고, 학습 화면·알림 버튼·타이머 서비스가 모두 이것을 부른다. 화면을 벗어나도 세션이 이어진다 (#883)
- **`StudyingTimerService`** 는 타이머가 도는 동안만 떠 있는 포그라운드 서비스다 (타입 `specialUse`). 알림에서 일시정지·재생할 수 있고, 일시정지하면 서비스는 멈추고 재생 버튼이 있는 알림만 남는다. 이 알림은 30분 뒤 사라진다. 24시간에 도달해 멈추면 재생 버튼이 없는 도달 안내 알림을 띄운다
- 로컬 백업은 화면이 가려질 때와 학습 목표를 바꿀 때도 저장한다. 앱이 꺼졌다가 다시 켜졌을 때 학습 화면이 복원되거나 학습 알림으로 돌아오면 이 백업으로 이어서 공부하고, 홈으로 들어오면 복구 창에서 저장하거나 폐기한다. 시작한 지 7일이 지난 세션은 저장할 수 없다 (#633)
- 앱이 강제 종료돼 남은 `studying` 문서는 예약 함수 `cleanUpStaleStudying`이 지운다

### 2-3. 커뮤니티 시스템

| 동작 | 앱이 하는 쓰기 | 서버(트리거) |
|------|---------------|-------------|
| 게시글 작성 | batch: `posts` + `activities`(게시물) | - |
| 게시글 수정 | `posts`의 제목·본문·태그(공유 글은 제외)·`updatedAt`, 이어서 작성자의 게시물 활동 기록 제목 | - |
| 게시글 삭제 | batch: 댓글 + 게시글, 이어서 작성자 본인의 게시물·댓글 활동 기록 | `onPostDeleted`: 그 글에 남은 활동 기록 전부와 숨김 보관 문서 삭제 (#980) |
| 댓글 작성 | batch: `comments` + `activities`(댓글) | 댓글 수를 세어 `commentCount`에 저장 (#528) |
| 댓글 수정 | batch: `comments` + 활동 기록의 댓글 내용 | - |
| 댓글 삭제 | 트랜잭션: 댓글 + 활동 기록 (본인 댓글만 삭제 가능) | 댓글 수 다시 세기, 숨김 보관 문서 삭제 |
| 좋아요·북마크 | 트랜잭션: 목록과 개수, 이어서 활동 기록 생성·삭제 | - |
| 신고 | batch: `reports` + 대상의 `reportCount` +1 | `onReportWritten`: 신고 수를 다시 세고 5건 이상이면 숨김 (#635) |
| 차단·해제 | `users/{uid}/blocks/{blockedUid}` 생성·삭제 | - |

- **글 목록**: 최신순 커서 페이지네이션. 태그와 "공유글만 보기"는 서버 쿼리로 거른다
- **검색**: 지금 고른 태그·공유 조건에 맞는 글을 서버에서 모두 받은 뒤, 앱에서 제목·본문에 검색어가 들어 있는 글만 남긴다 (영문 대소문자 무시). 조건이 그대로면 60초 동안은 검색어를 바꾸거나 지웠다 입력해도 받아 둔 글을 다시 쓴다. 당겨서 새로고침하면 바로, 새 글을 등록하면 다음에 검색어를 바꿀 때 다시 받는다. 오프라인에서 받은 결과는 다시 쓰지 않는다 (#837)
- **숨김**: 숨긴 글의 원래 내용은 작성자만 읽을 수 있는 `moderation`으로 옮기고 공개 문서는 비운다. 신고로 숨긴 글은 신고를 기각해 5건 미만이 되면 되돌린다. 운영진이 콘솔에서 직접 숨길 수도 있으며, 이때는 직접 풀 때까지 숨김을 유지한다. 운영 방법은 [MODERATION.md](MODERATION.md)
- **차단**: 데이터는 그대로 두고 내 화면에서만 차단한 사용자의 글·댓글을 뺀다 (#660). 차단 목록을 받지 못하면 글 대신 다시 시도 안내를 보여 준다 (#873)
- **욕설 검사**: 게시글을 올리거나 수정할 때 앱이 검사해 막는다 (#891)
- **프로필 변경**: 예전 글·댓글과 공부 중 표시에 복사된 닉네임·이미지는 `syncProfileOnUserUpdate`가 새 값으로 맞춘다 (#670)
- **제보**: 마이페이지의 버그 제보·개선 사항 제안은 `feedbacks`에 문서를 만든다. 앱은 읽지 못하고 운영진이 콘솔에서 확인한다

### 2-4. 화분 성장 시스템

```
학습 저장 → pots.potTotalStudyingTime 증가
  │
  ▼
홈: 다음 레벨의 필요 학습 시간을 채웠는지 확인 (CheckLevelUpConditionUseCase). 재료는 레벨업 창에서 확인
  │
  ▼
[레벨업] → LevelUpDialog (필요 재료·학습 시간, 보유량)
  │
  ├─ 조건 부족 → 레벨업할 수 없음
  └─ 확인 → LevelUpPotUseCase → batch 하나 (#456)
       ├─ pots.potLevel +1
       └─ users.item 재료 차감, lastLevelUpPotId
            │
            ▼
서버: unlockProfileLevelOnPotLevelUp → 프로필 이미지 해금
```

- 레벨은 누적 시간에서 계산하지 않고 `pots.potLevel`에 저장한 값이다. 시간을 채워도 자동으로 오르지 않고, 사용자가 홈에서 레벨업해야 한다
- 학습 기록을 지워 누적 시간이 줄어도 레벨은 내려가지 않는다
- 화분 그림은 화분 종류와 레벨로 정한다 ([POT_TYPES.md](POT_TYPES.md))
- 화분 종류·레벨별 조건은 [PRD의 레벨업 요구 조건](PRD.md#레벨업-요구-조건)에 있다

### 2-5. 출석체크 시스템

```
홈 → AttendanceCheckDialog
  │   · 상단바 출석 아이콘을 누르거나, 오늘 출석이 남아 있으면 자동으로 열림 (이번 달 28번을 채웠으면 열리지 않음)
  │   · 열릴 때 오늘 출석이 남아 있고 온라인이면 준비 요청을 보냄 (아래 설명)
  │
  ▼ [출석하기]
  ├─ 오프라인 → 요청하지 않고 안내
  │
  ▼ Callable checkAttendance (#531)
서버가 서버 시각 + 9시간으로 KST 날짜(yyyy-MM-dd)를 만들고 lastCheckedDate와 비교
  ├─ 같은 달에 28번 출석함 → MONTH_COMPLETED, 쓰지 않음
  ├─ 오늘 이미 출석 → ALREADY_CHECKED, 쓰지 않음
  ├─ 달이 바뀜 → 출석 횟수 1로 다시 시작
  └─ 그 외 → 출석 횟수 +1
       │
       ▼ 트랜잭션 하나로 판정 + 기록 + 보상
       ├─ users.dailyCheckThisMonth
       └─ 골드 또는 성장 아이템 (보상이 있는 칸만)

응답
  ├─ SUCCESS → 출석판 갱신 + 보상 창 (보상이 있는 칸만)
  ├─ ALREADY_CHECKED, MONTH_COMPLETED → 버튼 완료 표시 + 안내
  └─ 연결 끊김, 20초 동안 응답 없음 → 네트워크 안내 (출석판은 users 문서 구독 값으로 갱신)
```

- 준비 요청(`checkAttendance`에 `warmUp: true`, #1027): 쉬던 함수 서버가 켜지는 시간(콜드 스타트)을 줄이려고 미리 부른다. 서버는 로그인 확인 뒤 `users` 문서를 한 번 읽기만 하고 출석은 처리하지 않는다
  - 앱은 결과를 기다리지 않고, 실패해도 알리지 않는다. 보낸 지 1분 안에는 창을 다시 열어도 보내지 않는다
  - `warmUp`을 모르는 예전 함수는 이 요청도 출석으로 처리한다. **함수를 앱보다 먼저 배포하고, 새 앱이 나간 뒤에는 예전 함수로 되돌리지 않는다**
- 세 결과 모두 서버 시각(`serverTimeMs`)을 담아 온다. 앱은 이후 출석의 "오늘"을 서버 시각 + 응답 뒤 흐른 시간으로 계산한다 (#882)
- 칸별 보상은 [PRD의 출석 보상표](PRD.md#출석-보상표)에 있다

### 2-6. 아이템 · 보상 · 상점 시스템

```
학습 완료 보상 (트리거 grantStudyReward, #453)
  ├─ logs 문서가 서버에 생기면 실행 → 오프라인에서 저장한 기록은 연결된 뒤 지급
  ├─ 트랜잭션: rewardStatus가 "pending"일 때만 지급 → "granted" 또는 "none"(1시간 미만)
  │   └─ 세션 시간에 맞는 티어 하나의 아이템 + 보너스박스를 users.item에 더함
  ├─ 앱: 결과 화면에서 지급 결과 표시. 보지 못한 보상은 홈에서 모아 한 번에 표시
  └─ 재시도가 끝나도 남은 "pending"은 retryPendingStudyRewards가 하루 한 번 다시 지급

보너스박스 개봉 (Callable openBonusBoxes, #454)
  ├─ 홈의 보너스박스 칸 탭 → 수량 선택 → "보너스 박스 N개를 개봉할까요?" 재확인 (#885)
  │   ├─ 취소 → 수량 선택 창으로
  │   └─ 예 → 함수 호출
  ├─ 트랜잭션: 보유량 확인 → 서버 추첨 → 박스 차감, 아이템·골드 지급
  │   + boxOpenings/{requestId}에 결과 저장
  ├─ 같은 requestId로 다시 부르면 다시 추첨하지 않고 이전 결과 반환
  └─ 한 번에 최대 100개

상점 (홈 상단바 상점 아이콘 → ShopScreen, #890)
  ├─ 구매 → Callable purchaseShopItem
  │   └─ 트랜잭션: 골드·보유 상한·가진 종류·판매 기간 확인
  │      → 골드 차감 + 재료 증가 또는 ownedPotTypes 추가
  │      + shopPurchases/{requestId}에 기록 (같은 requestId는 한 번만)
  ├─ 오늘의 무료 골드 → Callable claimDailyGold (KST 기준 하루 한 번)
  └─ 골드·보유 수는 users 문서 구독으로 화면에 반영
```

- 골드를 얻는 곳은 보너스박스, 출석, 상점의 오늘의 무료 골드다
- 성장 아이템은 종류별로 9,999개까지 가질 수 있다. 보상으로 넘치는 양은 버리고, 상점은 넘는 구매를 거절한다 (#886)
- 티어별 보상, 확률, 가격은 [PRD의 G절](PRD.md#g-보상--gold--상점)에 있다

### 2-7. Cloud Functions 목록

`functions/index.js`가 내보내는 함수 18개다. 모두 `asia-northeast3`(서울)에서 실행한다.

**Firestore 트리거** (모두 실패하면 재시도)

| 함수 | 실행 시점 | 하는 일 |
|------|----------|---------|
| `grantStudyReward` | 학습 기록 생성 | 학습 완료 보상 지급 |
| `unlockProfileLevelOnPotLevelUp` | 화분 수정 (레벨이 올랐을 때) | 프로필 이미지 해금 레벨 갱신 |
| `onPotDeleted` | 화분 삭제 | 화분의 학습 기록 삭제 |
| `syncProfileOnUserUpdate` | 유저 수정 (닉네임·이미지가 바뀌었을 때) | 글·댓글·공부 중 표시에 복사된 프로필 갱신 |
| `syncCommentCountOnCreate` | 댓글 생성 | 댓글 수 다시 세기 |
| `syncCommentCountOnDelete` | 댓글 삭제 | 댓글 수 다시 세기 |
| `onPostDeleted` | 게시글 삭제 | 그 글의 활동 기록과 숨김 보관 문서 삭제 |
| `onReportWritten` | 신고 생성·수정·삭제 | 신고 수 다시 세기, 5건 이상이면 숨김, 신고로 숨긴 글이 5건 미만이 되면 되돌림 |
| `onPostHiddenChanged` | 게시글 수정 (`isHidden`이 바뀌었을 때) | 원래 내용 옮기기 또는 되돌리기 |
| `onCommentHiddenChanged` | 댓글 수정 (`isHidden`이 바뀌었을 때) | 원래 내용 옮기기 또는 되돌리기 |
| `cleanUpModerationOnCommentDelete` | 댓글 삭제 | 그 댓글의 숨김 보관 문서 삭제 |

**Callable** (App Check 강제, 자동 재시도 없음)

| 함수 | 하는 일 |
|------|---------|
| `checkAttendance` | 출석 판정과 보상 지급, 준비 요청 응답 (2-5) |
| `openBonusBoxes` | 보너스박스 추첨과 지급 |
| `purchaseShopItem` | 상점 구매 |
| `claimDailyGold` | 오늘의 무료 골드 지급 |
| `deleteAccount` | 회원 탈퇴 |

**예약** (실패해도 재시도하지 않고 다음 실행에서 처리)

| 함수 | 주기 | 하는 일 |
|------|------|---------|
| `retryPendingStudyRewards` | 매일 04:00 (KST) | 만든 지 25시간이 지나도 "pending"인 학습 보상 다시 지급 |
| `cleanUpStaleStudying` | 10분마다 | 25분 넘게 갱신되지 않은 `studying` 문서 삭제 |

- 이벤트는 두 번 이상 전달될 수 있어 모든 트리거는 여러 번 실행돼도 결과가 같게 만든다
- 배포는 개발 프로젝트에서 확인한 뒤 운영 프로젝트에 한다 ([FIREBASE_PROJECTS.md](FIREBASE_PROJECTS.md#서버-배포-순서))
- 로컬 실행과 테스트는 [FIREBASE_EMULATOR.md](FIREBASE_EMULATOR.md)에 있다

### 2-8. 서버 보호

- **App Check**: 앱 밖에서 보낸 요청을 거부한다 (#608). Callable 함수는 코드 옵션(`enforceAppCheck: true`)으로, Firestore는 콘솔에서 강제한다. 개발·운영 프로젝트 모두 켜져 있다. 디버그 빌드는 토큰을 등록해야 한다 ([APP_CHECK.md](APP_CHECK.md))
- **백업**: 운영 Firestore의 매일 백업과 특정 시점 복구 설정·복원 절차는 [FIRESTORE_BACKUP.md](FIRESTORE_BACKUP.md)에 있다

---

## 3. 예외 처리 아키텍처

### 3-1. Result<T> 패턴

```
sealed class Result<out T>
├── Success<T>(val data: T)
└── Failure(val error: AppError)

확장 함수:
├── onSuccess { data -> ... }     // 성공 시 실행
├── onFailure { error -> ... }    // 실패 시 실행
├── map { transform(data) }       // 데이터 변환
└── getOrNull()                   // T? 반환
```

### 3-2. 예외 전파 경로

```
DataSource (Firebase 호출)
  │ 순수 통신 — Firebase 예외는 그대로 throw (오프라인에서 글 목록이 비었거나 로그인 정보가 없으면 AppError를 직접 던짐)
  │
  ▼
Repository
  │ safeRunCatching { } → 외부 예외를 AppError로 변환
  │ .fold(onSuccess → Result.Success, onFailure → Result.Failure)
  │
  ▼
UseCase
  │ 비즈니스 검증 실패 → Result.Failure(AppError.Custom(...))
  │ Repository 실패 → 그대로 전파
  │
  ▼
ViewModel
  │ onFailure → 토스트 이벤트 발송 (error.message)
  │
  ▼
UI
  │ 토스트 / 다이얼로그 표시
  │ error.message 사용
```

### 3-3. AppError 분류 및 대응

메시지는 기본값이고, 만드는 쪽에서 다른 문구를 넣기도 한다.

| 에러 타입 | 기본 메시지 | 발생하는 경우 |
|-----------|--------|------------|
| `Network` | 인터넷 연결이 원활하지 않아요. 네트워크를 확인해주세요. | 연결 끊김, 응답 시간 초과 |
| `Auth` | 요청을 확인하지 못했어요. 앱을 다시 실행하거나 다시 로그인해 주세요. | 함수가 `UNAUTHENTICATED`로 거부 (로그인 문제 또는 App Check 거부), 로그인 정보 오류 |
| `UnknownUser` | 사용자 정보를 가져오지 못했어요. 다시 로그인해 주세요. | 현재 유저 없음. 세션 만료 안내가 함께 나감 |
| `Server` | 서버에 오류가 발생했어요. | 함수 내부 오류 등 |
| `Unknown` | 알 수 없는 오류가 발생했어요. | 분류하지 못한 예외 |
| `Upload` | 저장에 실패했어요. | Firestore 쓰기 실패 |
| `Local` | 로컬 저장 실패 | DataStore 읽기·쓰기·삭제 실패, 갤러리 저장 실패 |
| `Permission` | 권한이 없어요. | 보안 규칙 거부 |
| `NicknameTaken` | 사용 중인 닉네임이에요. | 닉네임 중복 |
| `NicknameInvalid` | (사유별 문구) | 닉네임 형식 검사 실패 |
| `RequiredConsentMissing` | 필수 항목에 동의해 주세요. | 첫 로그인에서 필수 동의 누락 |
| `InsufficientItems` | 아이템이 부족해요. | 레벨업 재료 부족 |
| `AccountNotFound` | 이미 탈퇴 처리된 계정이에요. | 탈퇴 중 Auth 계정이 이미 없는 것을 확인함 (탈퇴 완료로 처리) |
| `AccountDeletionIncomplete` | 탈퇴를 끝내지 못했어요. 다시 시도해주세요. | 유저 문서는 지워졌고 Auth 계정은 남음 (#904) |
| `Custom` | (직접 지정) | 그 밖의 안내, 서버 함수가 보낸 문구 |
| `Debug` | (직접 지정) | 사용자에게 보여 주지 않는 오류 |

### 3-4. SessionExpiredEvent 구조

```
만료를 알리는 곳                          SessionExpiredEvent           MainActivity
├─ UserRepository의 세션 구독      ──▶  Channel<SessionExpiredReason> ──▶ event 수집
└─ EnsureCurrentUserUseCase             (BUFFERED)                      (화면이 STARTED일 때)
```

| 사유 | 알리는 경우 | 안내 |
|------|------------|------|
| `USER_NOT_FOUND` | 유저 문서가 삭제됨, 기기의 로그인이 풀림(서버에서 계정이 삭제된 경우 등), 현재 유저 없이 화면 진입·UseCase 실행 | 로그인한 유저의 정보를 찾을 수 없어요. 다시 로그인해 주세요. |
| `DUPLICATE_LOGIN` | 다른 기기에서 로그인함 | 다른 기기에서 로그인되었어요. 보안을 위해 자동 로그아웃돼요. |

MainActivity는 학습 타이머 정리 → `signOutUseCase()` → 로그인 화면 이동 → 안내 창 순서로 처리한다. 이미 로그인 화면이면 무시한다.

- 앱 프로세스가 종료됐다가 돌아와 이전 화면을 복원해야 하는데 자동 로그인이 되지 않으면, 이 경로가 아니라 `SplashViewModel`이 만료 안내를 띄우고 로그인 화면에서 시작한다 (#626)
- `Channel`을 써서 화면이 없는 동안 생긴 이벤트도 다음 수집 때 한 번 전달된다
- 앱 화면만 종료된 상태에서 감지한 만료는 `UserRepository`가 사유를 남겨 두고, 다음 자동 로그인이 `SessionExpired`로 이어받는다 (#509)
- `SessionExpiredEvent`(Data) 하나가 `SessionExpiredNotifier`와 `SessionExpiredObserver`(Domain) 두 인터페이스를 구현하며, Hilt가 같은 싱글톤을 넣어 준다

---

## 관련 문서

| 문서 | 경로 |
|------|------|
| PRD | [docs/PRD.md](PRD.md) |
| User Flow | [docs/USER_FLOW.md](USER_FLOW.md) |
| 화면명세 | [docs/SCREEN_SPEC.pdf](SCREEN_SPEC.pdf) |
| 데이터 모델 | [docs/DATA_MODEL.md](DATA_MODEL.md) |
