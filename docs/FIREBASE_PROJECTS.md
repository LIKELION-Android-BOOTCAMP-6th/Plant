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
3. 이 PC의 debug SHA-1을 **개발 프로젝트**의 Android 앱(`com.a32b.plant.dev`)에 등록하고, `google-services.json`을 다시 받는다
   - SHA-1 확인: `keytool -list -v -keystore "%USERPROFILE%\.android\debug.keystore" -alias androiddebugkey -storepass android -keypass android`
   - 등록하지 않으면 Google 로그인이 실패한다
4. App Check 디버그 토큰을 **개발 프로젝트**에 등록한다 ([APP_CHECK.md](APP_CHECK.md#디버그-토큰-등록-팀원마다-기기마다)). 토큰은 프로젝트마다 따로 등록한다

`app/src/debug/google-services.json`이 없으면 debug 빌드가 `app/google-services.json`(운영)을 찾아 쓰다가 `No matching client found for package name 'com.a32b.plant.dev'` 오류로 실패한다.

## 서버 배포 순서

규칙·색인·함수·Hosting은 **개발 프로젝트에 먼저 배포해 확인한 뒤** 운영에 배포한다.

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
- `default`를 개발 프로젝트로 둔 이유: `--project` 없이 실수로 배포해도 운영이 아니라 개발 프로젝트에 가게 하려는 것이다
  - 단, `firebase use prod`를 한 번 실행하면 그 PC·그 폴더에서는 운영이 계속 선택된 상태로 남는다. 운영 작업이 끝나면 `firebase use dev`로 되돌린다
- `functions/package.json`의 `npm run deploy`(`firebase deploy --only functions`)도 `--project`가 없어 위 규칙을 따른다
- 운영 함수 배포 주의점(재시도 함수 `--force`, Eventarc 권한 대기)은 개발 프로젝트에 처음 배포할 때도 똑같이 나올 수 있다
- 함수 리전은 `asia-northeast3`로 고정이다 (`functions/index.js`의 `setGlobalOptions`). Firestore 트리거는 DB와 같은 지역이어야 하므로 개발 프로젝트 Firestore도 `asia-northeast3`에 만든다
- 에뮬레이터 테스트(`functions`·`rules-test`의 `npm test`)는 `--project demo-plant`라 두 프로젝트 어디에도 접속하지 않는다

## 개발 프로젝트 설정 현황

2026-12-10 기준. 콘솔 작업은 프로젝트 소유자가 한다.

| 항목 | 상태 | 비고 |
|---|---|---|
| 프로젝트 생성 (`plant-dev-9df02`) | 완료 | Google 애널리틱스·Gemini 사용 안 함 |
| 요금제 Blaze | 완료 | 무료 체험 크레딧 사용 중 (만료 2027-02-04). Cloud Functions 배포에 Blaze 필요 |
| 예산 알림 | 미완료 | 체험 크레딧이 끝나면 실제 결제 수단으로 청구된다. 알림은 청구를 막지 않고 알리기만 한다 |
| Android 앱 등록 (`com.a32b.plant.dev`) | 완료 | |
| Authentication Google 로그인 | 완료 | 공개용 이름 `Plant Dev` |
| debug SHA-1 등록 | 진행 중 | 팀원 PC마다 추가 ("팀원이 처음 받을 때" 3번) |
| Firestore 생성 (`asia-northeast3`, Standard) | 미완료 | 위치는 생성 후 바꿀 수 없다 |
| 규칙·색인 배포 | 미완료 | `firebase deploy --only firestore:rules,firestore:indexes --project dev` |
| Functions 배포 | 미완료 | `firebase deploy --only functions --project dev` |
| 시작 데이터: `Tags` 컬렉션 | 미완료 | 운영의 `Tags`와 같은 내용 |
| 시작 데이터: `config/app` | 미완료 | 강제 업데이트 설정 ([FORCE_UPDATE.md](FORCE_UPDATE.md)). 없어도 앱은 기존 흐름으로 동작 |
| App Check 앱 등록·디버그 토큰 | 미완료 | 운영처럼 강제를 켜면 디버그 토큰 없는 기기는 거부된다 ([APP_CHECK.md](APP_CHECK.md)) |
| API 키 앱 제한 | 미완료 | 개발 프로젝트의 Android 키에 `com.a32b.plant.dev` + 팀원 SHA-1 ([API_KEY_OAUTH.md](API_KEY_OAUTH.md) 방식) |
| CI 시크릿 `GOOGLE_SERVICES_JSON_DEV` | 미완료 | 등록 전에는 PR의 Android 빌드 검사가 실패한다 |

## 운영 프로젝트에서 그대로인 것

- release 빌드, Play 스토어 배포, Crashlytics(release에서만 수집), Play Integrity App Check
- 법률 문서 주소(`https://plant-82b09.web.app/...`)는 debug 빌드에서도 운영 Hosting 주소를 연다 (`LegalUrls`)
- 운영 데이터를 다루는 문서([FIRESTORE_BACKUP.md](FIRESTORE_BACKUP.md), [ACCOUNT_DELETION_REQUEST.md](ACCOUNT_DELETION_REQUEST.md), [LEGAL_HOSTING.md](LEGAL_HOSTING.md))의 명령은 모두 `--project plant-82b09`를 명시하고 있어 명령은 바꾸지 않았다 ("프로젝트가 하나뿐"이라는 안내 문구만 고침)
