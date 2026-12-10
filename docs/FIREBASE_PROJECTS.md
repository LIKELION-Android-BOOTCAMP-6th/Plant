# 개발·운영 Firebase 프로젝트 분리

> debug 빌드는 **개발 프로젝트**, release 빌드는 **운영 프로젝트**에 붙는다 (#846).
> 개발·테스트 데이터가 실제 사용자 데이터와 섞이지 않게 하고, 규칙·함수를 운영에 올리기 전에 개발 프로젝트에서 먼저 확인한다.

| | 개발 | 운영 |
|---|---|---|
| Firebase 프로젝트 ID | `plant-dev-9df02` (표시 이름 Plant dev) | `plant-82b09` (표시 이름 Plant) |
| `.firebaserc` 별칭 | `dev` (기본값 `default`도 이 프로젝트) | `prod` |
| 앱 빌드 | debug | release |
| 패키지명 (`applicationId`) | `com.a32b.plant.dev` | `com.a32b.plant` |
| 기기에 보이는 앱 이름 | Plant Dev | Plant |
| `google-services.json` 위치 | `app/src/debug/google-services.json` | `app/src/release/google-services.json` |
| CI 시크릿 | `GOOGLE_SERVICES_JSON_DEV` | 없음 (CI는 debug만 빌드) |

- 패키지명이 달라서 한 기기에 두 앱을 같이 설치할 수 있다. 로그인 상태·로컬 백업(DataStore) 같은 앱 데이터도 따로 저장된다
- `google-services.json`은 두 파일 모두 `.gitignore`(`app/src/*/google-services.json`)에 있어 커밋되지 않는다. 팀 채널로 받는다
- google-services 플러그인은 빌드 타입 폴더(`app/src/debug/` 등)의 파일을 `app/` 바로 아래 파일보다 먼저 쓴다. `app/google-services.json`이 남아 있어도 위 두 파일이 있으면 쓰이지 않는다
- 앱 코드에서 실행 중인 패키지명이 운영과 달라 문제가 되는 곳은 Play 스토어 상세 화면 열기(업데이트 안내, `openPlayStoreDetails`) 한 곳이다. debug에서도 운영 패키지 주소를 열도록 `BuildConfig.PLAY_STORE_APPLICATION_ID`를 쓴다

## 팀원이 처음 받을 때 (PC마다 한 번)

1. 개발용 `google-services.json`을 받아 `app/src/debug/google-services.json`에 넣는다
2. release를 빌드할 사람만 운영용 파일을 `app/src/release/google-services.json`에 넣는다 (예전 위치 `app/google-services.json`에 있던 파일을 옮기면 된다)
3. 이 PC의 debug SHA-1을 **개발 프로젝트**의 Android 앱(`com.a32b.plant.dev`)에 등록한다
   - SHA-1 확인: `./gradlew :app:signingReport` → `Variant: debug`의 `SHA1`
   - 등록하지 않으면 Google 로그인이 실패한다
   - 등록한 뒤 `google-services.json`을 다시 받지 않아도 된다. 앱이 로그인에 쓰는 값은 웹 클라이언트 ID(`default_web_client_id`)이고 SHA-1 목록은 앱에 들어가지 않는다 ([API_KEY_OAUTH.md](API_KEY_OAUTH.md#새-팀원새-pc가-생기면) 2번과 같은 이유)
4. App Check 디버그 토큰을 **개발 프로젝트**에 등록한다 ([APP_CHECK.md](APP_CHECK.md#디버그-토큰-등록-팀원마다-기기마다)). 토큰은 프로젝트마다 따로 등록한다

`app/src/debug/google-services.json`이 없으면 debug 빌드가 `app/google-services.json`(운영)을 찾아 쓰다가 `No matching client found for package name 'com.a32b.plant.dev'` 오류로 실패한다.

## 서버 배포 순서

규칙·색인·함수·Hosting은 **개발 프로젝트에 먼저 배포해 확인한 뒤** 운영에 배포한다.

```bash
# 1) 지금 어느 프로젝트를 보고 있는지 확인 (배포 전 매번)
firebase use

# 2) 개발 프로젝트에 배포
firebase deploy --only firestore:rules,firestore:indexes --project dev
firebase deploy --only functions --project dev --force

# 3) debug 빌드로 확인한 뒤 운영 프로젝트에 배포
firebase deploy --only firestore:rules,firestore:indexes --project prod
firebase deploy --only functions --project prod --force
```

- **`--project`를 항상 붙인다.** 붙이지 않으면 `firebase use`로 고른 프로젝트(고른 적이 없으면 `.firebaserc`의 `default`, 즉 개발 프로젝트)에 배포된다. 별칭(`dev`·`prod`)과 프로젝트 ID 모두 쓸 수 있다
- `default`를 개발 프로젝트로 둔 이유: `--project` 없이 실수로 배포해도 운영이 아니라 개발 프로젝트에 가게 하려는 것이다. 단 아래 경우는 운영으로 갈 수 있어 1)의 확인이 필요하다
  - `firebase use prod`(또는 프로젝트 ID)를 실행한 적이 있는 폴더: 그 PC·그 폴더에서는 그 선택이 계속 남는다. 운영 작업이 끝나면 `firebase use dev`로 되돌린다
  - 이 변경이 들어가지 않은 브랜치(예: release 머지 전의 main): 그 브랜치의 `.firebaserc` 기본값은 운영(`plant-82b09`)이다
- `functions/package.json`의 `npm run deploy`(`firebase deploy --only functions`)도 `--project`가 없어 위 규칙을 따른다
- 함수 배포에는 `--force`를 붙인다. 실패 시 재시도하는 트리거 함수가 있어, 붙이지 않으면 CLI가 `Pass the --force option to deploy functions with a failure policy`로 멈춘다
  - ⚠️ `--force`는 **지금 폴더의 코드에 없는 함수를 묻지 않고 삭제**하기도 한다 (`firebase deploy --help`: "delete Cloud Functions missing from the current working directory and bypass interactive prompts"). 운영 배포는 배포할 함수가 모두 들어 있는 최신 브랜치에서 한다
- 프로젝트에 함수를 처음 배포하면 권한이 아직 퍼지지 않아 일부가 실패할 수 있다. 몇 분 뒤 같은 명령을 다시 실행한다 (개발 프로젝트에서 실제로 겪은 내용은 아래 "개발 프로젝트 설정 현황"의 Functions 배포 행)
- 함수 리전은 `asia-northeast3`로 고정이다 (`functions/index.js`의 `setGlobalOptions`). Firestore 트리거는 DB와 같은 지역이어야 하므로 개발 프로젝트 Firestore도 `asia-northeast3`에 만든다
- 에뮬레이터 테스트(`functions`·`rules-test`의 `npm test`)는 `--project demo-plant`라 두 프로젝트 어디에도 접속하지 않는다

## 개발 프로젝트 설정 현황

2026-12-10 기준. 콘솔 작업은 프로젝트 소유자가 한다.

| 항목 | 상태 | 비고 |
|---|---|---|
| 프로젝트 생성 (`plant-dev-9df02`) | 완료 | Google 애널리틱스 연결 없음 (Firebase Management API `analyticsDetails`가 404) |
| 요금제 Blaze | 완료 | 무료 체험 크레딧 사용 중 (만료 2027-02-04). Cloud Functions 배포에 Blaze 필요 |
| 예산 알림 | 미완료 | 체험 크레딧이 끝나면 실제 결제 수단으로 청구된다. 알림은 청구를 막지 않고 알리기만 한다 |
| Android 앱 등록 (`com.a32b.plant.dev`) | 완료 | |
| Authentication Google 로그인 | 완료 | |
| debug SHA-1 등록 | 진행 중 | 1대 등록. 나머지 팀원 PC마다 추가 ("팀원이 처음 받을 때" 3번) |
| Firestore 생성 (`asia-northeast3`, Standard) | 완료 | 위치는 생성 후 바꿀 수 없다. 개발용이라 백업·PITR·삭제 보호는 꺼 둠 |
| 규칙·색인 배포 | 완료 (2026-12-10) | `firebase deploy --only firestore:rules,firestore:indexes --project dev` |
| Functions 배포 | 완료 (2026-12-10) | `firebase deploy --only functions --project dev --force`. `--force` 없이 실행하면 위 재시도 확인 오류로 함수를 만들기 전에 멈춤. `--force`로 처음 배포했을 때는 2개(`checkAttendance`, `deleteAccount`)만 성공하고 8개가 실패함: Firestore 트리거 5개는 Eventarc 서비스 에이전트 권한 오류(`Permission denied while using the Eventarc Service Agent`), `openBonusBoxes`와 예약 함수 2개는 `Build failed ... An unexpected error occurred`(원인 미확인). 4분 뒤 다시 배포해 8개 모두 성공. 이미지 정리 정책(1일)은 CLI가 자동 설정 |
| 시작 데이터: `Tags` 컬렉션 | 완료 (2026-12-10) | 운영 `Tags` 32개를 같은 문서 ID로 복사 (Firestore REST API, Firebase CLI 로그인 계정). 운영에서 태그를 바꾸면 개발에도 따로 반영해야 한다 |
| 시작 데이터: `config/app` | 미완료 | 강제 업데이트 설정 ([FORCE_UPDATE.md](FORCE_UPDATE.md)). 없어도 앱은 기존 흐름으로 동작. 강제 업데이트를 debug 빌드로 확인할 때는 운영이 아니라 이 프로젝트에 넣는다 |
| App Check 앱 등록·디버그 토큰 | 미완료 | Firestore 강제는 프로젝트마다 콘솔에서 켜지만, 함수 강제(`enforceAppCheck`, #608)는 코드라 이 프로젝트에도 같이 배포된다. 그래서 #608 함수 강제를 배포하기 **전에** 끝내야 debug 빌드의 Callable 함수가 거부되지 않는다 ([APP_CHECK.md](APP_CHECK.md)) |
| API 키 앱 제한 | 미완료 | 개발 프로젝트의 Android 키에 `com.a32b.plant.dev` + 팀원 SHA-1 ([API_KEY_OAUTH.md](API_KEY_OAUTH.md) 방식) |
| CI 시크릿 `GOOGLE_SERVICES_JSON_DEV` | 완료 | 예전 시크릿 `GOOGLE_SERVICES_JSON`은 이 변경이 main까지 머지된 뒤 삭제한다 (그 전까지 main의 워크플로가 씀) |

## 실기기 확인 (2026-12-10, Z Flip 3 Android 15)

debug 빌드(`com.a32b.plant.dev`)를 설치해 Google 로그인 → 닉네임 → 화분 만들기 → 약 5분 공부 → 출석체크를 했다.

| 확인 항목 | 결과 | 확인 방법 |
|---|---|---|
| 한 기기에 두 앱 | 같이 설치됨. 기존 `com.a32b.plant`(develop 디버그판)는 그대로 남음 | `pm list packages --user 0 -i com.a32b.plant` |
| 앱 이름·패키지 | debug APK는 `com.a32b.plant.dev` / "Plant Dev", release APK는 `com.a32b.plant` / "Plant". 아이콘은 바꾸지 않아 이름으로만 구분 | `aapt dump badging` |
| Google 로그인 | 성공 (개발 프로젝트 웹 클라이언트 ID, SHA-1 1대 등록) | 개발 `users` 문서 생성 |
| 개발 Firestore 쓰기 | `users` 1, `nicknames` 1, `pots` 1, `logs` 1 (전에는 모두 0). 화분 태그 `mid_korean` 선택됨 (복사한 `Tags` 사용) | Firestore REST 개수 세기 |
| 운영 Firestore | `users` 22, `studying` 1, `pots` 28, `logs` 114, `posts` 26, `nicknames` 21로 설치 전(11:42Z)과 공부 기록 후(11:56Z)가 같음. 운영 Auth 사용자 수는 비교하지 않음(미확인) | 같은 방법 |
| Callable 함수 (출석) | 개발 `checkAttendance`가 응답, `dailyCheckThisMonth.count` = 1 | 개발 함수 로그·`users` 문서 |
| Firestore 트리거 (보상) | 개발 `grantStudyReward`가 실행되어 기록의 `rewardStatus`를 `pending` → `none`으로 바꿈 (약 5분이라 보상 구간 미달) | 함수 로그·`logs` 문서 |
| App Check | 개발 프로젝트에 App Check를 설정하지 않아 함수 로그에 `"app":"INVALID"` → 강제가 꺼져 있어 통과 (`Allowing request with invalid AppCheck token because enforcement is disabled`) | 개발 함수 로그 |

미확인: 박스·탈퇴 Callable, release 빌드의 실기기 동작(release는 Play 설치본으로만 확인하는 기기 정책), 다른 팀원 PC의 debug 빌드.

## 운영 프로젝트에서 그대로인 것

- release 빌드, Play 스토어 배포, Crashlytics(release에서만 수집), Play Integrity App Check
- 법률 문서 주소(`https://plant-82b09.web.app/...`)는 debug 빌드에서도 운영 Hosting 주소를 연다 (`LegalUrls`)
- 운영 데이터를 다루는 문서([FIRESTORE_BACKUP.md](FIRESTORE_BACKUP.md), [ACCOUNT_DELETION_REQUEST.md](ACCOUNT_DELETION_REQUEST.md), [LEGAL_HOSTING.md](LEGAL_HOSTING.md))의 firebase 명령은 `--project plant-82b09`를 명시한다. #846에서 빠져 있던 `FIRESTORE_BACKUP.md`의 `firestore:databases:list` 한 곳에 붙였고, "프로젝트가 하나뿐"·"`.firebaserc` 기본값이 운영"이라는 안내 문구를 고쳤다
- 강제 업데이트(`config/app`)를 debug로 확인하는 절차는 개발 프로젝트 기준으로 바꿨다 ([FORCE_UPDATE.md](FORCE_UPDATE.md))
