# 최소 지원 버전 (강제 업데이트)

> 예전 버전 앱이 바뀐 데이터 구조·보안 규칙·App Check 강제 때문에 원인 모를 오류를 내지 않도록,
> 최소 지원 버전보다 낮은 앱은 시작할 때 업데이트 안내만 보여주고 Play 스토어로 보낸다 (#662).

## 설정 문서

Firestore `config/app` (Firebase 콘솔에서만 수정. 앱은 읽기만 가능 — `firestore.rules`의 `match /config/app`)

| 필드 | 타입 | 설명 |
|---|---|---|
| `minVersionCode` | number (정수) | 이 값보다 **낮은** `versionCode`는 업데이트 안내가 뜬다. 같으면 통과 |
| `message` | string (선택) | 안내 문구. 없거나 비어 있으면 앱의 기본 문구를 쓴다 |

- `versionCode`는 `app/build.gradle.kts`의 `defaultConfig.versionCode` 값이다 (`versionName`이 아님)
- 콘솔에서 필드 타입을 **number**로 넣는다. 문자열(`"3"`)이나 소수점 아래가 있는 값(`3.5`)이면 확인을 건너뛰고 모두 통과한다 (logcat `AppConfigRepository` 태그에 경고)

## 앱 동작

스플래시에서 로그인 확인 전에 한 번 확인한다 (`SplashViewModel` → `CheckAppVersionUseCase`).
이미 실행 중인 앱(백그라운드에 남아 있던 앱 포함)은 다시 확인하지 않으므로, 값을 올려도 앱을 새로 실행할 때까지는 막히지 않는다.

| 상황 | 결과 |
|---|---|
| 현재 `versionCode` < `minVersionCode` | 스플래시가 끝난 뒤 닫을 수 없는 안내 + "업데이트"(Play 스토어 앱 상세, 없으면 웹 Play 스토어). 뒤로가기는 앱 종료. 진행 중이던 공부 타이머(알림)는 멈춘다 |
| 같거나 높음 / 문서 없음 / `minVersionCode` 없음·잘못된 값 | 기존 흐름 |
| 서버 응답이 2초 안에 없음, 오프라인 | 기기 캐시 값으로 판단. 캐시에도 없으면 통과 |
| 권한 거부 등 그 밖의 읽기 실패 | 통과 |

- 캐시는 앱이 이전에 서버에서 읽은 값이다. 그래서 값을 올린 뒤 **오프라인으로만 실행한 기기**는 다음에 온라인으로 실행할 때 안내가 뜬다
- 디버그 빌드도 같은 규칙을 따르지만, 디버그 빌드는 **개발 프로젝트**(`plant-dev-9df02`)의 `config/app`을 읽는다 (#846, [FIREBASE_PROJECTS.md](FIREBASE_PROJECTS.md)). 디버그에서 확인할 때는 개발 프로젝트의 `config/app`에 값을 넣고, 운영 값은 건드리지 않는다 (운영 값을 올리면 디버그에는 변화가 없고, 그 값보다 낮은 `versionCode`를 쓰는 실제 사용자에게 앱을 새로 실행할 때 안내가 뜬다)
- 이 기능이 들어간 버전부터만 동작한다. 그 전 버전에는 안내를 띄울 수 없다

## 값을 올리는 순서 (배포 시)

예전 앱과 호환되지 않는 변경(보안 규칙·데이터 구조·App Check 강제 등)을 배포할 때:

1. 새 `versionCode`로 빌드해 비공개 테스트 트랙에 올린다
2. Play Console에서 그 빌드가 **검토를 통과해 테스터가 받을 수 있는 상태**인지 확인한다
3. Firebase 콘솔(운영 프로젝트 `plant-82b09`) → Firestore → `config/app`의 `minVersionCode`를 새 `versionCode`로 올린다 (필요하면 `message`도 바꾼다)
4. 호환되지 않는 변경(규칙 배포, App Check 강제 등)을 적용한다
   - 3번 뒤에도 이미 실행 중이던 예전 앱은 다시 실행할 때까지 막히지 않으므로, 그 사이 요청이 거부될 수 있다

⚠️ 1·2보다 먼저 값을 올리면 스토어에 새 버전이 없어 **모든 테스터가 앱을 쓸 수 없다.** 이때는 바로 값을 되돌린다.

App Check 강제 순서는 [APP_CHECK.md](APP_CHECK.md#강제enforce-진행-순서)를 함께 본다.
