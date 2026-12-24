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
| CI 시크릿 | `GOOGLE_SERVICES_JSON_DEV` | 없음 (CI는 debug만 빌드. 예전 `GOOGLE_SERVICES_JSON`은 삭제함, 아래 설정 현황) |

- 패키지명이 달라서 한 기기에 두 앱을 같이 설치할 수 있다. 로그인 상태·로컬 백업(DataStore) 같은 앱 데이터도 따로 저장된다
- `google-services.json`은 두 파일 모두 `.gitignore`(`app/src/*/google-services.json`)에 있어 커밋되지 않는다. 팀 채널로 받는다
- google-services 플러그인은 빌드 타입 폴더(`app/src/debug/` 등)의 파일을 `app/` 바로 아래 파일보다 먼저 쓴다. `app/google-services.json`이 남아 있어도 위 두 파일이 있으면 쓰이지 않는다
- 앱 코드에서 실행 중인 패키지명이 운영과 달라 문제가 되는 곳은 Play 스토어 상세 화면 열기(업데이트 안내, `openPlayStoreDetails`) 한 곳이다. debug에서도 운영 패키지 주소를 열도록 `BuildConfig.PLAY_STORE_APPLICATION_ID`를 쓴다

## 팀원이 처음 받을 때 (PC마다 한 번)

1. 개발용 `google-services.json`을 받아 `app/src/debug/google-services.json`에 넣는다
2. release를 빌드할 사람만 운영용 파일을 `app/src/release/google-services.json`에 넣는다 (예전 위치 `app/google-services.json`에 있던 파일을 옮기면 된다)
3. 이 PC의 debug SHA-1을 **개발 프로젝트**의 Android 앱(`com.a32b.plant.dev`)에 등록한다
   - SHA-1 확인: `./gradlew :app:signingReport` → `Variant: debug`의 `SHA1`
   - 등록하지 않으면 Google 로그인이 실패한다 (운영 프로젝트에서 확인한 동작. 개발 프로젝트에서 등록 전에 로그인해 보지는 않았다)
   - 등록한 뒤 `google-services.json`을 다시 받지 않아도 된다. 앱이 로그인에 쓰는 값은 웹 클라이언트 ID(`default_web_client_id`)이고 SHA-1 목록은 앱에 들어가지 않는다 ([API_KEY_OAUTH.md](API_KEY_OAUTH.md#새-팀원새-pc가-생기면) 2번과 같은 이유)
   - 개발 프로젝트 Android 키에도 앱 제한이 걸려 있다(2026-12-11, 아래 "개발 프로젝트 설정 현황"). Google Cloud 콘솔(프로젝트 `plant-dev-9df02`) → 사용자 인증 정보 → Android 키의 애플리케이션 제한사항에 `com.a32b.plant.dev` + 같은 SHA-1을 추가한다. 빠뜨리면 그 PC의 debug 빌드는 Firebase Installations가 `403 PERMISSION_DENIED`를 받는다 (운영 프로젝트에서 확인한 동작, [API_KEY_OAUTH.md](API_KEY_OAUTH.md#새-팀원새-pc가-생기면) 3번)
4. 기기마다 App Check 디버그 토큰을 **개발 프로젝트**의 앱 `com.a32b.plant.dev`에 등록한다 ([APP_CHECK.md](APP_CHECK.md#디버그-토큰-등록-팀원마다-기기마다) 3번의 경로). 토큰은 프로젝트마다 따로 등록한다
5. 기기에 예전 debug 앱(`com.a32b.plant`, 이름 "Plant")이 남아 있으면 지운다
   - 패키지가 달라 새 debug 앱을 설치해도 그대로 남고, 계속 **운영 프로젝트**에 붙는다. 이름도 운영 앱과 같아 헷갈려 쓰면 운영에 테스트 데이터가 쌓인다
   - 같은 패키지의 Play 판(release)은 서명이 달라 이 앱이 남아 있는 동안 설치되지 않는다 (Android의 일반 동작, 기기로는 확인하지 않음)
   - 앱을 지우면 그 앱의 로그인 상태와 기기 안에 저장된 데이터도 함께 지워진다. 지우기 전에 그 앱에서 진행 중인 공부가 없는지 확인한다

`app/src/debug/google-services.json`이 없으면 debug 빌드가 실패한다.
- `app/google-services.json`(운영)이 남아 있으면 그 파일을 찾아 쓰다가 `No matching client found for package name 'com.a32b.plant.dev'`로 실패한다 (빌드로 확인)
- 2번처럼 옮겨서 그 파일도 없으면 파일을 못 찾았다는 오류(`File google-services.json is missing`, 플러그인 코드의 문구)가 난다 (빌드로는 확인하지 않음)

### #846이 들어가지 않은 브랜치를 빌드할 때

#846 전에 갈라져 develop을 아직 받지 않은 작업 브랜치는 debug 패키지가 `com.a32b.plant`다. (main에는 2026-12-17 #927로 들어갔다)
- 위 절차대로 준비한 PC에서 그 브랜치를 debug로 빌드하면, 플러그인이 `app/src/debug/`의 개발용 파일을 먼저 집는데 그 파일에는 `com.a32b.plant.dev`만 있어 `No matching client found for package name 'com.a32b.plant'`로 실패한다 (빌드로 확인하지 않음. 플러그인이 빌드 타입 폴더 파일 하나만 쓰는 동작에서 나온 결과)
- 작업 브랜치는 develop을 받으면(merge 또는 rebase) 해결된다
- 그 브랜치의 `.gitignore`에는 `app/src/*/google-services.json`이 없어, 두 파일이 untracked로 보인다. 그 브랜치에서는 이 두 파일을 커밋하지 않는다 (`git add -A`·`git add .` 주의)

## 서버 배포 순서

규칙·색인·함수는 **개발 프로젝트에 먼저 배포해 확인한 뒤** 운영에 배포한다.

법률 문서와 앱 이용 가이드 Hosting은 개발 프로젝트를 거치지 않고 [LEGAL_HOSTING.md](LEGAL_HOSTING.md) 절차대로 운영에 배포한다. 앱은 debug 빌드에서도 운영 Hosting 주소를 열어(`LegalUrls`, `GuideUrls`) 개발 프로젝트에 올려도 앱으로 확인할 방법이 없기 때문이다 (이슈 #846의 "규칙·색인·Functions·Hosting은 dev에 먼저 배포해 확인"과 다르게 정함).

```bash
# 1) 지금 어느 프로젝트를 보고 있는지 확인 (배포 전 매번)
firebase use

# 2) 개발 프로젝트에 배포
firebase deploy --only firestore:rules,firestore:indexes --project dev
firebase deploy --only functions --project dev

# 3) debug 빌드로 확인한 뒤 운영 프로젝트에 배포
firebase deploy --only firestore:rules,firestore:indexes --project prod
firebase deploy --only functions --project prod
```

- **`--project`를 항상 붙인다.** 붙이지 않으면 `firebase use`로 고른 프로젝트(고른 적이 없으면 `.firebaserc`의 `default`, 즉 개발 프로젝트)에 배포된다. 별칭(`dev`·`prod`)과 프로젝트 ID 모두 쓸 수 있다
- `default`를 개발 프로젝트로 둔 이유: `--project` 없이 실수로 배포해도 운영이 아니라 개발 프로젝트에 가게 하려는 것이다. 단 아래 경우는 운영으로 갈 수 있어 1)의 확인이 필요하다
  - `firebase use prod`(또는 프로젝트 ID)를 실행한 적이 있는 레포: 선택은 실행한 폴더가 아니라 `firebase.json`이 있는 폴더(레포 루트) 기준으로 그 PC에 저장된다(`functions/` 안에서 실행해도 같다). 그래서 그 레포와 그 아래 폴더(예: 메인 폴더 안에 만든 worktree)에서 그 선택이 계속 남는다 (CLI가 상위 폴더로 올라가며 선택을 찾는다)
    - 운영 작업이 끝나면 고를 때와 같은 폴더(메인 폴더 또는 worktree)에서 `firebase use dev`로 되돌린다. worktree에도 `firebase.json`이 있어 worktree에서 고른 선택은 worktree 기준으로 따로 저장되므로, worktree에서 되돌려도 메인 폴더의 선택은 그대로다 (firebase-tools 15.34.0 `lib/detectProjectRoot.js`·`lib/commands/use.js`, 실행으로는 확인하지 않음)
  - 이 변경이 들어가지 않은 브랜치(예: #846 전에 갈라져 develop을 받지 않은 작업 브랜치): 그 브랜치의 `.firebaserc` 기본값은 운영(`plant-82b09`)이다
- `functions/package.json`의 npm 스크립트 `deploy`(`firebase deploy --only functions`), `logs`(`firebase functions:log`), `shell`(`firebase functions:shell`, `start`도 이것을 실행), `serve`(`firebase emulators:start --only functions`)도 `--project`가 없어 위 규칙을 따른다. 예를 들어 고른 프로젝트가 없는 폴더에서 운영 함수 로그를 보려고 `npm run logs`를 실행하면 개발 프로젝트 로그가 나온다. 운영 로그는 `firebase functions:log --project prod`처럼 프로젝트를 붙여 본다. `serve`의 주의점은 [FIREBASE_EMULATOR.md](FIREBASE_EMULATOR.md)의 `--project demo-plant` 항목과 같다
- 함수 배포에 `--force`를 기본으로 붙이지 않는다. `--force`는 **지금 폴더의 코드에 없는 함수를 묻지 않고 삭제**하기도 한다 (`firebase deploy --help`: "delete Cloud Functions missing from the current working directory and bypass interactive prompts"). 운영 배포는 배포할 함수가 모두 들어 있는 최신 브랜치에서 한다
  - 실패 시 재시도하는 트리거 함수를 **새로** 만들거나, 이미 있는 함수에 재시도를 **새로** 켜는 배포(프로젝트에 처음 배포할 때 등)에서는 CLI가 확인을 받는다. 이미 재시도로 배포된 함수만 있으면 묻지 않는다 (firebase-tools 15.34.0 `lib/deploy/functions/prompts.js`)
    - 입력을 받을 수 있는 터미널이고 AI 도구 환경 변수(`CLAUDECODE`, `CURSOR_TRACE_ID` 등)가 없으면 계속할지 묻는다
    - 그 밖의 실행(스크립트, AI 에이전트의 셸 도구, 그 환경 변수를 물려받은 IDE 터미널, `--non-interactive`·`--json`을 붙인 실행 등)은 묻지 않는 모드라 `Pass the --force option to deploy functions with a failure policy`로 멈춘다 (`lib/command.js`의 `prepare`)
  - 사람이 터미널에서 실행하다 이 오류로 멈추면 `--force` 대신 `--interactive`(`-i`, 확인 질문을 강제로 띄움)를 붙여 질문에 답하는 쪽을 먼저 쓴다. `--force`를 붙여야 할 때는 그 전에 `firebase functions:list --project …`의 목록이 `functions/index.js`의 `exports`에 모두 있는지(지워질 함수가 없는지) 확인한다
- 프로젝트에 함수를 처음 배포하면 일부가 실패할 수 있다 (개발 프로젝트에서는 Eventarc 권한 오류와 원인 미확인 빌드 실패가 났다). 몇 분 뒤 같은 명령을 다시 실행한다 (개발 프로젝트에서 실제로 겪은 내용은 아래 "개발 프로젝트 설정 현황"의 Functions 배포 행)
  - 처음 배포에서 실패했던 Callable 함수는 다시 배포해 성공해도 앱이 부를 수 없을 수 있다. firebase-tools 15.34.0(`lib/deploy/functions/release/fabricator.js`)은 Callable의 공개 호출 권한을 함수를 새로 만들 때만 넣고, 이미 있는 함수를 고치는 배포에서는 넣지 않는다. 새로 만들 때 빌드가 실패하면 권한을 넣는 단계 전에 멈춘다. 첫 배포가 빌드에서 실패해도 함수는 만들어진 것으로 남아, 다시 배포하면 고치는 배포로 간다. Cloud 콘솔 → Cloud Run → 그 서비스(함수 이름 소문자) → 보안 탭에 "'allUsers'에 서비스에 대한 권한이 부여되었으므로…" 안내가 있는지 다른 Callable과 비교한다. 없으면 서비스 목록에서 그 서비스를 선택 → 권한 → 주 구성원 `allUsers`, 역할 "Cloud Run 호출자"를 추가한다 (개발 `openBonusBoxes`에서 겪음, 아래 Functions 배포 행)
- 함수 배포가 `Loading and analyzing source code` 다음에 `Error: An unexpected error has occurred.`로 멈추면(`firebase-debug.log`에 `TypeError: fetch failed`) 같은 명령을 다시 실행한다. 이 단계에서 멈추면 함수는 바뀌지 않는다 (2026-12-14 개발 프로젝트에서 겪음, 원인 미확인)
  - 그때는 `FUNCTIONS_DISCOVERY_TIMEOUT=60`을 붙여 다시 실행해 성공했지만, 이 변수와는 관계없는 오류로 본다. firebase-tools 15.34.0(`lib/deploy/functions/runtimes/discovery/index.js`의 `detectFromPort`)에서 이 변수는 함수 코드를 불러오는 대기 시간(기본 10초, 값은 초 단위)만 바꾸고, 이 `fetch failed`는 대기 시간과 상관없이 바로 오류가 된다 (연결 거부처럼 다시 시도하는 원인이 아닐 때)
  - 이 변수는 오류 문구가 `User code failed to load. Cannot determine backend specification. Timeout after …`일 때 쓴다: Git Bash는 `FUNCTIONS_DISCOVERY_TIMEOUT=60 firebase deploy ...`, PowerShell은 `$env:FUNCTIONS_DISCOVERY_TIMEOUT=60` 다음 줄에 배포 명령
- 함수 리전은 `asia-northeast3`로 고정이다 (`functions/index.js`의 `setGlobalOptions`). Firestore 트리거는 DB와 같은 지역이어야 하므로 개발 프로젝트 Firestore도 `asia-northeast3`에 만든다
- 에뮬레이터 테스트(`functions`·`rules-test`의 `npm test`)는 `--project demo-plant`라 두 프로젝트 어디에도 접속하지 않는다

## 개발 프로젝트 설정 현황

날짜가 없는 항목은 2026-12-14 기준. 콘솔 작업은 프로젝트 소유자가 한다.

| 항목 | 상태 | 비고 |
|---|---|---|
| 프로젝트 생성 (`plant-dev-9df02`) | 완료 | Google 애널리틱스 연결 없음 (Firebase Management API `analyticsDetails`가 404) |
| 요금제 Blaze | 완료 | 무료 체험 크레딧 사용 중 (만료 2027-02-04). Cloud Functions 배포에 Blaze 필요 |
| 예산 알림 | 완료 | 매월 ₩5,000, 50%·90%·100%에서 알림 (Cloud 콘솔 결제 → 예산 및 한도의 "Firebase Project plant-dev-9df02"). 체험 크레딧이 끝나면 실제 결제 수단으로 청구된다. 알림은 청구를 막지 않고 알리기만 한다 |
| Android 앱 등록 (`com.a32b.plant.dev`) | 완료 | |
| Authentication Google 로그인 | 완료 | |
| debug SHA-1 등록 | 완료 (2026-12-11) | 팀원 PC SHA-1을 소유자가 등록하고 개발용 `google-services.json`을 팀원에게 전달. 새 PC가 생기면 "팀원이 처음 받을 때" 3번 |
| Firestore 생성 (`asia-northeast3`, Standard) | 완료 | 위치는 생성 후 바꿀 수 없다. 개발용이라 백업·PITR·삭제 보호는 꺼 둠 |
| 규칙·색인 배포 | 완료 (2026-12-10) | `firebase deploy --only firestore:rules,firestore:indexes --project dev` |
| Functions 배포 | 완료 (2026-12-10) | `firebase deploy --only functions --project dev --force`. 처음에 `--force` 없이 AI 에이전트의 셸 도구(입력을 받을 수 없는 실행)로 실행해 위 재시도 확인 오류로 함수를 만들기 전에 멈춤. `--force`로 처음 배포했을 때는 2개(`checkAttendance`, `deleteAccount`)만 성공하고 8개가 실패함: Firestore 트리거 5개는 Eventarc 서비스 에이전트 권한 오류(`Permission denied while using the Eventarc Service Agent`), `openBonusBoxes`와 예약 함수 2개는 `Build failed ... An unexpected error occurred`(원인 미확인). 4분 뒤 다시 배포해 8개 모두 성공. 이미지 정리 정책(1일)은 CLI가 자동 설정. 그런데 `openBonusBoxes`는 Cloud Run 공개 호출 권한(`allUsers` "Cloud Run 호출자")이 빠져 있어 앱 호출이 함수 전에 Cloud Run에서 거부되었다 (`The request was not authorized to invoke this service`). 2026-12-14 소유자가 콘솔에서 추가했다. 추가 직후 시도(08:52Z)는 아직 거부, 약 2분 뒤(08:54Z) 박스 열기 성공. 원인: 첫 배포(함수 로그 `CreateFunction`)가 빌드에서 실패해 권한을 넣는 단계 전에 멈췄고, 다시 배포는 `UpdateFunction`으로 갔고 firebase-tools 15.34.0은 고치는 배포에서 Callable 공개 호출 권한을 넣지 않는다(`fabricator.js`, 위 배포 안내). 첫 배포에 성공한 `checkAttendance`는 콘솔에 권한이 있었고, `deleteAccount`는 앱 호출이 성공했다. 2026-12-14 #608 함수 강제 배포: 위 "unexpected error" 멈춤 뒤 `FUNCTIONS_DISCOVERY_TIMEOUT=60`을 붙여 다시 실행해 10개 모두 성공 (`--force` 불필요. 변수와는 관계없는 오류로 본다, 위 배포 안내) |
| 시작 데이터: `Tags` 컬렉션 | 완료 (2026-12-10) | 운영 `Tags` 32개를 같은 문서 ID로 복사 (Firestore REST API, Firebase CLI 로그인 계정). 운영에서 태그를 바꾸면 개발에도 따로 반영해야 한다. 이후 #893으로 두 프로젝트 모두 대분류 10개로 바꿈 (운영 2026-12-18) |
| 시작 데이터: `config/app` | 완료 (2026-12-11) | `minVersionCode` = 1 (number), `message` 없음. Firestore REST API로 새로 만듦. 강제 업데이트 설정 ([FORCE_UPDATE.md](FORCE_UPDATE.md)). 없어도 앱은 기존 흐름으로 동작. 강제 업데이트를 debug 빌드로 확인할 때는 운영이 아니라 이 프로젝트에 넣는다 |
| App Check 디버그 토큰 | 완료 (2026-12-14) | Z Flip 3 포함 3개 등록 (팀원 토큰은 2026-12-14 소유자가 등록). Z Flip 3은 개발 함수 로그 `"app":"VALID"` 확인 (아래 "함수 App Check 강제 확인"). 팀원 기기는 로그로 확인하지 않음. 새 기기·재설치로 토큰이 바뀌면 다시 등록한다. 앱의 Play Integrity 제공자 등록 여부는 확인하지 않음 (debug 빌드는 디버그 토큰만 씀). Firestore 강제는 프로젝트마다 콘솔에서 켜지만, 함수 강제(`enforceAppCheck`, #608)는 코드라 이 프로젝트에도 같이 배포된다. 그래서 #608 함수 강제를 배포하기 **전에** 끝내야 debug 빌드의 Callable 함수가 거부되지 않는다 ([APP_CHECK.md](APP_CHECK.md)) |
| Firestore App Check 강제 | 완료 (2026-12-16) | 소유자가 콘솔에서 켬 (App Check API `updateTime` 05:03:55Z). 이제 디버그 토큰을 등록하지 않은 debug 빌드는 Firestore 요청도 거부된다. 켠 뒤 지표와 Z Flip 3 확인은 [APP_CHECK.md](APP_CHECK.md#firestore-강제-진행) |
| API 키 앱 제한 | 완료 (2026-12-11) | 개발 프로젝트의 Android 키에 `com.a32b.plant.dev` + 팀원 SHA-1 3개(Firebase 등록 SHA-1과 같음, 소유자가 콘솔에서 대조) ([API_KEY_OAUTH.md](API_KEY_OAUTH.md) 방식). 동작 확인은 Z Flip 3 1대: 저장 5분 뒤 debug를 새로 설치한 직후 Logcat에 Firebase Installations `403 PERMISSION_DENIED`가 없음. 새 PC SHA-1은 Firebase와 이 키 제한 두 곳에 추가 |
| CI 시크릿 `GOOGLE_SERVICES_JSON_DEV` | 완료 | 예전 시크릿 `GOOGLE_SERVICES_JSON`은 이 변경이 main에 머지된 뒤(#927, 2026-12-17) 삭제함 (2026-12-24 확인: 남은 시크릿은 `GOOGLE_SERVICES_JSON_DEV` 하나) |

## 실기기 확인

### debug 실기기 확인 (2026-12-10, Z Flip 3 Android 15)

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

미확인: 박스·탈퇴 Callable(2026-12-14 아래 "함수 App Check 강제 확인"에서 확인), 다른 팀원 PC의 debug 빌드.

### release 실기기 확인 (2026-12-11, Z Flip 3)

develop(`d4159409`, #914 머지 커밋)으로 만든 로컬 release APK(업로드 키 서명)를 adb로 설치해 확인하고 지웠다. Play 설치본이 아니고 업로드 키 SHA-256도 App Check에 없어 Play Integrity 검증은 실패하는 빌드로 본다 (2026-11-25 다른 기기의 로컬 release에서 `App attestation failed` 관찰, [APP_CHECK.md](APP_CHECK.md). 이번에는 로그로 확인하지 않았고, 두 가지 중 어느 쪽이 원인인지도 미확인). 당시 강제가 꺼져 있어 요청은 통과했다.

| 확인 항목 | 결과 | 확인 방법 |
|---|---|---|
| 패키지·앱 이름·프로젝트 | `com.a32b.plant` / "Plant", 생성된 리소스의 `project_id` = `plant-82b09` | `aapt dump badging`, `processReleaseGoogleServices` 결과 |
| 운영 데이터 | 기존 운영 계정으로 로그인하자 그 계정의 운영 화분과 다른 테스터의 운영 커뮤니티 글이 보임 (개발 프로젝트에는 게시글이 없음). 화면 확인만 하고 쓰기 동작은 하지 않음 | 기기 화면 |

### 개발 API 키·App Check 확인 (2026-12-11, Z Flip 3)

| 확인 항목 | 결과 | 확인 방법 |
|---|---|---|
| API 키 앱 제한 | 저장 5분 뒤 debug를 지우고 새로 설치한 직후 Firebase Installations `403 PERMISSION_DENIED` 없음 | Logcat |
| App Check 디버그 토큰 | 등록 뒤 Google 로그인·출석에서 개발 `checkAttendance` 로그가 `"app":"VALID"`, `"auth":"VALID"` | 개발 함수 로그 |

### 함수 App Check 강제 확인 (2026-12-14)

develop(`bf26854a`, #916 머지 커밋)의 함수를 개발 프로젝트에 배포한 뒤 확인했다. 앱은 debug 빌드(`com.a32b.plant.dev`)다.

| 확인 항목 | 기기 | 결과 | 개발 함수 로그 `verifications` |
|---|---|---|---|
| 출석 | Z Flip 3 (토큰 등록) | 성공 (출석판 2칸 → 3칸) | `"app":"VALID"`, `"auth":"VALID"` |
| 박스 열기 | Z Flip 3 (토큰 등록) | 처음에는 Cloud Run에서 거부(위 Functions 배포 행의 공개 호출 권한), 권한을 넣은 뒤 성공 | 성공 때 `"app":"VALID"`, `"auth":"VALID"` |
| 탈퇴 | Z Flip 3 (토큰 등록) | 성공. 함수 로그 `회원탈퇴 완료`, 개발 Auth 계정과 `users` 문서 삭제 확인 | `"app":"VALID"`, `"auth":"VALID"` |
| 출석 | 에뮬레이터 Medium_Phone API 36 (새로 설치, 토큰 미등록) | 거부. 앱에 "인증에 실패했어요. 다시 로그인해주세요." 토스트, 출석판 그대로 | `"app":"INVALID"`, `"auth":"VALID"`, `Callable request verification failed: AppCheck token was rejected.` |

- 등록하지 않은 디버그 토큰은 `MISSING`이 아니라 `INVALID`로 기록된다
- 박스는 테스트 계정에 상자가 없어 개발 Firestore에서 `item.box`를 1로 넣고 확인했다
- 토큰을 등록하지 않은 기기의 박스·탈퇴는 실행하지 않았다. 세 함수는 같은 `enforceAppCheck: true`를 쓰고(`CALLABLE_OPTIONS`, 탈퇴는 이를 이어받는 `DELETE_ACCOUNT_OPTIONS`), SDK(firebase-functions 7.4.0)는 토큰이 없을 때와 틀릴 때 모두 이 값으로 거부한다. 토큰 없는 호출이 거부되는 것은 함수 에뮬레이터 통합 테스트(`appCheckEnforcement.test.js`)로 확인했다

## 운영 프로젝트에서 그대로인 것

- release 빌드, Play 스토어 배포, Crashlytics(release에서만 수집), Play Integrity App Check
- 법률 문서와 앱 이용 가이드 주소(`https://plant-82b09.web.app/...`)는 debug 빌드에서도 운영 Hosting 주소를 연다 (`LegalUrls`, `GuideUrls`)
- 운영 데이터를 다루는 문서([FIRESTORE_BACKUP.md](FIRESTORE_BACKUP.md), [ACCOUNT_DELETION_REQUEST.md](ACCOUNT_DELETION_REQUEST.md), [LEGAL_HOSTING.md](LEGAL_HOSTING.md))에서 운영을 대상으로 하는 명령(firebase 명령, 계정 삭제 스크립트 `deleteAccountByEmail.js`)은 `--project plant-82b09`를 명시한다. 에뮬레이터 명령은 `--project demo-plant`다. 그동안 `--project`가 빠져 있던 `FIRESTORE_BACKUP.md`의 `firestore:databases:list` 한 곳에 붙였고, "프로젝트가 하나뿐"·"`.firebaserc` 기본값이 운영"이라는 안내 문구를 고쳤다
- 강제 업데이트(`config/app`)를 debug로 확인하는 절차는 개발 프로젝트 기준으로 바꿨다 ([FORCE_UPDATE.md](FORCE_UPDATE.md))
