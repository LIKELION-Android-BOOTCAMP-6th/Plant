# Play Console 앱 콘텐츠 답변 초안 (#632)

비공개 테스트 트랙에 올리기 전에 Play Console > 정책 > **앱 콘텐츠**에 적을 답변을 미리 정리한 문서다. 콘솔 화면의 질문 문구·항목 이름은 바뀔 수 있으므로, 실제로 입력할 때는 **그 시점의 콘솔 안내를 기준**으로 하고 이 문서와 다르면 이 문서를 고친다.

근거 표시: **(코드)** 레포 코드에서 직접 확인, **(처리방침)** `docs/legal/privacy.md`, **(미확인)** 콘솔·정책 문서로 아직 확인하지 않음.

## 0. 이 문서와 함께 바꿔야 하는 것

앱이 수집하는 데이터, 탈퇴 처리, 포그라운드 서비스가 바뀌면 아래를 같은 PR에서 함께 확인한다.

| 바뀌는 것 | 함께 확인할 곳 |
|-----------|---------------|
| 수집 항목·SDK 추가/설정 변경 | 처리방침(`docs/legal/privacy.md`), 이 문서 2절(데이터 보안), 4절(광고 ID) |
| SDK 추가·Firebase BoM 버전 변경 (광고 ID를 다시 수집하게 될 수 있음) | release 병합 매니페스트(`./gradlew :app:processReleaseMainManifest`, 결과 `app/build/intermediates/merged_manifest/release/processReleaseMainManifest/AndroidManifest.xml`)에 `AD_ID`·`ACCESS_ADSERVICES_*` 권한이 새로 생기지 않았는지, `AndroidManifest.xml`의 광고 ID 설정(#785)이 그대로인지 확인. 새 권한이 생기면 `tools:node="remove"`를 추가하고 4절 "광고 ID" 행 확인 |
| Firebase BoM·Firebase SDK 버전 변경 | Firebase [Play 데이터 공개 안내](https://firebase.google.com/docs/android/play-data-disclosure)와 release 의존성을 다시 대조해 2절 "#781 확인 내용" 표 갱신 (예: `firebase-functions`가 끌어오는 `firebase-iid`가 빠지거나 바뀌면 처리방침 1절 사의 인스턴스 ID 토큰 문장 확인) |
| 의존성 추가·버전 변경 (네이티브 라이브러리 `.so`가 새로 들어오거나 바뀔 수 있음), AGP 버전 변경 (번들 설정이 바뀔 수 있음) | 5절 "16KB 페이지 크기 지원"의 "다시 확인할 때" 절차대로 다시 확인 (#611) |
| 탈퇴 처리(`functions/accountDeletion.js`의 `deleteUserData`), 계정 삭제 안내 1절이 인용하는 탈퇴 경로 문구(`BottomBar.kt` "마이페이지", `MypageScreen.kt` "계정 관리", `AccountManageScreen.kt` 회원탈퇴·확인 창 문구·버튼, `DeleteAccountViewModel.kt` 완료 안내) | 계정 삭제 안내(`docs/legal/account-deletion.md`), 처리방침 3절, 이 문서 3절 |
| `StudyingTimerService`의 서비스 유형·서브타입, 서비스 동작(`onStartCommand`, `START_NOT_STICKY`, 알림 갱신·주기 저장 간격) | `AndroidManifest.xml`, 이 문서 1절 (1절 "녹화 기록"의 영상을 다시 찍을지 포함) |
| 학습 타이머 서비스를 시작·중지하는 곳(`StudyingViewModel`의 `sendServiceIntent` 호출, `StudyingTimerServiceController.stop()` 호출, 알림을 눌렀을 때 여는 화면) | 이 문서 1절 실제 동작 표와 영어 설명, 1절 "녹화 기록"의 영상을 다시 찍을지 |

## 1. 포그라운드 서비스 권한

### 앱의 현재 선언 (코드)

- 권한: `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE`, `POST_NOTIFICATIONS` (`app/src/main/AndroidManifest.xml`)
- 서비스: `StudyingTimerService`, `foregroundServiceType="specialUse"`
- 서브타입(`PROPERTY_SPECIAL_USE_FGS_SUBTYPE`): "User-initiated study stopwatch that keeps counting elapsed time and shows it in an ongoing notification while the timer is running"

### 실제 동작 (코드, `StudyingTimerService.kt`·`StudyingViewModel.kt`)

서비스를 시작·중지하는 곳을 앱 전체에서 검색해 나열했다 (`ACTION_START`·`ACTION_PAUSE`·`ACTION_STOP`·`stopService`·`StudyingTimerServiceController.stop()`). 디버그 빌드 전용 경로는 따로 표시했다.

| 동작 | 코드 |
|------|------|
| 시작: 세션을 시작할 때 목표 입력 창을 닫으면("완료", 또는 "닫기" — 작성한 글이 있으면 "버리기"까지), 일시정지 뒤 "학습하기"를 누를 때, 공부 중에 연 종료 확인 창을 종료하지 않고 닫을 때, 학습 화면에 들어갈 때 같은 화분의 공부 중 백업이 남아 있을 때(일시정지 상태가 아니던 세션). 마지막 경우는 주로 시스템이 백그라운드에서 앱 프로세스를 끝낸 뒤 앱으로 돌아와 학습 화면이 복원될 때다. 앱을 새로 시작하면 보통은 홈의 복구 창이 먼저 떠서 이어서 공부하지 않지만, 쌓인 시간이 0인 백업은 복구 창 대상이 아니라(`isRecoverableBy`: `time > 0L`, 밀리초) 학습 화면에 들어가면 바로 이어짐(목표도 없는 0 백업은 목표 입력 창만 다시 띄움) | `startStopwatch()` → `ACTION_START` → `startForeground(...)` (목표 입력 창 닫기: `onStudyingStatusChange(restore)`, 종료 확인 창 닫기: `onStudyingStatusChange(true)`, 복원: `restoreFromLocalBackup`) |
| 디버그 빌드 전용: 공부 중 "+1h" 버튼은 서비스에 늘어난 시간을 다시 보냄 | `addDebugTime()` → `ACTION_START` (develop 기준 `BuildConfig.DEBUG`일 때만 버튼 표시, #590) |
| 실행 중 알림의 경과 시간을 1초마다 갱신 | `ms - lastNotificationMs >= 1_000L`일 때 `updateNotification(ms)` |
| 실행 중 30초마다 기기에 학습 시간 백업 (강제 종료 뒤 복원용) | `ms - lastSaveMs >= LOCAL_BACKUP_INTERVAL_MS`(`30_000L`)일 때 `saveTime(ms)` |
| 알림을 누르면 앱이 열림. 학습 화면이 남아 있으면 학습 화면으로 돌아오고, 최근 앱에서 밀어서 닫은 뒤라면 로그인 상태일 때 홈이 열려 아래 "홈 화면이 보일 때마다" 줄처럼 서비스가 정리되고 복구 창이 뜸 (세션 만료면 로그인 화면, 업데이트가 필요하면 업데이트 안내가 열리고 같은 줄의 다른 경로로 서비스가 정리됨. 자동 로그인 결과가 로그인 안 됨·실패면 로그인 화면이 열리지만 `SplashViewModel`이 `startSignIn()`만 불러 서비스·알림이 남고, 로그인해 홈이 보일 때 정리됨. 로그인하지 않고 나가면 계속 남음) | `setContentIntent(contentIntent)` (`MainActivity`를 `FLAG_ACTIVITY_SINGLE_TOP or FLAG_ACTIVITY_NEW_TASK`로 엶) |
| 일시정지(일시정지 버튼, 공부 중에 종료 확인 창 열기: "학습종료" 버튼·뒤로 가기) → 서비스와 알림 종료 | `stopStopwatch()` → `ACTION_PAUSE` → `stopForeground(STOP_FOREGROUND_REMOVE)` + `stopSelf(startId)` |
| 학습 종료, 시작한 지 7일이 지난 세션(`stopIfSessionTooOld`), 오류 창 확인(`onErrorConfirmClicked`) → 서비스와 알림 종료 | `ACTION_STOP` → `stopForeground(STOP_FOREGROUND_REMOVE)` + `stopSelf()` |
| 세션 만료, 업데이트 필요 화면, 홈 화면이 보일 때마다(처음 들어올 때 포함) → 남아 있는 서비스 정리. 예: 공부 중 최근 앱에서 밀어서 닫으면 프로세스·서비스·알림은 남고 화면만 사라지며, 그 뒤 알림을 누르면 홈이 열려 서비스·알림이 정리되고 복구 창("이전 학습 기록 발견")이 뜸. 복구 창의 시간은 마지막으로 백업한 시간이라 직전 알림 시간보다 짧을 수 있음 (이 경우 마지막 백업은 학습 화면이 가려질 때 `onScreenStopped`가 쓴 값이거나 그 뒤 서비스의 주기 저장 값) (2026-11-25 SM-N986N Android 13, develop `4d24fa5c` debug 빌드로 확인. 다른 기기·OS는 미확인) | `StudyingTimerServiceController.stop()` → `stopService(...)` (`MainActivity`, `HomeViewModel.onHomeResumed`) |
| 시스템이 서비스를 끝내도 다시 시작하지 않음 | `START_NOT_STICKY` |

### 콘솔 설명 초안 (영어)

> 아래 문단을 그대로 붙여 넣고, 콘솔이 요구하는 글자 수에 맞춰 줄인다

Plant is a study app where users grow a virtual plant with the time they spend studying. The user starts a study session on the study screen: the stopwatch starts when the user finishes or closes the study-goal input dialog at the beginning of a session, or taps the resume button after pausing. Opening the end-session confirmation dialog pauses a running stopwatch, and closing that dialog without ending the session resumes it. While the stopwatch is running, the foreground service keeps counting the elapsed study time and shows it in an ongoing notification while the user switches to other apps (for example, to read study materials). It also periodically saves the elapsed time on the device. Tapping the notification opens the app (the study screen if it is still open). The service runs only while the user's stopwatch is running: it stops when the user pauses or ends the session, and the system does not restart it. A study session can last for hours, and the use is not media playback, location, phone calls, or network data transfer.

- 시간 제한이 있는 유형(예: shortService)이나 다른 유형이 맞지 않는 이유를 한 문장 덧붙일지: 2026-11-27 제출 때 덧붙이지 않고 위 문단을 줄이거나 바꾸지 않고 그대로 넣음 (Android 공식 문서의 유형 목록과 대조하지는 않음). 거절되면 거절 사유를 보고 다시 정한다
- 영상에서 "완료"·"학습하기" 버튼이 보이게 찍어, 위 설명의 "finishes the study-goal input dialog", "resume button"과 맞춰 볼 수 있게 한다

### 영상

- 준비: Android 13 이상은 학습 화면에 처음 들어갈 때 알림 권한을 묻는다(`StudyingScreen`의 `POST_NOTIFICATIONS` 요청). 허용해야 알림이 보이므로, 녹화 전에 허용해 두거나 영상에서 허용하는 장면을 넣는다
- 순서: 학습 화면에 들어가 목표 입력 창에서 "완료" → 타이머 시작 → 홈 버튼으로 앱 나가기 → 알림창에서 시간이 올라가는 것 보여 주기 → 알림 눌러 복귀 → "일시정지"를 누르면 알림이 사라지는 것 보여 주기 → "학습하기"로 다시 시작 → 종료. 녹화 중 최근 앱에서 Plant를 밀어서 닫지 않는다 (밀어서 닫은 뒤 알림을 누르면 학습 화면이 아니라 홈이 열림, 1절 실제 동작 표)
- 링크: YouTube "일부 공개" 등 로그인 없이 볼 수 있는 링크 (2026-11-27 YouTube `watch?v=` 형식 주소로 콘솔에 저장됨. 심사에서 받아들여지는지는 심사 결과로 확인)
- 녹화 빌드: release 빌드로 찍는다 (debug 빌드는 학습 화면에 "+1h [DEBUG]" 버튼이 보임). 영상은 앱 동작이 선언과 같은지 보여 주는 용도라, 영상에 나온 동작과 화면 문구가 심사에 올릴 버전과 같으면 된다 (다시 찍는 기준과 비교할 경로는 아래 "녹화 기록"). 가장 확실한 건 올릴 AAB와 같은 커밋으로 만든 빌드

#### 녹화 기록 (2026-11-27)

- 빌드: develop `4f3d5f28`의 `assembleRelease` (업로드 키 서명, versionName 1.0.0). 이 커밋 이후 영상에 나온 동작이나 화면 문구(아래 "장면 순서"의 버튼·창·알림, 서비스 시작·중지, 알림을 눌렀을 때 여는 화면, 서비스 유형 선언)가 바뀌면 다시 찍는다. 올릴 커밋과 비교할 때 주로 볼 경로: `git log --oneline 4f3d5f28..<올릴 커밋> -- app/src/main/java/com/a32b/plant/presentation/studying app/src/main/java/com/a32b/plant/presentation/home app/src/main/java/com/a32b/plant/presentation/MainActivity.kt app/src/main/java/com/a32b/plant/core/util/TimeFormatter.kt app/src/main/java/com/a32b/plant/core/navigation app/src/main/AndroidManifest.xml app/src/main/res/values/strings.xml app/src/main/res/drawable/ic_notification.xml` (목표 입력 창의 "삭제"·"닫기"와 종료 확인 창의 "취소"는 `strings.xml`의 `common_delete`·`common_close`·`common_cancel`이라, `strings.xml`·`core/navigation`이 결과에 나오면 이 값과 화면 연결이 바뀌었는지 본다. 목록 밖 파일도 화면을 바꿀 수 있어, 결과가 비어도 영상에 보이는 버튼·창·알림 문구는 한 번 대조한다)
- 기기: SM-N986N (Android 13), `adb shell screenrecord`로 녹화, 터치 표시(`show_touches`) 켬, 기기 홈 화면은 아이콘 없이 비움, 목표 입력 자판은 영어. 길이 약 66초, 1080x2316, 소리 없음
- 장면 순서: 홈 "공부 시작" → 알림 권한 창 "허용" → 목표 입력("Mock interview practice") 후 "완료" → 타이머 진행 → 홈 버튼으로 앱 나가기 → 알림창에서 "Plant 학습 중" 알림의 시간 증가 → 알림 눌러 학습 화면 복귀 → "일시정지" → 알림창에 알림 없음 → "학습하기"로 재개 → "학습종료" → 확인 창 "종료" → 결과 화면
- 녹화 중 확인한 것 (adb): 알림을 누른 뒤 앞 화면이 `MainActivity`(앱 매니페스트의 Activity가 `MainActivity` 하나뿐이라 홈이 열려도 같게 나옴. 학습 화면으로 돌아온 것은 작성자가 영상 장면으로 확인), 일시정지 뒤 `dumpsys activity services`에 `StudyingTimerService` 없음, 재개 뒤 다시 있음
- 제출 (2026-11-27): YouTube "일부 공개"로 업로드(세로 3분 이하라 쇼츠로 자동 분류됨, 콘솔에는 `watch?v=` 형식 주소로 입력), 로그인 없이 열리는 것 확인(로그아웃 상태 oEmbed 조회 HTTP 200, 시크릿 창 재생은 작성자 확인). Play Console 앱 콘텐츠 > 포그라운드 서비스 권한에서 "특수 용도 > 기타"를 고르고 위 영어 설명(줄이거나 바꾸지 않음, shortService 문장 없음)과 영상 링크를 넣어 저장함 (심사 결과는 앱을 검토에 보낸 뒤)

### 거절되면

거절 사유를 보고 앱 수정 이슈를 새로 만든다. 검토할 대안:

| 대안 | 설명 | 걸리는 점 |
|------|------|----------|
| 서비스 없이 시작 시각만 저장 | 시작 시각을 저장하고 앱으로 돌아오면 지금 시각과 차이로 계산. 알림 대신 앱 복귀 시 표시 | 학습 중 알림이 없어짐. 기기 시각 변경 대응 필요 |
| 다른 서비스 유형 | 공식 유형 목록에서 학습 타이머에 맞는 유형을 다시 찾음 | 미확인: 맞는 유형이 있는지 |

## 2. 데이터 보안(Data safety)

처리방침 1절의 항목은 모두 아래 "수집 항목" 표 중 한 줄에 넣거나, "넣지 않은 항목" 표에 이유를 적는다. 콘솔의 데이터 유형 이름과 분류는 콘솔에서 확인한다 (미확인). "(분류 미확인)"이 붙은 줄은 어느 유형에 넣을지 콘솔 도움말을 보고 정한다.

### 수집 항목

| 콘솔 데이터 유형 (예상) | 앱의 데이터 | 목적 | 근거 |
|------------------------|-------------|------|------|
| 개인 정보 > 이메일 주소 | Google 계정 이메일 | 계정 관리 | 처리방침 1절 가 |
| 개인 정보 > 이름 | 닉네임 | 앱 기능 (커뮤니티 표시 이름) | 처리방침 1절 나. Play 도움말의 "이름" 정의에 nickname이 들어 있음 |
| 개인 정보 > 이름 | Google 계정의 이름 (Firebase Auth 사용자 기록) | 계정 관리 (앱은 읽지 않음, 미확인: 콘솔의 목적 선택지 중 무엇이 맞는지) | 처리방침 1절 가. Firebase 문서 "Users in Firebase Projects": Google 같은 제공자로 가입하면 제공자가 준 정보로 이름·사진 주소를 채움. 실기기에서 로그인 정보(`FirebaseAuth.currentUser`)에 값이 있는 것을 확인함 (아래 "실기기 확인") |
| 개인 정보 > 사용자 ID | Firebase UID | 계정 관리 | 처리방침 1절 가 |
| 앱 활동 > 앱 상호작용 | 학습 시간, 좋아요·북마크, 출석 체크 기록, 차단 목록(차단 시각 포함), 실시간 학습 현황, 프로필 이미지 선택값(앱이 제공하는 이미지 중 고른 값이라 "사진"이 아님) | 앱 기능 | 처리방침 1절 나·다 |
| 앱 활동 > 앱 상호작용 | Firebase Analytics가 기록하는 앱 사용 이벤트, 앱 실행 횟수·세션 시간 | 분석 | 처리방침 1절 마 |
| 앱 활동 > 기타 사용자 제작 콘텐츠 | 게시글·댓글(게시글에 공유한 학습 기록 포함), 학습 일지, 신고(대상·사유·상세 내용, 신고 일시·처리 상태 포함), 버그 제보·개선 제안(분류·내용·재현 방법, 작성 일시 포함) | 앱 기능, 서비스 개선 | 처리방침 1절 다·라 |
| 앱 활동 (분류 미확인) | 화분(학습 계획) 데이터, 골드·아이템 보유량, 보너스 박스 열기 결과 기록, 가입 동의 기록, 가입·최근 로그인 시각 | 앱 기능, 계정 관리 | 처리방침 1절 가·다 |
| 앱 정보 및 성능 > 비정상 종료 로그·진단 | Crashlytics 오류 보고서·사용 세션 정보·전송 환경 정보(언어·국가 설정, 통신사 국가 코드 제외), 버그 제보·개선 제안의 앱 버전, 버그 제보의 기기 모델·Android 버전, Analytics의 기기 정보(OS 버전·기기 모델) | 분석 | 처리방침 1절 라·마·바 |
| 기기 또는 기타 ID | 앱 인스턴스 ID, Firebase 설치 ID, Crashlytics 설치 식별자 (광고 ID는 수집하지 않음, 4절 "광고 ID" 행) | 분석 | 처리방침 1절 마·바 |
| 기기 또는 기타 ID (분류 미확인) | 로그인 세션 식별값 | 계정 관리 (다른 기기 로그인 시 이전 기기 로그아웃) | 처리방침 1절 다 |
| 기기 또는 기타 ID (목적 미확인) | Firebase 인스턴스 ID 토큰 (함수 호출 때 `Firebase-Instance-ID-Token` 헤더) | 앱 기능 (앱 서버 코드는 쓰지 않음) | 처리방침 1절 사. 아래 "#781 확인 내용" |
| 위치 > 대략적인 위치 | Analytics가 IP 주소 일부를 가린 값으로 추정한 위치 | 분석 | 처리방침 1절 마. Play 도움말 FAQ: IP 주소로 위치를 정하면 그 위치 유형으로 신고 |
| 앱 정보 및 성능 > 기타 앱 성능 데이터 (분류 미확인) | 앱 무결성 확인 정보 (App Check·Play Integrity 토큰) | 사기 예방, 보안, 규정 준수 | 처리방침 1절 사 |

### 넣지 않은 항목

| 항목 | 이유 |
|------|------|
| 기기에만 저장되는 정보 (처리방침 1절 아) | 서버로 보내지 않음 (미확인: 콘솔의 "수집" 정의와 맞는지) |
| 국가 및 언어 설정 (처리방침 1절 마), Crashlytics 전송 환경 정보 중 언어·국가 설정과 통신사 국가 코드 (1절 바) | 미확인: "대략적인 위치" 등 어느 유형에 해당하는지 콘솔 도움말로 확인한 뒤 위 표로 옮긴다. 1절 바의 나머지 전송 환경 정보는 위 진단 줄에 넣었다 |
| IP 주소 (Authentication·Cloud Functions, 처리방침 1절 사) | Play 데이터 유형 목록에 IP 주소 항목이 따로 없고, Play 도움말 FAQ는 IP 주소를 "based on their particular usage and practices" 신고하라고 함. 앱은 이 IP로 위치를 정하지 않음(코드: 앱·`functions/`에서 IP를 읽는 곳 없음). 미확인: 보안 목적의 IP 수집을 어느 유형에 넣어야 하는지 콘솔 도움말로 확인 |
| Firebase 사용 환경 정보 (처리방침 1절 사) | Firebase 안내: 이용자·기기 식별값과 연결하지 않음. 미확인: 신고 대상인지 |
| Google 계정의 프로필 사진 주소 (처리방침 1절 가) | 이미지가 아니라 Google이 준 사진 주소(URL)이고, 앱은 읽거나 표시하지 않음. 미확인: Play의 "사진" 유형에 해당하는지 콘솔 도움말로 확인한 뒤 해당하면 위 표로 옮긴다 |
| 사진·정확한 위치·연락처·금융 정보 | 수집하지 않음 (프로필 사진 주소는 위 행 참고) |

### #781 확인 내용

Firebase [Play 데이터 공개 안내](https://firebase.google.com/docs/android/play-data-disclosure)(2026-11-19 갱신본, 2026-11-26 원문 확인)와 앱의 release 의존성(`./gradlew :app:dependencies --configuration releaseRuntimeClasspath`, firebase-bom 34.10.0)을 대조했다.

| SDK (release에 들어가는 것) | Firebase 안내의 수집 항목 | 처리 |
|------|------|------|
| `firebase-auth` 24.0.1 | IP 주소(가입·인증 보안·남용 방지), Firebase user agent, Auth SDK user agent 문자열, Firebase Android App ID, 표시 이름(개발자가 넣은 경우), 이메일, 사용자 ID, 사용 방식에 따라: 전화번호, Phone Auth용 Play Integrity 토큰, reCAPTCHA Enterprise 토큰, 제3자 로그인 제공자의 연락처 정보, Game Center ID | 전화번호·Phone Auth용 토큰·Game Center ID는 해당 없음(앱의 로그인은 `AuthRemoteDataSourceImpl`의 `signInWithCredential`(Google) 한 곳뿐). reCAPTCHA는 아래 `recaptcha` 행. 제3자 로그인 제공자(Google)의 정보는 1절 가(이메일, 이름·사진 주소). 처리방침 1절 가(이름·사진 주소. Google 로그인 때 제공자 정보로 채워지는 것은 Firebase 문서 "Users in Firebase Projects"와 아래 실기기 확인)·사(IP, Firebase user agent는 사용 환경 정보). Auth SDK user agent 문자열(FirebaseUI 사용 여부, SDK 버전, 플랫폼)은 내용이 사용 환경 정보와 겹쳐 따로 적지 않음 (미확인: 안내에 이용자와 연결하는지는 적혀 있지 않음). App ID는 앱 식별값이라 제외 |
| `firebase-functions` 22.1.0 | 함수 이름, IP 주소, FCM 토큰("collected independently of whether the app includes or uses the FCM SDK") | 1절 사. 앱에 `firebase-messaging`은 없지만 `firebase-functions`가 `firebase-iid` 21.1.0을 직접 끌어옴. 라이브러리 바이트코드에서 `FirebaseContextProvider`가 `FirebaseInstanceIdInternal.getToken()`을 읽고, `FirebaseFunctions`가 값이 있으면 `Firebase-Instance-ID-Token` 헤더로 보내는 것을 확인. 실기기(아래 "실기기 확인")에서 토큰 저장 파일이 없던 상태에서 함수를 한 번 부른 뒤 저장 파일에 토큰 항목이 생김 → 토큰이 없을 때의 호출에는 값이 없고, 발급이 끝난 뒤의 호출부터 실림(바이트코드 기준. 헤더 자체는 네트워크로 보지 않음). 함수 이름은 개인 정보가 아니라 제외 |
| `firebase-appcheck-playintegrity` 19.0.2 (`firebase-appcheck` 19.0.2) | Firebase user agent, Play Integrity 무결성 토큰 | 1절 사. Play Integrity [데이터 보안 안내](https://developer.android.com/google/play/integrity/terms#data-safety)의 "Always collected" 항목 중 앱 정보, 라이선스 상태, 기기 인증 정보를 적음. 요청 값(`requestHash`·`nonce`)은 App Check가 만든 요청 값이라 제외. 환경 정보 선택 수집 항목은 앱이 켰는지 미확인이라 적지 않음. debug 빌드의 디버그 제공자는 출시 빌드에 없음 |
| `firebase-firestore` 26.1.1 | Firebase user agent, 요청에 사용자 ID | 1절 사(사용 환경 정보). 사용자 ID는 1절 가 |
| `firebase-analytics` 23.0.0 | Firebase 페이지에 표 없음 → [Analytics 도움말](https://support.google.com/analytics/answer/11582702): 앱 인스턴스 ID, 광고 ID, 일부 가린 IP로 추정한 대략적인 위치, 인앱 구매, 앱 수명 주기 이벤트, (설정 시) User-ID·Google 신호 계정 정보 | 1절 마에 대략적인 위치 추가. 광고 ID는 #785에서 수집을 끔(4절 "광고 ID" 행). 인앱 구매 없음(결제 SDK 없음), `setUserId` 호출 없음(코드 검색). Google 신호 사용 여부는 미확인 (Analytics 관리 화면에서 확인) |
| `firebase-crashlytics` 20.0.4, `firebase-sessions` 3.0.4, `firebase-installations` 19.1.0 | 처리방침 1절 바에 이미 반영. `firebase-installations`는 Firebase user agent도 수집 | Firebase user agent는 1절 사(사용 환경 정보, "로그인하기 전 앱을 실행할 때부터 전송될 수 있습니다"). 나머지는 변경 없음 |
| `com.google.android.play:integrity` 1.4.0 (`firebase-appcheck-playintegrity`가 1.4.0, `firebase-auth`와 `recaptcha`가 1.3.0을 요청해 1.4.0으로 맞춰짐) | Firebase 안내에 별도 항목 없음. Play Integrity 데이터 보안 안내 기준 | 위 App Check 행과 같음 |
| `com.google.android.recaptcha:recaptcha` 18.6.1 (`firebase-auth`가 끌어옴) | Firebase 안내 Authentication 절: reCAPTCHA Enterprise로 Authentication 흐름을 보호할 때 토큰 수집 | 적지 않음: 앱은 이메일·전화 인증이 없고 Google 로그인만 씀. 미확인: Firebase 콘솔 Authentication의 reCAPTCHA 설정(켜져 있으면 처리방침 1절 사·2절·9절, 계정 삭제 안내 3절 다, 개정 이력을 함께 고침) |
| `firebase-iid` 21.1.0 (`firebase-functions`가 끌어옴) | Firebase 안내에 별도 항목 없음 | 위 `firebase-functions` 행의 인스턴스 ID 토큰 출처 |
| `firebase-messaging` | — | release 의존성에 없음 |
| `firebase-appcheck-debug` | — | `debugImplementation`이라 release에 없음 |
| `androidx.credentials:credentials`, `credentials-play-services-auth`, `googleid` (Google 로그인 화면) | Firebase 안내 대상 아님 | 제외: Google 계정 로그인 화면 자체는 Google이 처리 (이 문서 범위 밖) |

Google 계정 이름·사진 주소: 앱 코드는 읽지 않음(코드: `displayName`·`photoUrl` 사용 없음). Firebase 문서 "Users in Firebase Projects"는 Google 같은 제공자로 가입하면 제공자가 준 정보로 사용자 기록의 이름·사진 주소를 채운다고 적음(문서 기준). 실기기에서 로그인 정보(`FirebaseAuth.currentUser`)에 값이 있는 것을 확인함(아래 "실기기 확인". Firebase 콘솔·Admin SDK로 서버 사용자 기록을 직접 보지는 않음). 탈퇴 시 `deleteAuthUser`(`functions/index.js`)가 `getAuth().deleteUser(uid)`로 사용자 기록을 지우므로 함께 삭제됨.

실기기 확인 (2026-11-26, SM-N986N Android 13, 앱 코드는 develop `9c6921fe`와 같은 debug 빌드에 임시 로그를 넣어 확인한 뒤 코드는 되돌림, 운영 Firebase, Google 로그인 계정 1개):

- `checkAttendance` 호출 직전 `FirebaseAuth.currentUser`의 `displayName`·`photoUrl`과 `providerData`(`firebase`, `google.com`)의 같은 값이 모두 비어 있지 않음 (값은 로그에 남기지 않고 있음/없음만 기록)
- 토큰 저장 파일(`shared_prefs/com.google.android.gms.appid.xml`)이 없던 상태에서 출석 체크로 함수를 한 번 호출한 뒤 파일이 생기고 토큰 항목(`|T|<발신자 번호>|*`)이 생김 (`run-as`로 항목 이름과 항목 값 안에 `token` 키가 있는 것까지만 확인, 토큰 값은 보지 않음)
- 미확인: 다른 계정(Google 계정에 이름·사진이 없는 경우), release 빌드. 이 두 값은 Auth 서버·`firebase-iid`가 채우는 것이라 빌드 종류와는 관계없어 보임(미확인)

### 그 밖의 질문

| 질문 | 답변 초안 | 근거 |
|------|----------|------|
| 전송 중 암호화 | 예 | 처리방침 8절 (Firebase는 HTTPS) |
| 사용자가 데이터 삭제를 요청할 수 있음 | 예 (앱 내 탈퇴 + 계정 삭제 안내 페이지) | 이 문서 3절 |
| 제3자와 공유 | 아니오. Play 도움말은 개발자를 대신해 처리하는 "서비스 제공자"(Firebase)로의 전송을 공유로 보지 않음 | 처리방침 5절 |
| 커뮤니티 게시글이 다른 이용자에게 공개됨 | 미확인: 이용자가 스스로 공개하는 것이 "공유"에 해당하는지 콘솔 도움말로 확인 | 처리방침 1절 다 |

## 3. 계정 삭제

- 계정 삭제 URL: https://plant-82b09.web.app/account-deletion.html (원본 `docs/legal/account-deletion.md`, 배포 절차 `docs/LEGAL_HOSTING.md`)
- 앱 안 경로: 마이페이지 > 계정 관리 > 회원탈퇴 → 확인 2번 → Google 계정 재확인 (코드: `AccountManageScreen.kt`)
- 앱 없이 요청: 문의 메일 (안내 페이지 2절). 운영자 처리 절차: `docs/ACCOUNT_DELETION_REQUEST.md` (#778)
- 계정을 유지한 채 일부만 삭제: 앱에서 직접 지울 수 있는 것은 내 게시글·댓글, 좋아요·북마크(해제), 화분·학습 기록, 커뮤니티 활동 내역(선택 삭제), 차단(해제). 신고·제보 내용 속 개인정보는 메일로 요청 (안내 페이지 3절 나). 콘솔에 일부 삭제 방법을 따로 적는 칸이 있는지는 콘솔에서 확인 (미확인)
  - 코드: `CommunityDetailViewModel.deletePost`·`deleteComment`·`ToggleLikeUseCase`·`ToggleBookmarkUseCase`, `StudyPlanDetailViewModel`(`DeleteEntirePotUseCase`·`DeleteStudyLogUseCase`), `CommunityActivityViewModel.deleteSelected`, `BlockedUsersViewModel`(`UnblockUserUseCase`)

## 4. 그 밖의 선언

| 항목 | 답변 초안 | 근거·비고 |
|------|----------|----------|
| 개인정보처리방침 URL | https://plant-82b09.web.app/privacy-policy.html | `LegalUrls.PRIVACY_POLICY` |
| 광고 포함 | 아니오 | 광고 SDK 없음 (코드: `app/build.gradle.kts`) |
| 광고 ID | 사용 안 함 | #785 결정 (#707의 "사용함, 분석"을 바꿈). 타겟층에 13~15세·16~17세를 넣으면 Play 가족 정책(어린이·나이를 모르는 사용자의 광고 ID 전송 금지)이 적용될 수 있어 수집을 끔. `AndroidManifest.xml`에서 `google_analytics_adid_collection_enabled`를 `false`로 두고, `firebase-analytics`가 넣는 `com.google.android.gms.permission.AD_ID`·`android.permission.ACCESS_ADSERVICES_AD_ID`·`android.permission.ACCESS_ADSERVICES_ATTRIBUTION`을 `tools:node="remove"`로 뺌. 수집을 끈 AAB를 올린 뒤에 선언을 바꾼다 (2026-11-30 콘솔에 "아니요"로 저장함, 6절 확인 목록) |
| 앱 액세스 권한 | 로그인 필요. 심사용 Google 계정을 제공 (계정 준비됨. 이메일·비밀번호는 콘솔에만 적고 레포·이슈에 남기지 않음) | 첫 로그인 때 만 14세 이상 확인·약관 동의·닉네임 설정이 필요하고, 다른 기기에서 같은 계정으로 로그인하면 이전 기기는 로그아웃된다는 점을 함께 적기 |
| 타겟층 | 13~15세, 16~17세, 18세 이상 | 약관상 만 14세 이상만 가입 (`docs/legal/terms.md` 제4조 2항). 13~15세·16~17세 구간은 Play 가족 정책 요구사항이 적용될 수 있어 광고 ID 수집을 끔 (위 "광고 ID" 행, #785) |
| 콘텐츠 등급 설문 | 사용자 간 소통(게시글·댓글) 있음, 사용자 제작 콘텐츠 있음, 실제 돈으로 사는 상품 없음(골드는 앱 안 보상으로만 얻음) | 결제 SDK 없음 (코드) |
| 사용자 제작 콘텐츠 관리 | 게시글·댓글 신고, 신고 5건 이상이면 블라인드, 사용자 차단(차단한 사용자의 글·댓글을 내 화면에서 숨김, 마이페이지 > 차단 목록에서 해제) | (코드) `Post.kt`의 `BLIND_REPORT_THRESHOLD = 5`, #660 |
| 정부 앱·금융 기능·건강 앱 | 해당 없음 | |

## 5. 비공개 테스트 트랙

- 테스터 목록(이메일·Google 그룹), 국가, 스토어 등록 정보(앱 이름·설명·스크린샷·아이콘)
  - 2026-11-29 "비공개 테스트 - Alpha" 트랙에 테스터 목록(이메일 목록 14명, 팀원 계정 5개 포함)·의견 이메일·국가(대한민국) 저장함. 자세한 내용은 `docs/CLOSED_TEST_TESTER_GUIDE.md` 2부 "Play Console 설정"
- 개발자 계정 종류: 개인 (2026-11-28 콘솔 "내 정보"에서 확인). 2023-11-13 이후 만든 개인 계정이라 프로덕션 신청 전에 비공개 테스트 12명·14일 조건이 붙음 (근거는 `docs/CLOSED_TEST_TESTER_GUIDE.md` 2부 "개발자 계정 종류 확인")
- 올릴 파일: #621 서명 AAB

### 16KB 페이지 크기 지원 (#611)

Google Play는 targetSdk 35 이상인 앱에 64비트 기기에서의 16KB 메모리 페이지 크기 지원을 요구하고, 지원하지 않는 업데이트는 2027-02-01부터 출시할 수 없다 (Android 개발자 문서 [Support 16 KB page sizes](https://developer.android.com/guide/practices/page-sizes)의 "Google Play compatibility requirement" 절, 2026-11-30 확인). 이 앱은 직접 만든 네이티브 코드가 없어(`ndk`·`jniLibs` 설정 없음) 의존성이 넣는 `.so`를 확인했다. 같은 문서가 함께 보라고 하는 "페이지 크기를 가정하는 코드"는 `app/src`의 `.kt`·`.java`에서 `4096`·`PAGE_SIZE`·`_SC_PAGESIZE`·`sysconf`·`mmap`·`loadLibrary`·`pageSize`를 찾아 없음을 확인했다 (2026-11-30. 걸린 줄은 모두 커뮤니티 글 목록에서 한 번에 불러올 글 개수(`pageSize` 매개변수, `POST_PAGE_SIZE`, `CommunityListViewModel`의 `PAGE_SIZE`)라 메모리 페이지와 관계없음).

**2026-11-30 로컬 확인 (vc2 AAB, main `3d6c6e9e`에서 만든 `bundleRelease` 결과. develop `8a774649`와의 차이는 `docs/API_KEY_OAUTH.md`뿐)**

| 확인 항목 | 결과 | 방법 |
|-----------|------|------|
| AAB에 들어 있는 `.so` | 8개: `libandroidx.graphics.path.so`, `libdatastore_shared_counter.so` × ABI 4개(arm64-v8a, armeabi-v7a, x86, x86_64) | `unzip -l <AAB> \| grep '\.so$'` |
| `.so`를 넣는 라이브러리 | `androidx.graphics:graphics-path:1.0.1`(`androidx.compose.ui:ui-graphics:1.11.2`가 끌어옴), `androidx.datastore:datastore-core:1.2.1` | `./gradlew :app:dependencies --configuration releaseRuntimeClasspath`, Gradle 캐시의 두 AAR 안에 `.so` 4개씩 있음 |
| ELF `LOAD` 세그먼트 정렬 | 8개 파일의 모든 `LOAD` 세그먼트가 `0x4000`(16KB) | NDK `llvm-readelf -lW <파일>.so` (NDK 28.2.13676358) |
| 번들 설정의 네이티브 라이브러리 처리 | 압축 안 함 + 16KB 정렬 (`BundleConfig.pb`의 `optimizations.uncompress_native_libraries`가 `enabled = 1`, `alignment = 2`. bundletool 1.18.3 클래스에서 2가 `PAGE_ALIGNMENT_16K_VALUE`) | AAB의 `BundleConfig.pb`를 protobuf로 읽고, `javap -constants`로 bundletool의 `Config$UncompressNativeLibraries$PageAlignment` 값 확인 |

- 결론: 로컬 기준으로는 16KB 미지원 `.so`가 없다. 라이브러리 버전을 올릴 필요 없음
- Play Console 확인 (2026-11-30): 내부 테스트에 올린 versionCode 2 번들의 **메모리 페이지 크기**가 "16KB 지원"으로 표시됨. 위치: "최신 버전 및 번들" 화면의 최신 App Bundle 표에서 해당 버전 코드 줄의 화살표(→)를 눌러 연 번들 세부정보
  - 콘솔 안내 문구: Google이 감지할 수 없는 라이브러리를 쓰거나 코드가 특정 페이지 크기를 가정하면 여전히 오류가 날 수 있음. 이 앱은 위 표의 `.so` 2종 외에 네이티브 코드가 없다
- 하지 않은 검사: bundletool로 APK를 직접 만들어 `zipalign -c -P 16`으로 보는 검사 (Gradle 캐시의 bundletool 1.18.3 jar는 `Main-Class`가 없어 단독 실행이 안 됨). 콘솔 표시로 대신함
- 다시 확인할 때 (0절의 의존성·AGP 버전 변경 때)
  1. `./gradlew :app:bundleRelease`로 AAB를 다시 만든다 (결과 `app/build/outputs/bundle/release/app-release.aab`. 서명 값이 없으면 서명 없이 만들어지지만 정렬 확인에는 상관없음)
  2. `unzip -q <AAB> -d <임시 폴더>`로 전부 푼다 (`unzip <AAB> 'base/lib/*'`처럼 경로 패턴을 주면 Git Bash의 unzip에서 `filename not matched`로 아무것도 꺼내지 못한 적이 있음)
  3. 그 안의 **모든** `.so`(새로 생긴 것만이 아니라 이름이 같은 것도. 버전이 바뀌면 내용만 바뀔 수 있음)를 `llvm-readelf -lW`로 열어 `LOAD` 정렬이 `0x4000` 이상인지 확인한다. 같은 출력에 `GNU_RELRO`가 있으면 위 개발자 문서의 "Check the RELRO security flag" 절 조건도 확인한다
  4. AGP를 바꿨으면 위 표 "번들 설정의 네이티브 라이브러리 처리" 행의 방법으로 `BundleConfig.pb`의 정렬 값도 확인한다. 단독 실행되는 bundletool이 있으면 `bundletool dump config --bundle=<AAB>` 결과에 `PAGE_ALIGNMENT_16K`가 있는지 보면 된다 (위 개발자 문서 기준, 이 명령은 직접 실행하지 않음). 콘솔 표시가 이 값까지 보는지는 미확인
  5. 새 AAB를 올리면 6절의 콘솔 표시도 그 버전으로 다시 확인한다

## 6. 입력 전 확인 목록

체크한 줄은 괄호 안 확인 날짜 기준이다. 처리방침·계정 삭제 안내를 다시 배포하거나, 탈퇴 처리(`functions/accountDeletion.js`, `functions/index.js`의 `deleteAccount`)·`firestore.rules`·색인·스토어 등록정보의 앱 이름이나 개발자 이름·`docs/ACCOUNT_DELETION_REQUEST.md`를 바꾸면, 콘솔 입력 전에 해당 줄을 다시 확인한다.

- [x] 계정 삭제 안내 페이지가 배포되어 로그인 없이 열린다 (2026-11-26 배포 확인, #632. 2026-11-30 로그인 없이 받은 `account-deletion.html`이 HTTP 200이고 develop 빌드와 같음)
- [x] 운영 Firestore에 `users/{uid}/blocks` 규칙이 배포되어 있다 (사용자 차단 설명 전에) (지금 운영 규칙은 2026-11-27 #779 배포본. 2026-11-30 운영 규칙이 develop `firestore.rules`와 같음)
- [ ] 2절의 "(분류 미확인)"·"(목적 미확인)"·"미확인" 줄(IP 주소, 앱 무결성 확인 정보, Firebase 인스턴스 ID 토큰, Firebase 사용 환경 정보, Google 계정 프로필 사진 주소, Google 계정 이름의 목적 등)을 콘솔 도움말로 확인해 정했다 (괄호 안 항목은 #781에서 정하지 못하고 넘긴 것)
- [x] 최신 처리방침(#779·#785 반영본, 2026년 11월 27일 시행)이 배포되어 있다 (2026-11-27 Hosting 배포. 2026-11-30 운영 `privacy-policy.html`이 develop 빌드와 같음)
- [ ] 배포된 처리방침과 데이터 보안 답변의 항목이 같다 (데이터 보안 양식 입력 때 대조)
- [x] 광고 ID 선언을 "사용 안 함"으로 바꾸기 전에, 광고 ID 수집을 끈 AAB(#785)를 올렸다 (4절 "광고 ID" 행) (2026-11-30: Play에 올린 versionCode 2(#777, main `3d6c6e9e`, PR #795 포함. `docs/API_KEY_OAUTH.md` "다시 볼 때")를 Play 스토어로 설치한 SM-F711N(Android 15, 설치 시각 19:41)에서 요청 권한에 `AD_ID`·`ACCESS_ADSERVICES_*`가 없고, 20:54 Analytics 업로드 묶음 1개의 `resettable_device_id`가 빈 값(`app_instance_id`는 있음)임을 FA 로그로 확인. 그 뒤 콘솔 광고 ID 선언을 "아니요"로 저장. 그전에 콘솔에 저장되어 있던 값은 미확인. 데이터 보안 양식은 아직 입력 전이라 광고 ID를 뺄 것이 없고, 입력할 때 2절대로 광고 ID를 넣지 않는다)
- [x] 포그라운드 서비스 영상 링크가 로그인 없이 열린다 (2026-11-27, 1절 "녹화 기록")
- [x] #781(IP 주소·App Check 토큰의 처리방침 반영)이 끝났다 (데이터 보안 양식 입력 전에) (2026-11-26 닫힘, PR #790. 반영한 문장이 운영 처리방침(11월 27일 시행본)에 들어 있음을 2026-11-30 확인)
- [x] #778(메일로 받은 삭제 요청 처리 도구)이 준비되어 있다 (처리방침 9절이 2026년 11월 21일 시행본부터 가입을 마치지 않은 계정의 메일 삭제 요청을 안내하고, 11월 26일 시행본은 4절·6절에서 앱 없이 삭제하려는 경우까지 넓히며, 계정 삭제 URL을 등록하면 더 늘어남) (2026-11-26 닫힘, PR #789: `functions/scripts/deleteAccountByEmail.js`, 절차 `docs/ACCOUNT_DELETION_REQUEST.md`. 운영 서버에서 실행한 기록은 없음 (`docs/ACCOUNT_DELETION_REQUEST.md` 1절, 2026-11-30 기준))
- [x] 계정 삭제 안내 페이지에 스토어 등록 정보의 앱 이름 또는 개발자 이름이 나온다 (Play 계정 삭제 요구사항 도움말(answer 13327111)은 웹 링크가 스토어 등록정보에 보이는 앱 이름이나 개발자 이름 중 하나를 언급하면 된다고 함, 2026-11-30 원문 확인) (2026-11-30: 앱 이름은 둘 다 `Plant`(#786, `docs/PLAY_STORE_LISTING.md` "앱 이름"). 개발자 이름은 안내 페이지 4절이 "김태환 (taehwan-dev)"이고, 스토어에 보이는 개발자 이름은 미확인(Play Console 첫 화면 머리글의 계정 이름은 "zickk"))
- [x] #779(탈퇴 시 다른 이용자의 차단 목록에 있는 내 기록 삭제)의 함수·색인·규칙이 운영에 배포되어 있다 (처리방침·계정 삭제 안내 11월 27일 시행본이 "탈퇴 시 삭제"로 안내함) (함수·규칙은 2026-11-27 배포, 색인은 배포 시각을 조회하지 않음. 2026-11-30 확인: 운영 `deleteAccount` 갱신 시각이 PR #794 머지 뒤(2026-11-27 01:22 KST)이고 그 뒤 `functions/accountDeletion.js`와 `functions/index.js`의 `deleteAccount` 변경 없음(배포된 소스와 직접 비교하지는 않음), `blocks`의 `blockedUid` 컬렉션 그룹 색인 READY, 운영 규칙이 develop과 같음)
- [x] 올린 AAB의 번들 세부정보("최신 버전 및 번들" 화면에서 해당 버전 코드 줄의 화살표)에 16KB 페이지 크기 경고 없이 "16KB 지원"으로 표시된다 (#611. 2026-11-30 versionCode 2 번들 "16KB 지원" 확인, 5절 "16KB 페이지 크기 지원". AAB를 새로 올리면 그 버전으로 다시 확인)
- [x] #779의 앱 변경(차단할 때 `blockedUid`를 함께 저장)이 Play에 올라가 있다 (#777에서 main으로 만드는 AAB부터) (2026-11-30: Play에 올린 versionCode 2는 main `3d6c6e9e`로 만든 것이고(`docs/API_KEY_OAUTH.md` "다시 볼 때"), main에 차단 기능(#660, `da04dacc`)과 `BlockedUserDto`에 `blockedUid`를 넣은 #779 커밋 `5ad95508`이 들어 있음을 git으로 확인. Play 설치본에서 차단을 실행해 저장된 문서를 보지는 않음)
