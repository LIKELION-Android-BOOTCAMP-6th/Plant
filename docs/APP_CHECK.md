# Firebase App Check 설정

> 우리 앱이 아닌 곳(스크립트 등)에서 로그인 토큰만으로 Firestore·Callable 함수를 호출하는 것을 막는다 (#608).
> 앱은 Firestore·Functions·Auth 요청에 App Check 토큰을 붙이고, 서버는 강제(enforce)가 켜진 서비스에서 토큰이 없거나 틀린 요청을 거부한다.
> 강제 대상은 Functions·Firestore다 (#608). Auth 요청에도 토큰이 붙지만 Auth 강제는 #608 범위에 없다.

## 앱 구성

| 빌드 | 제공자 | 코드 위치 |
|---|---|---|
| release | Play Integrity (`firebase-appcheck-playintegrity`) | `app/src/release/java/com/a32b/plant/AppCheckProvider.kt` |
| debug | 디버그 제공자 (`firebase-appcheck-debug`, `debugImplementation`) | `app/src/debug/java/com/a32b/plant/AppCheckProvider.kt` |

- 설치는 `PlantApplication.onCreate()`의 `installAppCheckProvider()`에서 한다
- 디버그 제공자는 `debugImplementation`이라 release APK에는 들어가지 않는다
- ⚠️ 새 빌드 타입을 추가하면 그 빌드 타입의 소스 폴더(`app/src/<빌드타입>/java/com/a32b/plant/`)에도 `AppCheckProvider.kt`를 만들어야 컴파일된다

## 디버그 토큰 등록 (팀원마다, 기기마다)

디버그 빌드는 Play Integrity 대신 디버그 제공자를 쓰므로(`app/src/debug/java/com/a32b/plant/AppCheckProvider.kt`), 기기에서 만든 **디버그 토큰**을 콘솔에 등록해 "우리 앱"으로 인정받는다.
강제가 꺼져 있는 동안은 등록하지 않아도 앱이 동작하지만, **강제가 켜지면 등록하지 않은 디버그 빌드는 Firestore·함수 요청이 거부된다.** 개발 프로젝트는 2026-12-14부터 함수(출석·박스·탈퇴), 2026-12-16부터 Firestore 강제가 켜져 있어, 등록하지 않은 디버그 빌드는 이 세 기능과 Firestore 요청이 모두 거부된다 ([FIREBASE_PROJECTS.md](FIREBASE_PROJECTS.md#함수-app-check-강제-확인-2026-12-14), 아래 "Firestore 강제 진행"). Firestore가 거부될 때 앱 화면이 어떻게 보이는지는 확인하지 않았다.

> #846 이후 디버그 빌드는 개발 프로젝트(`plant-dev-9df02`)의 Android 앱 `com.a32b.plant.dev`에 붙는다. 디버그 토큰은 **개발 프로젝트** 콘솔에 등록한다 ([FIREBASE_PROJECTS.md](FIREBASE_PROJECTS.md)).
> - Firestore 강제는 콘솔에서 켜므로 프로젝트마다 따로다
> - 함수 강제는 코드 옵션(`enforceAppCheck: true`, 아래 "강제 진행 순서" 3번)이라, 같은 `functions/`를 배포하는 두 프로젝트에 함께 적용된다. 그래서 함수 강제를 배포하기 전에 개발 프로젝트에도 App Check 앱 등록과 디버그 토큰 등록을 끝낸다. 안 하면 디버그 빌드의 Callable 함수가 거부된다

1. 디버그 빌드를 기기(실기기·에뮬레이터)에 설치하고 실행한다
2. Android Studio Logcat에서 `DebugAppCheckProvider`로 검색한다. 아래 줄의 `:` 뒤 값이 디버그 토큰이다

   ```
   D/com.google.firebase.appcheck.debug.internal.DebugAppCheckProvider: Enter this debug secret into the allow list in the Firebase Console for your project: xxxxxxxx-xxxx-xxxx-xxxx-xxxxxxxxxxxx
   ```

3. Firebase 콘솔 → **Security → App Check → Apps 탭** → Android 앱 오른쪽 **⋮ → Manage debug tokens** → 토큰 추가 (메뉴 이름은 공식 문서의 영어 표기. 콘솔이 한국어면 이름이 다르게 보일 수 있음)
   - 이름은 누구의 어떤 기기인지 알 수 있게 적는다 (예: `홍길동-갤럭시S23`, `홍길동-에뮬레이터`)
4. 등록 후 앱을 **강제 종료한 뒤** 다시 실행한다
   - 서버가 토큰 교환을 거절하면(예: 등록 전 디버그 토큰) SDK가 한동안 다시 시도하지 않는다. 이 대기 상태는 앱 프로세스가 살아 있는 동안 유지되므로, 화면만 닫았다 여는 것으로는 부족할 수 있다

- 앱 데이터를 지우거나 앱을 지웠다 다시 설치하면 새 토큰이 나올 수 있다. 강제 후 디버그 빌드에서 갑자기 Firestore·함수 요청이 거부되면(출석·박스·탈퇴는 `AppError.Auth` 안내 토스트) logcat의 토큰이 등록한 값과 같은지 먼저 확인한다
- ⚠️ 디버그 토큰은 **비밀번호처럼 다룬다.** 이 토큰과 디버그 빌드가 있으면 확인되지 않은 기기에서도 서버에 접근할 수 있다
  - 저장소·이슈·PR·채팅에 붙여 넣지 않는다
  - 유출되었거나 기기를 더 쓰지 않으면 같은 메뉴(3번의 **Manage debug tokens**)에서 바로 삭제한다

## 콘솔·Play Console 설정 (처음 한 번)

| 단계 | 위치 |
|---|---|
| Play Integrity API를 Firebase 프로젝트에 연결 | Play Console → 앱 선택 → Release → **App integrity** → Play Integrity API → Link Cloud project (연결할 프로젝트의 **Owner** 권한 필요. 그룹에 준 Owner 권한은 안 됨) |
| 앱 등록 + 서명 인증서 SHA-256 | Firebase 콘솔 → Security → App Check → Apps 탭 → Android 앱에 Play Integrity를 고르고 SHA-256 입력 |

- 어떤 키의 SHA-256을 넣을지: **Play 앱 서명 키 모두** (2026-11-30 기준 3개, #859). Play Console 앱 서명 화면에 나오는 앱 서명 키가 3개이고(업로드 키 제외, 2026-11-26 확인, [API_KEY_OAUTH.md](API_KEY_OAUTH.md#android-oauth-클라이언트-정리-782)), Play App Signing 도움말(<https://support.google.com/googleplay/android-developer/answer/9842756>)의 "Register with API providers" 절은 양자 내성 하이브리드 서명이면 세 키(새 기기용 클래식·PQC 키, 이전 기기용 클래식 키)의 지문을 모두 API 제공업체에 등록하라고 한다. 업로드 키의 SHA-256은 등록하지 않았다 (2026-11-30 등록값에 없음, 아래 표). 같은 절은 업로드 키만 등록해서는 부족하다는 뜻이고("not just your local upload key"), 업로드 키를 넣지 말라는 내용은 없다. 업로드 키 SHA-256을 넣으면 로컬 release 빌드가 통과하는지는 확인하지 않았다 (미확인, 아래 release 빌드 문단)
  - Firebase App Check 문서(<https://firebase.google.com/docs/app-check/android/play-integrity-provider>)는 "앱 서명 인증서"의 SHA-256이라고만 적고, 어느 키인지와 몇 개를 넣는지는 적지 않는다
  - App Check가 등록한 SHA-256과 Play Integrity 판정의 인증서 값(`appIntegrity.certificateSha256Digest`, 판정 문서 기준 목록 형식)을 어떻게 맞춰 보는지는 공식 문서에 없다 (미확인)
- Play에서 설치하지 않은 release 빌드(로컬에서 서명해 adb로 설치한 APK 등)는 #608 기준으로 Play Integrity 검증을 통과하지 못하는 것으로 보고, 강제 후에는 서버 요청이 거부될 것으로 보인다 (검증 실패(`App attestation failed`)는 2026-11-25 로컬 릴리스에서 관찰했다([API_KEY_OAUTH.md](API_KEY_OAUTH.md#로컬-릴리스-설치본-만들기)). 원인이 Play에서 설치하지 않아서인지, 등록한 SHA-256과 서명 키가 달라서인지는 확인하지 않음. 이 설치본의 서명 키인 업로드 키의 SHA-256은 App Check에 없다(아래 표). 강제 후 거부도 확인하지 않음). 운영 함수(2026-12-14)와 Firestore(2026-12-18)가 모두 강제라, 이런 설치본은 출석·박스·탈퇴와 Firestore 요청이 거부될 것으로 보인다 (확인하지 않음). 이런 설치본으로 확인할 일이 있으면 실패 원인이 App Check인지 Logcat으로 나눠 본다
- 토큰 유효 시간(TTL)은 앱 등록 설정에서 정한다 (기본 1시간, 30분~7일). SDK가 만료 전에 알아서 새로 받으므로 매 요청마다 Play Integrity를 부르지 않는다

### 등록된 SHA-256 (2026-11-30 확인)

Firebase 콘솔 → Security → App Check → Apps 탭 → Android 앱 → Play Integrity의 "SHA-256 인증서 디지털 지문" 칸 3개를 읽어, Play 설치본(versionCode 2) `base.apk`의 서명 블록에서 계산한 값(이슈 #859 본문 표. 그 표는 versionCode 2 `base.apk` 서명 블록의 인증서로 계산했다고 적고 있다. 서명 블록을 읽은 방법은 [API_KEY_OAUTH.md](API_KEY_OAUTH.md#다시-볼-때))과 32바이트 전체를 비교했다. 세 칸이 세 키와 하나씩 같았다. 저장은 누르지 않았다.

| 키 (Play Console 표시) | SHA-1 앞 4바이트 | SHA-256 | App Check | Firebase 프로젝트 설정 |
|---|---|---|:---:|:---:|
| 이전 앱 서명 키 | `74:A7:58:34` | `0E:14:4D:CF:62:34:6A:1D:14:F7:F7:7B:AA:89:D4:64:0B:45:8E:19:52:71:27:06:9D:23:CD:8D:56:22:C4:DE` | 있음 | 있음 |
| 앱 서명 키 (사용 중) | `AC:16:19:01` | `A0:AC:16:EE:83:4E:AD:B9:2F:16:B5:53:32:23:A6:1E:5E:98:B7:76:1A:29:3B:D2:14:F3:DE:7A:FC:FA:9C:BB` | 있음 | 있음 |
| 양자 내성 키 | `C7:8D:96:3A` | `3E:4E:64:CB:70:8D:FE:C9:F0:0E:8E:4E:5E:DA:E7:22:6D:D0:FC:A6:8F:AE:4E:31:D6:00:0B:FD:EC:DC:43:B2` | 있음 | 있음 |

- "Firebase 프로젝트 설정"은 Firebase 콘솔 → 프로젝트 설정 → Android 앱(`com.a32b.plant`)의 SHA 인증서 지문이다. 같은 날 이 목록의 SHA-256도 위 3개뿐이었다 (SHA-1 7개는 [API_KEY_OAUTH.md](API_KEY_OAUTH.md#등록해야-하는-sha-1))
- 업로드 키(`E4:B0…`)와 debug 키의 SHA-256은 App Check에 없다
- 이력 (이슈 #859 본문의 2026-11-22 기록 기준. 콘솔 화면 기록은 없음): #608 작업(2026-11-22) 때 App Check에는 `0E:14…`가 이미 있었고, 같은 날 Play 앱 서명 키 SHA-256을 하나 더 넣었다(어느 키였는지 기록 없음). 2026-11-30에는 3개였으므로 그 뒤 하나가 더 들어갔다. 언제 누가 넣었는지는 기록이 없다 (미확인)
- `74:A7…`는 Android 16 이하 기기가 검증에 쓰는 클래식 키로 보이고(미확인), Android 15 기기(SM-F711N)의 Play 설치본 v2·v3 서명자가 이 키였다 (#857). 이 키의 SHA-256이 등록돼 있으므로, 이 기기들의 요청이 SHA-256 미등록 때문에 확인되지 않을 일은 없을 것으로 본다 (미확인. 위 맞춰 보는 방식이 문서에 없다)

### 등록값 확인 후 지표 (2026-11-30)

App Check → API 탭 → Cloud Firestore 행의 "앱 체크 요청 측정항목"(지난 7일, 화면 표시 11월 23일~12월 1일)을 읽었다. 상태는 "모니터링"(강제 꺼짐)이었고 Authentication도 "모니터링"이었다.

| 항목 | 비율 | 요청 수 (화면 표시) |
|---|---|---|
| 확인된 요청 | 70% | 1.4만 중 9.7천 |
| 확인되지 않음: 오래된 클라이언트 요청 | 1% | 1.4만 중 101 |
| 확인되지 않음: 알 수 없는 출처 요청 | — | 1.4만 중 0 |
| 확인되지 않음: 잘못된 요청 | 29% | 1.4만 중 4천 |

- 이 지표는 앱·빌드·versionCode별로 나뉘지 않는다. 그래서 versionCode 2 Play 설치본의 요청이 "확인됨"으로 집계됐는지는 이 화면으로 알 수 없다 (미확인)
- "잘못된 요청" 29%가 어디서 나왔는지는 확인하지 않았다 (미확인). 후보는 디버그 토큰을 등록하지 않은 디버그 빌드, Play에서 설치하지 않은 release 빌드(위 "콘솔·Play Console 설정" 문단), 확인하지 않은 Play 설치본(Android 16·17 기기와 다른 기종. 아래 "Play 설치본 확인"에서 확인하지 않은 범위), 무결성 판정을 통과하지 못한 기기의 Play 설치본 등이다
- 등록값은 이번에 바꾸지 않았으므로 반영 시간을 기다리지 않았다
- 그래서 Play 설치본은 Logcat으로 따로 봤다 (아래)

### Play 설치본 확인 (2026-11-30, versionCode 2)

- 기기: SM-F711N(Android 15, API 35) 1대. #857에서 Play 스토어로 설치한 versionCode 2가 그대로 있었다 (`dumpsys package`에 `versionCode=2`, `installerPackageName=com.android.vending`, `lastUpdateTime=2026-11-30 19:41:07`). 다시 설치하지 않았다
- 설치(19:41) 뒤 약 1시간이 지난 20:49에 `logcat -c` → 앱 강제 종료 → 실행으로 확인했다 (마지막으로 토큰을 받은 시각은 보지 않았다. 토큰을 새로 요청한 것은 아래 Play Integrity 토큰 요청 로그로 확인했다. 콘솔의 토큰 TTL 값은 2026-11-30 기준 1시간). 로그인된 상태였고(`FirebaseAuth: Notifying id token listeners about user`), 실행 뒤 맨 앞 화면은 `MainActivity`였다 (`topResumedActivity`. 화면 내용은 캡처하지 않았다)
- Logcat 결과 (수집 범위: 20:49:37.375 ~ 20:50:08.129. Play Integrity 응답 콜백 뒤 약 28초까지의 로그를 한 번에 받았다)
  - 앱 프로세스에서 Play Integrity 토큰 요청(`IntegrityService : requestIntegrityToken(...)`, 20:49:39.006)이 나갔고, Play 스토어 쪽 `requestIntegrityToken() finished for com.a32b.plant.`와 앱 쪽 `onRequestIntegrityToken` 콜백(20:49:40.022)이 이어졌다
  - 로그 전체에 `Error getting App Check token`, `App attestation failed`, `placeholder token`이 0건이었다. 앱 프로세스 줄에는 `403`, `PERMISSION_DENIED`, `UNAUTHENTICATED`도 없었다
  - 2026-11-25 로컬 릴리스 설치본(기기 SM-N986N, 이번과 다른 기기)에서는 Logcat에 `Error getting App Check token; using placeholder token instead. ... 403 body: App attestation failed.`가 나왔다 ([API_KEY_OAUTH.md](API_KEY_OAUTH.md#로컬-릴리스-설치본-만들기)). 그래서 이번 설치본은 App Check 토큰 교환이 성공한 것으로 본다 (이번 Logcat에는 App Check 토큰을 받았다는 줄이 없었다(`appcheck`로 검색, 대소문자 무시). 그래서 성공은 오류가 없는 것으로 추정함)
- 이 기기의 요청이 콘솔 지표에서 "확인됨"으로 집계됐는지는 지표가 나뉘지 않아 보지 못했다 (미확인)
- Android 16·17 기기, 다른 기종은 확인하지 않았다 (미확인). Android 17 이상은 `AC:16…`·`C7:8D…` 쪽으로 검증할 것으로 보이며(미확인), 두 키의 SHA-256도 위 표대로 등록돼 있다

## 강제(enforce) 진행 순서

1. App Check를 넣은 앱을 비공개 테스트로 배포한다 (강제는 끈 상태)
2. 콘솔 App Check의 서비스별 지표에서 "확인된 요청" 비율을 본다. 확인 안 된 요청이 우리 테스터 기기에서 나오면 원인을 찾는다 (SHA 미등록, 예전 버전 앱, 디버그 토큰 미등록 등)
   - 강제 전에 `config/app`의 `minVersionCode`를 App Check가 들어간 버전 이상으로 올려, 예전 버전 사용자에게 업데이트 안내가 뜨게 한다 ([FORCE_UPDATE.md](FORCE_UPDATE.md#값을-올리는-순서-배포-시))
3. 함수: Callable 3개(`checkAttendance`, `openBonusBoxes`, `deleteAccount`)에 `enforceAppCheck: true`를 넣어 배포한다
   - 코드: `functions/index.js`의 `CALLABLE_OPTIONS` (탈퇴는 `DELETE_ACCOUNT_OPTIONS`가 이 값을 이어받는다). App Check 토큰이 없거나 틀린 요청은 함수 본문 전에 `unauthenticated`(메시지 `Unauthenticated`)로 거부된다
   - 먼저 개발 프로젝트(`plant-dev-9df02`)에 App Check 앱 등록과 팀원 디버그 토큰 등록을 끝낸다. 이 코드는 개발 프로젝트에도 배포되기 때문이다 (#846)
   - 배포는 `--project dev` → debug 빌드로 출석·박스·탈퇴 확인 → `--project prod` 순서 ([FIREBASE_PROJECTS.md](FIREBASE_PROJECTS.md))
   - 진행: 개발 프로젝트 배포·확인 완료 (2026-12-14, [FIREBASE_PROJECTS.md](FIREBASE_PROJECTS.md#함수-app-check-강제-확인-2026-12-14))
   - 운영 함수 배포는 `CALLABLE_OPTIONS`에 `enforceAppCheck: true`가 있는 코드에서만 한다. 없는 코드로 배포하면 운영 Callable의 강제가 꺼진다 (예: 이 옵션이 들어가기 전에 갈라져 develop을 받지 않은 브랜치. #846 전에 갈라졌으면 `.firebaserc` 기본값도 운영이다)
   - 진행: 운영 프로젝트 배포 완료 (2026-12-14 11:31Z, develop `d51c9492`, 함수 10개 모두 성공). 배포 뒤 운영 출석 호출 2건(11:37Z·11:42Z)이 모두 `"app":"VALID"`로 통과했다. 두 건 중 하나 이상이 Play 설치본(Galaxy Note20)에서 한 출석이다 (로그에 uid가 없어 어느 것인지는 구분하지 못함)
     - 배포 전 운영 Callable 로그: `"app":"MISSING"`은 2026-11-21까지, 2026-11-22부터는 `"app":"INVALID"` 13건(모두 `Decoding App Check token failed`, 마지막 2026-12-10 16:17Z)이 있었다 (같은 기간 대부분은 `VALID`). 마지막 건의 계정은 소유자가 콘솔에서 팀원 계정으로 확인했다 (나머지 12건은 계정 미확인)
4. Firestore: 콘솔(운영 프로젝트 `plant-82b09`) App Check에서 Cloud Firestore 강제를 켠다
   - 진행: 개발 프로젝트 2026-12-16, 운영 프로젝트 2026-12-18 13:36Z (아래 "Firestore 강제 진행")

문제가 생기면 **강제부터 끄고**(함수는 `CALLABLE_OPTIONS`의 `enforceAppCheck`를 `false`로 바꿔 재배포, Firestore는 콘솔에서 해제) 원인을 확인한다. 되돌린 코드를 PR로 올릴 때는 `functions/test/integration/appCheckEnforcement.test.js`의 거부 테스트도 함께 고친다 (강제가 꺼지면 토큰 없는 호출이 통과해 실패한다).

### Firestore 강제 진행

시각은 App Check API(`firebaseappcheck.googleapis.com/v1/projects/<프로젝트>/services/firestore.googleapis.com`)의 `updateTime`이고, 두 프로젝트 모두 `enforcementMode`가 `ENFORCED`였다 (2026-12-18 조회. 같은 날 Authentication(`identitytoolkit.googleapis.com`)은 두 프로젝트 모두 `UNENFORCED`). 요청 수는 Cloud Monitoring 지표 `firebaseappcheck.googleapis.com/services/verification_count`를 Firestore만 골라 센 값이다. 이 지표는 토큰 판정(`security`: `VALID`·`INVALID`)과 처리 결과(`result`: `ALLOW`·`DENY`)를 따로 센다. 강제 전에는 `INVALID`도 `ALLOW`였다. 시각은 모두 UTC다. 지표 시각을 하나만 적은 곳은 구간이 끝나는 시각이고, 범위로 적은 곳은 구간 전체다 (개발은 매시 20분에 끝나는 한 시간 구간, 운영은 강제 전 10분 구간·강제 뒤 1분 구간).

| 프로젝트 | 켠 시각 | 켜기 전 | 켠 뒤 |
|---|---|---|---|
| 개발 `plant-dev-9df02` | 2026-12-16 05:03:55Z | 켜기 전 다섯 시간 동안 `INVALID` 요청이 한 시간에 86~93건 | 켠 시각이 든 구간(04:20~05:20Z)에 `INVALID`·`DENY` 3건이 처음 나왔다. 그다음 구간부터 12-18 13:20Z까지 `VALID`·`ALLOW` 2267건, `INVALID`·`DENY` 45건 (마지막 거부는 12-17 13:20~14:20Z 구간). 디버그 토큰을 등록한 Z Flip 3은 켠 직후(12-16) 로그인 뒤 닉네임 설정 창까지 동작했다 (개발 DB에 그 계정의 유저 문서가 없어 뜬 창. Logcat에 `PERMISSION_DENIED` 없음) |
| 운영 `plant-82b09` | 2026-12-18 13:36:21Z | 마지막 `INVALID`(`ALLOW`)는 12-17 12:44~12:57Z 사이(구간 시작이 다른 두 조회의 10분 구간을 합친 범위). 그 뒤 켜기까지 약 24시간 반 동안 0건 | 14:00Z까지 89건 모두 `VALID`·`ALLOW`, `DENY` 0건 |

- 운영의 `INVALID`는 12-16까지 몇십 분씩 몰려 들어왔다 쉬기를 되풀이했고, 묶음의 크기와 간격은 고르지 않았다 (남아 있는 10분 구간 원자료는 12-14 13:24~13:34Z 구간부터). 마지막 묶음(12-16 약 19:15~19:45Z)은 148건으로 그중 가장 컸다. 12-17에는 10분 구간 세 개에 1·1·4건이 왔다
  - 팀원 태블릿의 예전 develop 디버그판(`com.a32b.plant`, 운영에 붙음)을 12-16 08:40Z에 지운 뒤에도 묶음이 이어졌다. 그래서 이 기기가 유일한 출처는 아니었다. 팀원들의 다른 기기·에뮬레이터에도 예전 디버그판은 없었다 (팀원 답변)
  - 12-16에 1.0.2(versionCode 4, #920: 토큰 발급 실패를 Crashlytics 비치명 오류로 기록)를 배포했고(main 머지 #927 16:06Z, Note20 업데이트 12-16 18:08Z), 운영 `config/app`의 `minVersionCode`는 4였다 (문서 `updateTime` 2026-12-16 18:05:43Z. 2026-12-26 2.0.0을 게시한 뒤 5로 올림). 12-17 Crashlytics에는 비치명 오류가 없었다 (1.0.2 활성 사용자 2명). 그래서 #920 기록이 콘솔에 실제로 보이는지는 확인하지 못했다
  - `INVALID` 요청은 지표의 `app_id`가 `UNKNOWN`이라 어느 앱·기기에서 왔는지 알 수 없다. 출처와 멈춘 이유는 확인하지 못했다 (미확인)
- 운영을 켠 뒤 Galaxy Note20의 Play 설치본(1.0.2)으로 주요 흐름을 확인했다 (2026-12-18 13:53Z~14:18Z)
  - 로그인 상태 유지, 출석(출석판 4칸 → 5칸), 보너스 박스 1개 열기
  - Wi-Fi를 끄고 공부를 마쳐 결과 화면과 홈의 오늘 학습 시간(0분 → 1분)을 확인한 뒤 13:57:38Z에 Wi-Fi를 켰다. 켠 시각이 든 1분 구간부터 13:59Z까지의 지표는 `VALID`·`ALLOW` 27건뿐이었다. 서버 문서를 열어 반영을 확인하지는 않았다
  - 커뮤니티 목록 새로고침·글 상세·댓글 불러오기
  - 로그아웃 뒤 이미 있던 테스트 계정으로 Google 로그인 → 홈 화면(그 계정의 화분·박스) 표시(14:14Z 무렵). 이어서 그 계정 탈퇴: 재인증 뒤 운영 함수 로그 `회원탈퇴 완료`, `"app":"VALID"`, `"auth":"VALID"`
- 확인하지 않은 것: Firestore가 App Check로 거부할 때 앱이 받는 오류와 화면, 운영에서 처음 쓰는 계정의 로그인·닉네임 설정, 커뮤니티 글쓰기, 학습 화면의 학습 중 목록 리스너가 거부로 끊기는지(#608 처리할 케이스 표. 관찰은 #943으로 넘김)

## 로컬 에뮬레이터·CI

- 앱은 Firebase 에뮬레이터에 연결하지 않는다 (`useEmulator` 없음, [FIREBASE_EMULATOR.md](FIREBASE_EMULATOR.md) 참고). 앱의 App Check 설치는 에뮬레이터 테스트(`rules-test`, `functions/test`)에 영향이 없다
- 함수 에뮬레이터도 `enforceAppCheck`를 지켜, App Check 토큰 헤더(`X-Firebase-AppCheck`)가 없는 Callable 호출을 거부한다. 대신 토큰의 서명을 검증하지 않고 내용만 읽는다(firebase-tools가 `FIREBASE_DEBUG_MODE`와 `skipTokenVerification`을 켬). 그래서 `functions/test`의 `callFunction`은 서명 없는 가짜 토큰을 기본으로 보내고, 토큰 없는 호출은 `{appCheck: false}`로 테스트한다 (`test/integration/appCheckEnforcement.test.js`). 서명이 틀린 토큰이 거부되는지는 에뮬레이터로 확인할 수 없다
- PR CI의 `Android Build Check`는 `assembleDebug`·`testDebugUnitTest`·`assembleDebugAndroidTest`만 돌리고 앱을 실행하지 않으므로 App Check 토큰이 필요 없다
