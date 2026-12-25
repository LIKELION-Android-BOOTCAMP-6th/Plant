# Play Console 앱 콘텐츠 답변 초안 (#632)

비공개 테스트 트랙에 올리기 전에 Play Console > 정책 > **앱 콘텐츠**에 적을 답변을 미리 정리한 문서다. 콘솔 화면의 질문 문구·항목 이름은 바뀔 수 있으므로, 실제로 입력할 때는 **그 시점의 콘솔 안내를 기준**으로 하고 이 문서와 다르면 이 문서를 고친다.

근거 표시: **(코드)** 레포 코드에서 직접 확인, **(처리방침)** `docs/legal/privacy.md`, **(미확인)** 콘솔·정책 문서로 아직 확인하지 않음.

## 0. 이 문서와 함께 바꿔야 하는 것

앱이 수집하는 데이터, 탈퇴 처리, 포그라운드 서비스가 바뀌면 아래를 같은 PR에서 함께 확인한다.

| 바뀌는 것 | 함께 확인할 곳 |
|-----------|---------------|
| 수집 항목·SDK 추가/설정 변경 | 처리방침(`docs/legal/privacy.md`), 이 문서 2절(데이터 보안), 4절(광고 ID). 2절 답변이 바뀌면 Play Console 데이터 보안 양식도 다시 입력해 저장하고, "CSV 파일로 내보내기"로 2절 "콘솔 입력 기록"처럼 다시 대조한다 (2026-12-01부터 콘솔에 값이 저장되어 있음) |
| release 빌드의 R8 설정(`isMinifyEnabled`·`isShrinkResources`, #631에서 켬)이나 `app/proguard-rules.pro` 변경 | 5절 "R8과 매핑 파일". Firestore와 주고받는 클래스가 `data/model` 밖에 있으면 keep 규칙이 적용되지 않으므로 위치도 확인 |
| SDK 추가·Firebase BoM 버전 변경 (광고 ID를 다시 수집하게 될 수 있음) | release 병합 매니페스트(`./gradlew :app:processReleaseMainManifest`, 결과 `app/build/intermediates/merged_manifest/release/processReleaseMainManifest/AndroidManifest.xml`)에 `AD_ID`·`ACCESS_ADSERVICES_*` 권한이 새로 생기지 않았는지, `AndroidManifest.xml`의 광고 ID 설정(#785)이 그대로인지 확인. 새 권한이 생기면 `tools:node="remove"`를 추가하고 4절 "광고 ID" 행 확인 |
| Firebase BoM·Firebase SDK 버전 변경 | Firebase [Play 데이터 공개 안내](https://firebase.google.com/docs/android/play-data-disclosure)와 release 의존성을 다시 대조해 2절 "#781 확인 내용" 표 갱신 (예: `firebase-functions`가 끌어오는 `firebase-iid`가 빠지거나 바뀌면 처리방침 1절 사의 인스턴스 ID 토큰 문장 확인) |
| 의존성 추가·버전 변경 (네이티브 라이브러리 `.so`가 새로 들어오거나 바뀔 수 있음), AGP 버전 변경 (번들 설정이 바뀔 수 있음) | 5절 "16KB 페이지 크기 지원"의 "다시 확인할 때" 절차대로 다시 확인 (#611) |
| 탈퇴 처리(`functions/accountDeletion.js`의 `deleteUserData`), 계정 삭제 안내 1절이 인용하는 탈퇴 경로 문구(`BottomBar.kt` "마이페이지", `MypageScreen.kt` "계정 관리", `AccountManageScreen.kt` 회원탈퇴·확인 창 문구·버튼, `DeleteAccountViewModel.kt` 완료 안내) | 계정 삭제 안내(`docs/legal/account-deletion.md`), 처리방침 3절, 이 문서 3절 |
| `StudyingTimerService`의 서비스 유형·서브타입, 서비스 동작(`onStartCommand`, `START_NOT_STICKY`, 알림 갱신·주기 저장 간격) | `AndroidManifest.xml`, 이 문서 1절 (1절 "녹화 기록"의 영상을 다시 찍을지 포함) |
| 학습 타이머 서비스를 시작·중지하는 곳(`StudySessionController`가 부르는 `StudyingTimerLauncher`, 알림의 일시정지·재생 버튼, 알림을 눌렀을 때 여는 화면) | 이 문서 1절 실제 동작 표와 영어 설명, 1절 "녹화 기록"의 영상을 다시 찍을지 |

## 1. 포그라운드 서비스 권한

### 앱의 현재 선언 (코드)

- 권한: `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE`, `POST_NOTIFICATIONS` (`app/src/main/AndroidManifest.xml`)
- 서비스: `StudyingTimerService`, `foregroundServiceType="specialUse"`
- 서브타입(`PROPERTY_SPECIAL_USE_FGS_SUBTYPE`): "User-initiated study stopwatch that keeps counting elapsed time and shows it in an ongoing notification while the timer is running"

### 실제 동작 (코드, `StudySessionController.kt`·`StudyingTimerService.kt`·`StudyingNotifications.kt`)

서비스를 시작·중지하는 곳을 앱 전체에서 검색해 나열했다 (`ACTION_START`·`ACTION_PAUSE`·`ACTION_RESUME`·`ACTION_SYNC`·`stopService`). 화면 버튼과 알림 버튼은 모두 `StudySessionController`를 거친다 (#883). 디버그 빌드 전용 경로는 따로 표시했다.

| 동작 | 코드 |
|------|------|
| 시작: 세션을 시작할 때 목표 입력 창을 닫으면("완료", 또는 "닫기" — 작성한 글이 있으면 "버리기"까지), 일시정지 뒤 "학습하기"를 누를 때, 공부 중에 연 종료 확인 창을 종료하지 않고 닫을 때, 학습 화면에 들어갈 때 같은 화분의 공부 중 백업이 남아 있을 때(일시정지 상태가 아니던 세션). 마지막 경우는 주로 시스템이 백그라운드에서 앱 프로세스를 끝낸 뒤 앱으로 돌아와 학습 화면이 복원될 때다. 앱을 새로 시작하면 보통은 홈의 복구 창이 먼저 떠서 이어서 공부하지 않지만, 쌓인 시간이 0인 백업은 복구 창 대상이 아니라(`isRecoverableBy`: `time > 0L`, 밀리초) 학습 화면에 들어가면 바로 이어짐(목표도 없는 0 백업은 목표 입력 창만 다시 띄움) | `StudyingViewModel.startStopwatch()` → `StudySessionController.start()` → `ACTION_START` → `startForeground(...)` (목표 입력 창 닫기: `onStudyingStatusChange(restore)`, 종료 확인 창 닫기: `onStudyingStatusChange(true)`, 복원: `openSession`) |
| 시작: 일시정지 알림의 재생 버튼을 누를 때. 앱 프로세스가 정리된 뒤 눌러도 기기 백업으로 이어짐. 이어갈 세션이 없으면(백업 없음, 다른 계정, 종료한 세션, 7일·24시간 초과) 서비스가 바로 멈추고 알림도 사라짐 | `PendingIntent.getForegroundService` → `ACTION_RESUME` → `startForeground(...)` → `resumeFromNotification()` |
| 디버그 빌드 전용: 공부 중 "+1h" 버튼은 세션 시간만 늘리고 서비스에 요청을 보내지 않음 | `addDebugTime()` (`BuildConfig.DEBUG`일 때만 버튼 표시, #590) |
| 실행 중 알림의 경과 시간을 초가 바뀔 때마다 갱신 | `StudyingTimerService.startTimer()` → `updateRunning(time)` |
| 실행 중 30초마다, 그리고 최근 앱에서 밀어서 닫을 때 기기에 학습 시간 백업 (강제 종료 뒤 복원용) | `StudySessionController.tick()` → `LOCAL_BACKUP_INTERVAL_MS`(`30_000L`)마다 `saveTime()`, `onTaskRemoved` → `saveBackup()` |
| 알림을 누르면 앱이 열리고 진행 중인 학습 화면으로 감. 최근 앱에서 밀어서 닫은 뒤라면 자동 로그인을 거쳐 학습 화면이 열림 (로그인이 안 되어 있거나 세션 만료면 로그인 화면, 업데이트가 필요하면 업데이트 안내). 자동 로그인이 유저 정보를 읽지 못해 로그인 화면이 열리면 로그아웃은 하지 않으므로 타이머와 알림이 남음: 같은 계정으로 로그인하면 이어지고, 다른 계정이면 정리됨 | `setContentIntent(...)` (`MainActivity`를 `ACTION_OPEN_STUDYING`, `FLAG_ACTIVITY_SINGLE_TOP or FLAG_ACTIVITY_CLEAR_TOP or FLAG_ACTIVITY_NEW_TASK`로 엶) → `requestOpen()` |
| 일시정지(화면의 일시정지 버튼, 도는 중 알림의 일시정지 버튼, 공부 중에 종료 확인 창 열기: "학습 종료" 버튼·뒤로 가기) → 서비스와 도는 중 알림 종료. 대신 재생 버튼이 있는 일반 알림("학습 일시정지")을 남김: 밀어서 지울 수 있고 30분 뒤 사라짐 | `pause()` → `showPaused(...)`(`setTimeoutAfter`) + `stopForeground(STOP_FOREGROUND_REMOVE)` + `stopSelf(lastStartId)` |
| 학습 종료, 시작한 지 7일이 지난 세션(`stopIfTooOld`), 24시간 도달(버튼 없는 안내 알림을 띄움), 오류 창 확인(`onErrorConfirmClicked`) → 서비스와 알림 종료. 타이머가 이미 멈춰 있으면(종료는 보통 확인 창을 열 때, 오류 창 확인은 항상 이미 멈춰 있음) 서비스는 이미 꺼져 있어 남은 일시정지·24시간 안내 알림만 지움 | 도는 중이면 `ACTION_SYNC` → `stopForeground(STOP_FOREGROUND_REMOVE)` + `stopSelf(lastStartId)` |
| 로그아웃, 탈퇴, 세션 만료, 업데이트 필요 화면 → 서비스와 알림 종료. 홈 화면이 보일 때는 도는 타이머를 끄지 않고, 복구 창 대신 진행 중인 학습으로 돌아가는 배너를 보여 줌 (#883) | `StudySessionController.close()`·`closeKeepingBackup()` (`MainActivity`, `MyPageViewModel`, `DeleteAccountViewModel`, 현재 유저 관찰, `tick()`의 계정 확인), 홈은 `onHomeShown()`. 홈 복구 창의 "저장"·"폐기"도 `close()`를 부름 (보통 타이머가 멈춘 상태라 일시정지 알림만 지움) |
| 시스템이 서비스를 끝내도 다시 시작하지 않음 | `START_NOT_STICKY` |

### 콘솔 설명 초안 (영어)

> 아래 문단을 그대로 붙여 넣고, 콘솔이 요구하는 글자 수에 맞춰 줄인다

Plant is a study app where users grow a virtual plant with the time they spend studying. The user starts a study session on the study screen: the stopwatch starts when the user finishes or closes the study-goal input dialog at the beginning of a session, or taps the resume button after pausing. Opening the end-session confirmation dialog pauses a running stopwatch, and closing that dialog without ending the session resumes it. While the stopwatch is running, the foreground service keeps counting the elapsed study time and shows it in an ongoing notification while the user switches to other apps (for example, to read study materials). It also periodically saves the elapsed time on the device. Tapping the notification opens the app. The service runs only while the user's stopwatch is running: it stops when the user pauses or ends the session, and the system does not restart it. A study session can last for hours, and the use is not media playback, location, phone calls, or network data transfer.

- 시간 제한이 있는 유형(예: shortService)이나 다른 유형이 맞지 않는 이유를 한 문장 덧붙일지: 2026-11-27 제출 때 덧붙이지 않고 위 문단을 줄이거나 바꾸지 않고 그대로 넣음 (Android 공식 문서의 유형 목록과 대조하지는 않음). 거절되면 거절 사유를 보고 다시 정한다 (2026-12-01 이 설명이 들어간 제출이 거절 없이 "출시됨"으로 게시됨. 선언을 따로 승인한다는 표시는 보지 않음, 5절 "검토 결과")
- 영상에서 "완료"·"학습하기" 버튼이 보이게 찍어, 위 설명의 "finishes the study-goal input dialog", "resume button"과 맞춰 볼 수 있게 한다

### 영상

- 준비: Android 13 이상은 학습 화면에 처음 들어갈 때 알림 권한을 묻는다(`StudyingScreen`의 `POST_NOTIFICATIONS` 요청). 허용해야 알림이 보이므로, 녹화 전에 허용해 두거나 영상에서 허용하는 장면을 넣는다
- 순서: 학습 화면에 들어가 목표 입력 창에서 "완료" → 타이머 시작 → 홈 버튼으로 앱 나가기 → 알림창에서 시간이 올라가는 것 보여 주기 → 알림 눌러 복귀 → "일시정지"를 누르면 시간이 멈추고 알림이 "학습 일시정지"로 바뀌는 것 보여 주기 → 알림의 재생 버튼이나 "학습하기"로 다시 시작 → 종료
- 링크: YouTube "일부 공개" 등 로그인 없이 볼 수 있는 링크 (2026-11-27 YouTube `watch?v=` 형식 주소로 콘솔에 저장됨. 심사에서 받아들여지는지는 심사 결과로 확인. 2026-12-01 이 링크가 들어간 제출이 거절 없이 "출시됨"으로 게시됨, 5절 "검토 결과". 2.0.0 영상 링크로 바꾼 기록은 아래 "녹화 기록")
- 녹화 빌드: release 빌드로 찍는다 (debug 빌드는 학습 화면에 "+1h [DEBUG]" 버튼이 보임). 영상은 앱 동작이 선언과 같은지 보여 주는 용도라, 영상에 나온 동작과 화면 문구가 심사에 올릴 버전과 같으면 된다 (다시 찍는 기준과 비교할 경로는 아래 "녹화 기록"). 가장 확실한 건 올릴 AAB와 같은 커밋으로 만든 빌드. 단 운영 App Check 강제(함수 2026-12-14, Firestore 2026-12-18) 뒤로는 Play에서 설치하지 않은 로컬 release 설치본의 함수·Firestore 요청이 거부될 것으로 보인다 (확인하지 않음, [APP_CHECK.md](APP_CHECK.md#콘솔play-console-설정-처음-한-번)). 이런 설치본으로 찍을 때는 먼저 화면에 운영 데이터가 뜨는지 본다

#### 녹화 기록 (2026-12-25, 2.0.0, #995)

- 빌드: main `7d6eba1b`로 만들어 내부 테스트 트랙에 올린 2.0.0(`versionCode` 5)을 Play 스토어에서 설치한 것. 서명 SHA-1은 `74:A7…` (`apksigner verify --print-certs`). 이 커밋 이후 영상에 나온 동작이나 화면 문구(아래 "장면 순서"의 버튼·창·알림, 서비스 시작·중지, 알림을 눌렀을 때 여는 화면, 서비스 유형 선언)가 바뀌면 다시 찍는다. 올릴 커밋과 비교할 때 주로 볼 경로: `git log --oneline 7d6eba1b..<올릴 커밋> -- app/src/main/java/com/a32b/plant/presentation/studying app/src/main/java/com/a32b/plant/presentation/home app/src/main/java/com/a32b/plant/presentation/MainActivity.kt app/src/main/java/com/a32b/plant/core/util/TimeFormatter.kt app/src/main/java/com/a32b/plant/core/navigation app/src/main/AndroidManifest.xml app/src/main/res/values/strings.xml app/src/main/res/drawable/ic_notification.xml app/src/main/res/drawable/ic_notification_pause.xml app/src/main/res/drawable/ic_notification_play.xml app/src/main/res/layout/notification_studying_timer.xml` (목표 입력 창의 "삭제"·"닫기"와 종료 확인 창의 "취소"는 `strings.xml`의 `common_delete`·`common_close`·`common_cancel`이라, `strings.xml`·`core/navigation`이 결과에 나오면 이 값과 화면 연결이 바뀌었는지 본다. 목록 밖 파일도 화면을 바꿀 수 있어, 결과가 비어도 영상에 보이는 버튼·창·알림 문구는 한 번 대조한다)
- 기기: SM-F711N (Android 15), `adb shell screenrecord --display-id <안쪽 화면 ID>`로 녹화 (화면이 2개라 ID를 지정, ID는 `adb shell dumpsys SurfaceFlinger --display-id`), 화면은 손으로 누름. 터치 표시(`show_touches`) 켬, 기기 홈 화면은 아이콘 없이 비움, 목표 입력 자판은 영어. 앞 5초와 뒤 4.9초를 잘라 길이 77초, 1080x2640, 소리 없음
- 장면 순서: 홈 "공부 시작" → 목표 입력("Mock interview practice") 후 "완료" → 타이머 진행 → 홈 버튼으로 앱 나가기 → 알림창에서 "Plant 학습 중" 알림의 시간 증가 → 알림 눌러 학습 화면 복귀 → "일시정지" → 알림이 "학습 일시정지"로 바뀌고 시간이 멈춤 → 알림의 재생 버튼으로 다시 시작 → 알림의 일시정지 버튼 → 학습 화면의 "학습하기"로 다시 시작 → "학습 종료" → 확인 창 "종료" → 결과 화면, 알림창에 Plant 알림 없음. 알림 권한은 이미 허용된 상태라 권한 창은 나오지 않는다
- 확인한 것: 위 장면이 모두 들어 있음 (영상에서 2.5초 간격으로 뽑은 장면으로 확인)
- YouTube: "일부 공개"로 업로드. 로그인하지 않은 상태로 열리는 것 확인 (2026-12-25, oEmbed 조회와 `watch?v=` 페이지가 HTTP 200, 재생 상태 `OK`)
- 콘솔 입력: 2026-12-25 저장함. 포그라운드 서비스 권한의 영상 링크를 새 `watch?v=` 주소로, 영어 설명을 위 초안으로 바꿈 (괄호 "the study screen if it is still open"을 뺌. 이제 학습 화면이 닫혀 있어도 열린다). 2026-12-26 2.0.0을 검토에 제출하기 전에 저장해 둔 상태였다 (5절. 게시 개요의 "제출해 주신 내용"에 이 선언이 보이는지는 기록하지 않음). 2026-12-26 이 선언을 저장해 둔 상태로 낸 2.0.0이 검토를 통과해 게시됨 (5절 "2026-12-26 검토 제출")

#### 지난 녹화 기록 (2026-11-27, 1.0.0. 2.0.0부터는 위 영상으로 바꿈)

- 바꾼 이유: #883으로 알림에 일시정지·재생 버튼이 생기고 일시정지 뒤에도 일반 알림이 남아, 아래 영상과 동작이 다르다
- 빌드: develop `4f3d5f28`의 `assembleRelease` (업로드 키 서명, versionName 1.0.0).
- 기기: SM-N986N (Android 13), `adb shell screenrecord`로 녹화, 터치 표시(`show_touches`) 켬, 기기 홈 화면은 아이콘 없이 비움, 목표 입력 자판은 영어. 길이 약 66초, 1080x2316, 소리 없음
- 장면 순서: 홈 "공부 시작" → 알림 권한 창 "허용" → 목표 입력("Mock interview practice") 후 "완료" → 타이머 진행 → 홈 버튼으로 앱 나가기 → 알림창에서 "Plant 학습 중" 알림의 시간 증가 → 알림 눌러 학습 화면 복귀 → "일시정지" → 알림창에 알림 없음 → "학습하기"로 재개 → "학습종료" → 확인 창 "종료" → 결과 화면
- 녹화 중 확인한 것 (adb): 알림을 누른 뒤 앞 화면이 `MainActivity`(앱 매니페스트의 Activity가 `MainActivity` 하나뿐이라 홈이 열려도 같게 나옴. 학습 화면으로 돌아온 것은 작성자가 영상 장면으로 확인), 일시정지 뒤 `dumpsys activity services`에 `StudyingTimerService` 없음, 재개 뒤 다시 있음
- 제출 (2026-11-27): YouTube "일부 공개"로 업로드(세로 3분 이하라 쇼츠로 자동 분류됨, 콘솔에는 `watch?v=` 형식 주소로 입력), 로그인 없이 열리는 것 확인(로그아웃 상태 oEmbed 조회 HTTP 200, 시크릿 창 재생은 작성자 확인). Play Console 앱 콘텐츠 > 포그라운드 서비스 권한에서 "특수 용도 > 기타"를 고르고 위 영어 설명(줄이거나 바꾸지 않음, shortService 문장 없음)과 영상 링크를 넣어 저장함 (심사 결과는 앱을 검토에 보낸 뒤. 2026-12-01 이 선언이 들어간 제출이 "출시됨"으로 게시됨, 5절 "검토 결과")

### 거절되면

거절 사유를 보고 앱 수정 이슈를 새로 만든다. 검토할 대안:

| 대안 | 설명 | 걸리는 점 |
|------|------|----------|
| 서비스 없이 시작 시각만 저장 | 시작 시각을 저장하고 앱으로 돌아오면 지금 시각과 차이로 계산. 알림 대신 앱 복귀 시 표시 | 학습 중 알림이 없어짐. 기기 시각 변경 대응 필요 |
| 다른 서비스 유형 | 공식 유형 목록에서 학습 타이머에 맞는 유형을 다시 찾음 | 미확인: 맞는 유형이 있는지 |

## 2. 데이터 보안(Data safety)

처리방침 1절의 항목은 모두 아래 "수집 항목" 표 중 한 줄에 넣거나, "넣지 않은 항목" 표에 이유를 적는다. 콘솔의 데이터 유형 이름은 Play Console 도움말 "Provide information for Google Play's Data safety section"(answer 10787469, 2026-12-01 원문 확인. 아래 "도움말 기준")의 영어 이름을 함께 적었다. 콘솔 한국어 화면의 이름이 다르면 영어 이름으로 맞춰 고른다.

### 도움말 기준 (2026-12-01 확인)

| 기준 | 도움말 내용 | 이 문서에서 정한 것 |
|------|------------|--------------------|
| 수집 | 앱이 데이터를 기기 밖으로 보내는 것. 기기에만 있는 데이터는 신고하지 않음 | 기기에만 저장되는 정보는 넣지 않음 |
| 공유 | 제3자에게 넘기는 것. 개발자를 대신해 처리하는 서비스 제공자, 사용자가 직접 한 행동으로 사용자가 공유를 예상하는 경우는 제외 | Firebase는 서비스 제공자, 커뮤니티 게시는 사용자가 직접 올리는 것이라 "공유 안 함" |
| IP 주소 | 별도 유형 없음. 쓰는 방식대로 신고하고, IP로 위치를 정하면 위치 유형으로 신고 | Analytics의 IP 기반 위치만 "대략적인 위치"로 넣음 (아래 "넣지 않은 항목" IP 행) |
| 기기 또는 기타 ID | 기기·브라우저·앱에 관련된 식별값 (예: Firebase 설치 ID, 광고 ID) | 기기·앱 설치·로그인 세션 단위의 식별값·토큰(앱 무결성 확인 토큰 포함)은 모두 이 유형에 넣고 목적을 여러 개 고름 |
| 이름 | 성·이름 또는 닉네임 | 닉네임, Google 계정 이름 |
| 사용자 ID | 계정 ID·계정 번호·계정 이름 | Firebase UID |
| 앱 상호작용 / 기타 작업 | 상호작용은 페이지 조회·탭 같은 사용 기록, 기타 작업은 그 밖의 활동(예: 게임 진행, 좋아요) | Analytics 이벤트는 상호작용, 학습 시간·좋아요·출석 같은 앱 안 활동은 기타 작업 |
| 기타 사용자 제작 콘텐츠 | 목록에 없는 사용자 제작 콘텐츠 (예: 소개글, 메모, 자유 응답) | 게시글·댓글·학습 일지·신고·제보 |
| 비정상 종료 로그 / 진단 | 진단은 앱 성능 정보(예: 배터리, 로딩 시간, 지연) | Crashlytics 오류 보고서는 비정상 종료 로그, 나머지 성능·환경 정보는 진단. 앱이 종료되지 않고 남는 App Check 토큰 발급 실패 기록(#920)도 진단 |
| 필수/선택 | 데이터 유형마다 "필수"·"사용자가 선택" 중 고름. 앱 주요 기능에 필요하면 필수 | 아래 표 "필수/선택" 열 |
| 일시적 처리 | 메모리에만 둔 채 요청을 처리하는 데 필요한 동안만 보관하는 경우(도움말). 기록(log)으로 남기면 메모리 밖에 남으므로 해당하지 않는다고 봄(이 문서의 해석) | 해당하는 항목 없음 (모두 "아니요") |

### 수집 항목

모든 항목: 수집함 / 공유 안 함 / 일시적 처리 아님. 같은 데이터 유형이 여러 줄이면 콘솔에서는 한 유형에 목적을 모두 고른다. 필수/선택도 콘솔에서는 데이터 유형 단위로 고르므로, 한 유형 안에 필수인 데이터가 하나라도 있으면 그 유형은 "필수"다 (예: "기타 작업"의 좋아요·차단은 사용자가 할 때만 생기지만, 같은 유형의 학습 시간 때문에 "필수").

| 콘솔 데이터 유형 | 앱의 데이터 | 목적 | 필수/선택 | 근거 |
|------------------|-------------|------|----------|------|
| 개인 정보 > 이메일 주소 (Email address) | Google 계정 이메일 | 계정 관리 | 필수 | 처리방침 1절 가 |
| 개인 정보 > 이름 (Name) | 닉네임 | 앱 기능 (커뮤니티 표시 이름) | 필수 | 처리방침 1절 나·2절(목적: 커뮤니티 활동 시 표시 이름). 도움말의 "이름" 정의에 닉네임이 들어 있음. 콘솔 "이름" 유형의 "계정 관리" 목적은 아래 Google 계정 이름 줄에서 옴. 그 줄의 계정 관리는 처리방침 2절 문구(앱에서 이용하지 않음)가 아니라 Firebase Auth 사용자 기록에 저장된다는 점에 따른 분류 (2026-12-01 처음에는 닉네임 줄에도 계정 관리를 적었다가 처리방침 2절에 맞춰 뺌, 콘솔 답변은 바뀌지 않음) |
| 개인 정보 > 이름 (Name) | Google 계정의 이름 (Firebase Auth 사용자 기록) | 계정 관리 (앱은 읽지 않고, Google 로그인 때 사용자 기록에 채워짐) | 필수 | 처리방침 1절 가. Firebase 문서 "Users in Firebase Projects": Google 같은 제공자로 가입하면 제공자가 준 정보로 이름·사진 주소를 채움. 실기기에서 로그인 정보(`FirebaseAuth.currentUser`)에 값이 있는 것을 확인함 (아래 "실기기 확인") |
| 개인 정보 > 사용자 ID (User IDs) | Firebase UID | 앱 기능, 계정 관리 | 필수 | 처리방침 1절 가 |
| 앱 활동 > 앱 상호작용 (App interactions) | Firebase Analytics가 기록하는 앱 사용 이벤트(앱 오류 발생 이벤트 포함), 앱 실행 횟수·세션 시간, Crashlytics 오류 보고서에 함께 실리는 오류 직전 Analytics 이벤트 기록(breadcrumbs) | 분석 | 필수 (앱 안에 끄는 설정 없음) | 처리방침 1절 마·바, #709 정리(PR #718) |
| 앱 활동 > 기타 작업 (Other actions) | 학습 시간, 실시간 학습 현황, 화분(학습 계획) 데이터, 좋아요·북마크, 출석 체크 기록, 골드·아이템 보유량, 골드로 산 화분 종류, 보너스 박스 열기 결과 기록, 상점 구매 기록, 매일 골드를 마지막으로 받은 날짜, 차단 목록(차단 시각 포함), 프로필 이미지 선택값(앱이 제공하는 이미지 중 고른 값이라 "사진"이 아님) | 앱 기능 | 필수 | 처리방침 1절 나·다. 상점 구매는 실제 돈이 아닌 앱 안 골드로 하므로 금융 정보의 "구매 내역"이 아니라 이 유형으로 분류함 (이 문서의 해석) |
| 앱 활동 > 기타 작업 (Other actions) | 가입 동의 기록, 가입·최근 로그인 시각 | 계정 관리 | 필수 | 처리방침 1절 가·다 |
| 앱 활동 > 기타 사용자 제작 콘텐츠 (Other user-generated content) | 게시글·댓글(게시글에 공유한 학습 기록 포함), 학습 일지, 신고(대상·사유·상세 내용, 신고 일시·처리 상태 포함), 버그 제보·개선 제안(분류·내용·재현 방법, 작성 일시 포함) | 앱 기능, 분석 | 선택 (사용자가 쓸 때만 수집) | 처리방침 1절 다·라. 버그 제보·개선 제안은 콘솔의 "애널리틱스" 설명("앱 상태 모니터링, 버그 또는 비정상 종료의 진단 및 수정, 향후 성능 개선", 2026-12-01 콘솔 화면)에 맞아 분석도 고름 |
| 앱 정보 및 성능 > 비정상 종료 로그 (Crash logs) | Crashlytics 오류 보고서 | 분석 | 필수 | 처리방침 1절 바 |
| 앱 정보 및 성능 > 진단 (Diagnostics) | Crashlytics 오류 보고서의 기기 정보(제조사·모델, OS·앱 버전, CPU, 메모리·저장 공간 크기와 사용량, 배터리 잔량·충전 상태, 근접 센서, 루팅·에뮬레이터 여부), 사용 세션 정보(시작 시각, 기기·OS·앱 버전, 프로세스 정보. 오류가 없어도 새 세션마다 전송), 전송 환경 정보(네트워크 연결 종류, 언어 설정, 기기 빌드 정보), App Check 토큰 발급 실패 기록(실패 사유, 마지막 성공 뒤 지난 시간, 연속 실패 시간·횟수, 앱 실행 상태·화면·절전·배터리 최적화 예외·백그라운드 제한·데이터 절약·네트워크 연결 여부와 종류·VPN·개인 DNS 사용 여부. 앱이 종료되지 않아도 남는 Crashlytics 비치명 오류, 1.0.2부터), 버그 제보·개선 제안의 앱 버전, 버그 제보의 기기 모델·Android 버전, Analytics의 기기 정보(OS 버전·기기 모델·언어 설정), Firebase 사용 환경 정보(기기 정보(OS 버전·이름·모델·브랜드·형태), 앱을 설치한 스토어, 앱에 포함된 Firebase 기능과 버전) | 분석 | 필수 | 처리방침 1절 라·마·바·사. 기기 정보·세션·전송 환경 항목은 #709 정리(PR #718, 라이브러리 코드로 확인). Firebase 사용 환경 정보는 Google이 Firebase 운영에 쓰고 이용자·기기 식별값과 연결하지 않는다고 처리방침 1절 사에 적었지만, 기기 정보가 들어 있어 이미 신고하는 이 유형에 함께 넣음. 처리방침 2절의 목적은 "Firebase 서비스 제공·유지·개선"이라 콘솔 목적 중 앱 성능 데이터 수집에 가장 가까운 "애널리틱스"로 둠 (2026-12-01 결정. 같은 날 처음에는 "넣지 않은 항목"에 두었다가 옮김, 콘솔 답변은 바뀌지 않음). 사용 세션 정보는 "기타 앱 성능 데이터"가 아니라 진단에 넣음(도움말의 진단 정의가 앱 성능 정보라 충분함, 2026-12-01 결정). App Check 토큰 발급 실패 기록(#920, PR #922)은 비정상 종료가 아니라서 진단에 넣음. 이미 신고한 유형이라 콘솔 답변은 바뀌지 않음 |
| 기기 또는 기타 ID (Device or other IDs) | 앱 인스턴스 ID, Firebase 설치 ID, Crashlytics 설치 식별자, Crashlytics 사용 세션 식별값 (광고 ID는 수집하지 않음, 4절 "광고 ID" 행) | 분석 | 필수 | 처리방침 1절 마·바, #709 정리(PR #718) |
| 기기 또는 기타 ID | 로그인 세션 식별값 | 계정 관리 (다른 기기 로그인 시 이전 기기 로그아웃) | 필수 | 처리방침 1절 다 |
| 기기 또는 기타 ID | Firebase 인스턴스 ID 토큰 (함수 호출 때 `Firebase-Instance-ID-Token` 헤더) | 앱 기능 (앱 서버 코드는 쓰지 않음) | 필수 | 처리방침 1절 사. 아래 "#781 확인 내용" |
| 기기 또는 기타 ID | 앱 무결성 확인 정보 (App Check·Play Integrity 토큰, 기기 인증 정보) | 사기 예방, 보안, 규정 준수 | 필수 | 처리방침 1절 사. Play Integrity 데이터 보안 안내는 콘솔 유형을 정해 주지 않음. 기기 인증 토큰은 기기에 관련된 값이라 이 유형에 넣음 (2026-12-01 결정). 2026-11-30까지는 "기타 앱 성능 데이터" 후보였음 |
| 위치 > 대략적인 위치 (Approximate location) | Analytics가 IP 주소 일부를 가린 값으로 추정한 위치, Analytics의 국가 설정. Crashlytics 전송 환경 정보의 통신사 국가·사업자 코드(MCC/MNC), 시간대, 국가 설정 | 분석 | 필수 | 처리방침 1절 마·바. 도움말 FAQ: IP 주소로 위치를 정하면 그 위치 유형으로 신고. 통신사 코드·시간대·국가 설정은 나라 수준의 지역을 알 수 있는 값이라, 이미 신고하는 이 유형에 함께 넣음 (통신사 코드·시간대는 PR #718 본문 확인 목록에서 "양식 정의를 보고 판단"으로 남긴 항목이고, 국가 설정은 같은 이유로 함께 정함, 2026-12-01 결정. 이 유형은 Analytics 때문에 어차피 신고하므로 넣어도 답변이 바뀌지 않음) |

### 콘솔 입력 기록 (2026-12-01)

위 "수집 항목" 표와 "그 밖의 질문" 표대로 입력하고 저장함. 콘솔 "CSV 파일로 내보내기" 결과에서 값이 있는 줄만 골라 대조함 (CSV 파일은 레포에 넣지 않음):

- 데이터 유형 10개: 이름, 이메일 주소, 사용자 ID, 대략적인 위치, 비정상 종료 로그, 진단, 앱 상호작용, 기타 사용자 제작 콘텐츠, 기타 작업, 기기 또는 기타 ID. 그 밖의 유형은 선택 없음
- 10개 모두 "수집됨"만(공유 없음), 임시 처리 `false`. 필수/선택은 기타 사용자 제작 콘텐츠만 "선택", 나머지 "필수". 목적은 위 표와 같음
- 전송 중 암호화 "예", 계정 생성 방법 "OAuth", 계정 삭제 URL·데이터 삭제 URL(계정을 지우지 않고 일부 데이터 삭제 요청, "예") 모두 `account-deletion.html`
- 미리보기: "제3자와 공유되는 데이터 없음", "전송 중 데이터 암호화됨", 처리방침 URL 표시. 미리보기의 항목을 배포된 처리방침(11월 27일 시행본) 1절과 대조해, 1절 항목은 모두 미리보기의 데이터 유형에 들어 있거나 아래 "넣지 않은 항목" 표에 이유가 있음

### 넣지 않은 항목

| 항목 | 이유 |
|------|------|
| 기기에만 저장되는 정보 (처리방침 1절 아) | 도움말의 "수집"은 기기 밖으로 보내는 것이라 해당 없음 |
| IP 주소 (Authentication·Cloud Functions, 처리방침 1절 사) | 도움말: IP 주소 유형은 따로 없고 쓰는 방식대로 신고하며, IP로 위치를 정하면 위치 유형으로 신고. 앱 코드(앱·`functions/`)는 IP를 읽거나 위치를 정하지 않음(코드 검색). 서버 기능의 처리 기록(로그)에는 요청을 보낸 IP가 남을 수 있음(처리방침 1절 사 ※·3절 다, 기본 30일 보관) — 기록되므로 일시적 처리는 아니지만, IP에 맞는 데이터 유형이 없고 위치 추정 등 다른 유형의 용도로 쓰지 않아 신고할 유형이 없음. Firebase(서비스 제공자)는 인증 보안·남용 방지에 씀. Analytics의 IP 기반 위치는 위 "대략적인 위치"로 신고함 (2026-12-01 결정) |
| Google 계정의 프로필 사진 주소 (처리방침 1절 가) | 도움말의 "사진"은 사진 파일이고, 이 값은 Google이 준 사진 주소(URL)이며 앱은 읽거나 표시하지 않음 (2026-12-01 결정). 사진 주소가 담긴 사용자 기록 자체는 위 이메일·이름·사용자 ID 줄로 신고됨 |
| 사진·정확한 위치·연락처·금융 정보·메시지·파일 | 수집하지 않음 (프로필 사진 주소는 위 행 참고) |

### #781 확인 내용

Firebase [Play 데이터 공개 안내](https://firebase.google.com/docs/android/play-data-disclosure)(2026-11-19 갱신본, 2026-11-26 원문 확인)와 앱의 release 의존성(`./gradlew :app:dependencies --configuration releaseRuntimeClasspath`, firebase-bom 34.10.0)을 대조했다.

| SDK (release에 들어가는 것) | Firebase 안내의 수집 항목 | 처리 |
|------|------|------|
| `firebase-auth` 24.0.1 | IP 주소(가입·인증 보안·남용 방지), Firebase user agent, Auth SDK user agent 문자열, Firebase Android App ID, 표시 이름(개발자가 넣은 경우), 이메일, 사용자 ID, 사용 방식에 따라: 전화번호, Phone Auth용 Play Integrity 토큰, reCAPTCHA Enterprise 토큰, 제3자 로그인 제공자의 연락처 정보, Game Center ID | 전화번호·Phone Auth용 토큰·Game Center ID는 해당 없음(앱의 로그인은 `AuthRemoteDataSourceImpl`의 `signInWithCredential`(Google) 한 곳뿐). reCAPTCHA는 아래 `recaptcha` 행. 제3자 로그인 제공자(Google)의 정보는 1절 가(이메일, 이름·사진 주소). 처리방침 1절 가(이름·사진 주소. Google 로그인 때 제공자 정보로 채워지는 것은 Firebase 문서 "Users in Firebase Projects"와 아래 실기기 확인)·사(IP, Firebase user agent는 사용 환경 정보). Auth SDK user agent 문자열(FirebaseUI 사용 여부, SDK 버전, 플랫폼)은 내용이 사용 환경 정보와 겹쳐 따로 적지 않음 (미확인: 안내에 이용자와 연결하는지는 적혀 있지 않음). App ID는 앱 식별값이라 제외 |
| `firebase-functions` 22.1.0 | 함수 이름, IP 주소, FCM 토큰("collected independently of whether the app includes or uses the FCM SDK") | 1절 사. 앱에 `firebase-messaging`은 없지만 `firebase-functions`가 `firebase-iid` 21.1.0을 직접 끌어옴. 라이브러리 바이트코드에서 `FirebaseContextProvider`가 `FirebaseInstanceIdInternal.getToken()`을 읽고, `FirebaseFunctions`가 값이 있으면 `Firebase-Instance-ID-Token` 헤더로 보내는 것을 확인. 실기기(아래 "실기기 확인")에서 토큰 저장 파일이 없던 상태에서 함수를 한 번 부른 뒤 저장 파일에 토큰 항목이 생김 → 토큰이 없을 때의 호출에는 값이 없고, 발급이 끝난 뒤의 호출부터 실림(바이트코드 기준. 헤더 자체는 네트워크로 보지 않음). 함수 이름은 개인 정보가 아니라 제외 |
| `firebase-appcheck-playintegrity` 19.0.2 (`firebase-appcheck` 19.0.2) | Firebase user agent, Play Integrity 무결성 토큰 | 1절 사. Play Integrity [데이터 보안 안내](https://developer.android.com/google/play/integrity/terms#data-safety)의 "Always collected" 항목 중 앱 정보, 라이선스 상태, 기기 인증 정보를 적음. 요청 값(`requestHash`·`nonce`)은 App Check가 만든 요청 값이라 제외. 환경 정보 선택 수집 항목은 앱이 켰는지 미확인이라 적지 않음. debug 빌드의 디버그 제공자는 출시 빌드에 없음 |
| `firebase-firestore` 26.1.1 | Firebase user agent, 요청에 사용자 ID | 1절 사(사용 환경 정보). 사용자 ID는 1절 가 |
| `firebase-analytics` 23.0.0 | Firebase 페이지에 표 없음 → [Analytics 도움말](https://support.google.com/analytics/answer/11582702): 앱 인스턴스 ID, 광고 ID, 일부 가린 IP로 추정한 대략적인 위치, 인앱 구매, 앱 수명 주기 이벤트, (설정 시) User-ID·Google 신호 계정 정보 | 1절 마에 대략적인 위치 추가. 광고 ID는 #785에서 수집을 끔(4절 "광고 ID" 행). 인앱 구매 없음(결제 SDK 없음), `setUserId` 호출 없음(코드 검색). Google 신호는 꺼져 있음 (2026-12-01 확인, 6절 확인 목록) |
| `firebase-crashlytics` 20.0.4, `firebase-sessions` 3.0.4, `firebase-installations` 19.1.0 | 처리방침 1절 바에 이미 반영. `firebase-installations`는 Firebase user agent도 수집 | Firebase user agent는 1절 사(사용 환경 정보, "로그인하기 전 앱을 실행할 때부터 전송될 수 있습니다"). 나머지는 변경 없음 |
| `com.google.android.play:integrity` 1.4.0 (`firebase-appcheck-playintegrity`가 1.4.0, `firebase-auth`와 `recaptcha`가 1.3.0을 요청해 1.4.0으로 맞춰짐) | Firebase 안내에 별도 항목 없음. Play Integrity 데이터 보안 안내 기준 | 위 App Check 행과 같음 |
| `com.google.android.recaptcha:recaptcha` 18.6.1 (`firebase-auth`가 끌어옴) | Firebase 안내 Authentication 절: reCAPTCHA Enterprise로 Authentication 흐름을 보호할 때 토큰 수집 | 적지 않음: 앱은 이메일·전화 인증이 없고 Google 로그인만 씀. Firebase 콘솔 Authentication의 reCAPTCHA(Fraud Defense)는 구성되지 않은 것으로 판단 (2026-12-01, 6절 확인 목록). 나중에 켜면 처리방침 1절 사·2절·9절, 계정 삭제 안내 3절 다, 개정 이력을 함께 고침 |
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
| 앱이 필수 데이터 유형을 수집·공유하는지 | 예 (수집), 공유는 아니요 | 위 "수집 항목" |
| 전송 중 암호화 | 예 | 처리방침 8절 (Firebase는 HTTPS). 도움말: TLS·HTTPS 같은 표준 암호화 |
| 사용자가 데이터 삭제를 요청할 수 있음 | 예 (앱 내 탈퇴 + 계정 삭제 안내 페이지) | 이 문서 3절 |
| 계정 삭제 URL | 3절 URL | 3절 |
| 제3자와 공유 | 아니오. 도움말은 개발자를 대신해 처리하는 "서비스 제공자"(Firebase)로의 전송을 공유로 보지 않음 | 처리방침 5절 |
| 커뮤니티 게시글이 다른 이용자에게 공개됨 | 공유 아님. 도움말의 공유 예외 중 "사용자가 직접 한 행동으로 사용자가 공유를 예상하는 경우"에 해당 (도움말에 커뮤니티 게시 예시가 직접 있지는 않음, 2026-12-01 결정) | 처리방침 1절 다 |

## 3. 계정 삭제

- 계정 삭제 URL: https://plant-82b09.web.app/account-deletion.html (원본 `docs/legal/account-deletion.md`, 배포 절차 `docs/LEGAL_HOSTING.md`)
- 앱 안 경로: 마이페이지 > 계정 관리 > 회원 탈퇴 → 확인 2번 → Google 계정 재확인 (코드: `AccountManageScreen.kt`)
- 앱 없이 요청: 문의 메일 (안내 페이지 2절). 운영자 처리 절차: `docs/ACCOUNT_DELETION_REQUEST.md` (#778)
- 계정을 유지한 채 일부만 삭제: 앱에서 직접 지울 수 있는 것은 내 게시글·댓글, 좋아요·북마크(해제), 화분·학습 기록, 커뮤니티 활동 내역(선택 삭제), 차단(해제). 신고·제보 내용 속 개인정보는 메일로 요청 (안내 페이지 3절 나). 데이터 보안 양식의 "사용자가 계정을 삭제하지 않고도 데이터의 일부 또는 전체를 삭제하도록 요청할 수 있는 방법을 제공하나요?(선택사항)"에 "예"로 답하고, 데이터 삭제 URL에 계정 삭제 URL과 같은 주소를 넣음 (2026-12-01. 다른 선택지 "아니요(하지만 사용자 데이터가 90일 이내에 자동으로 삭제됨)"는 자동 삭제가 없어 해당 없음)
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
| 사용자 제작 콘텐츠 관리 | 게시글·댓글 신고, 신고 5건 이상이면 블라인드, 사용자 차단(차단한 사용자의 글·댓글을 내 화면에서 숨김, 마이페이지 > 계정 관리 > 차단 목록에서 해제) | (코드) `Post.kt`의 `BLIND_REPORT_THRESHOLD = 5`, #660 |
| 정부 앱·금융 기능·건강 앱 | 해당 없음 | |

## 5. 비공개 테스트 트랙

- 테스터 목록(이메일·Google 그룹), 국가, 스토어 등록 정보(앱 이름·설명·스크린샷·아이콘)
  - 2026-11-29 "비공개 테스트 - Alpha" 트랙에 테스터 목록(이메일 목록 14명, 팀원 계정 5개 포함)·의견 이메일·국가(대한민국) 저장함. 자세한 내용은 `docs/CLOSED_TEST_TESTER_GUIDE.md` 2부 "Play Console 설정"
  - 2026-11-30 같은 목록을 전체 15명(팀원 계정 포함)으로 늘려 저장함 (#665)
- 개발자 계정 종류: 개인 (2026-11-28 콘솔 "내 정보"에서 확인). 2023-11-13 이후 만든 개인 계정이라 프로덕션 신청 전에 비공개 테스트 12명·14일 조건이 붙음 (근거는 `docs/CLOSED_TEST_TESTER_GUIDE.md` 2부 "개발자 계정 종류 확인")
- 올릴 파일: #621 서명 AAB
  - 2026-12-01 결정: 내부 테스트에 올린 versionCode 2(main `3d6c6e9e`)를 비공개 테스트 - Alpha 트랙에도 쓴다. `git log 3d6c6e9e..develop -- app/` 결과가 비어 있어(2026-12-01) 새로 만들 이유가 없음. 콘솔에서 Alpha 트랙 "새 버전 만들기" → "라이브러리에서 추가"로 versionCode 2를 고른다
  - 2026-12-01 Alpha 버전 만들기: App Bundle `2 (1.0.0)`(API 26 이상, 타겟 SDK 36), 출시 노트 ko-KR 3줄(첫 버전 안내, 주요 기능, "마이페이지 > 버그 제보"). 미리보기의 경고 1개는 "가독화(deobfuscation) 파일 없음"인데, release가 `isMinifyEnabled = false`(`app/build.gradle.kts`)라 난독화된 코드가 없어 올릴 매핑 파일이 없으므로 무시함. 이후 #631에서 R8을 켰다 (아래 "R8과 매핑 파일")
  - 2026-12-01 검토 제출: 게시 개요에서 "검토를 위해 변경사항 14개 제출" (비공개 테스트 - Alpha 6개: `2 (1.0.0)` 전체 출시·대한민국·프로덕션과 동기화 해제·트랙 다시 시작·테스터 목록·의견 이메일 / 기본 스토어 등록정보 ko-KR / 앱 콘텐츠 6개: 콘텐츠 등급·타겟층·처리방침 URL·광고·데이터 보안·건강 앱 / 앱 카테고리 "생산성". "제출해 주신 내용"(화면 설명: 게시되지 않았지만 앱 검토 때 고려되는 항목): 로그인 세부정보·광고 ID·정부 앱·금융 기능·포그라운드 서비스). 관리형 게시는 꺼 둠(통과하면 바로 게시). 제출 직후 게시 개요가 "검토 중인 변경사항"으로 바뀌고 그 안에 "일반적으로 발견되는 문제에 대한 빠른 검사 실행 중(최대 12분 남음)"이 표시됨
  - 2026-12-01 검토 결과: 게시 개요 > 제출 활동 > "제출 1"(소스 Play Console, 변경사항 14개)의 상태가 "출시됨"으로 바뀜. 제출 시각 2026-12-01 오전 1:22, 출시됨 시각 같은 날 오전 1:33 (콘솔 화면 표시 시각, 화면에 시간대 표시는 없음). 앱 콘텐츠 변경(데이터 보안 등)과 "제출해 주신 내용"(포그라운드 서비스 선언 등)이 들어간 제출이 거절 없이 "출시됨"으로 게시됨. 항목별 승인 표시는 보지 않음. 게시 뒤에도 Play 정책 검토로 조치가 올 수 있으니 콘솔 알림·개발자 계정 메일을 계속 확인한다
  - 버전이 게시되어 테스터가 참여할 수 있게 됨. 프로덕션 신청 조건(5절 앞부분 "개발자 계정 종류")은 테스터 12명 이상이 14일 이상 계속 참여하는 것이고 참여 시작은 사람마다 다르다. 테스트 기간 날짜·참여 인원 확인은 `docs/CLOSED_TEST_TESTER_GUIDE.md`(#665)에서 정한다
  - 2026-12-01 이후 올린 버전 (위 versionCode 2 재사용 결정은 그날 기준이고, 그 뒤 #867 등으로 `app/`이 바뀌어 새로 만들었다)

    | 버전 | main 커밋 | 올린 날·트랙 | 기록 |
    |------|-----------|--------------|------|
    | 1.0.1 (`versionCode` 3) | `be390d0b` | 2026-12-10, 비공개 테스트 - Alpha·내부 테스트 | #907 |
    | 1.0.2 (`versionCode` 4) | `9ab46f74` | 2026-12-17, 비공개 테스트 - Alpha·내부 테스트 | #925 |
    | 2.0.0 (`versionCode` 5) | `7d6eba1b` | 2026-12-25 내부 테스트, 2026-12-26 비공개 테스트 - Alpha·프로덕션 게시 | #939 |

  - 2026-12-26 검토 제출 (2.0.0, 첫 프로덕션 출시): 게시 개요에서 "검토를 위해 변경사항 5개 제출". 프로덕션과 비공개 테스트를 한 번에 검토받았다
    - 검토 결과: 통과. 2026-12-26 새벽 게시 개요에서 위 5개가 "변경사항이 게시 준비됨"으로 바뀐 것을 확인 (통과한 시각은 기록하지 않음). 포그라운드 서비스 선언을 따로 승인했다는 표시는 보지 않음
    - 게시: 같은 날 2차 규칙 배포와 닉네임 이전을 마친 뒤 "변경사항 5개 게시"를 누름. Play 스토어에 업데이트가 뜨는 것을 계정 소유자가 확인했고, 02:03(한국 시간)에 로그인 없이 연 스토어 페이지에서 2.0.0이 보임. 운영 `minVersionCode`는 같은 시각에 5로 올림. 배포 기록은 #939
    - 변경사항 5개: 프로덕션 `5 (2.0.0)` 전체 출시, 프로덕션 국가/지역 대한민국 추가, 비공개 테스트 - Alpha `5 (2.0.0)` 전체 출시, 기본 스토어 등록정보(ko-KR) 자세한 설명, 휴대전화 스크린샷
    - 앱 콘텐츠의 포그라운드 서비스 선언(1절 "녹화 기록")과 로그인 세부정보도 제출 전에 고쳐 저장함
    - 로그인 세부정보에 덧붙인 심사자 안내: 게시 전까지 새 닉네임은 영문 소문자로, 상점에서 산 종류의 화분은 Lv.1까지만 레벨업 (이유는 #939 "1차와 2차 사이의 한계"). 안내 칸은 500자까지
    - 출시 노트(ko-KR): Alpha는 1.0.2에서 달라진 점, 프로덕션은 첫 출시라 앱 소개로 따로 씀. 두 트랙 모두 테스트용 제한 안내는 넣지 않음 (2차 규칙을 배포한 뒤 게시하므로)
    - Alpha 버전 만들기의 미리보기에 오류·경고 없음
    - 관리형 게시 켬 (2026-12-25 게시 개요에서 확인). 통과해도 바로 게시하지 않고 #939의 2차 규칙 배포와 닉네임 이전을 먼저 함
    - 통과한 뒤 실제로 한 순서: 2차 규칙 배포 → 닉네임 이전 → 게시 → 스토어에서 2.0.0을 받을 수 있는지 확인 → `minVersionCode`를 5로 올리기. 이번에는 규칙을 먼저 올리므로 `docs/FORCE_UPDATE.md` "값을 올리는 순서"와 다르다. 2차 규칙부터 `minVersionCode`를 올릴 때까지 1.0.2에서는 글·댓글 작성이 거부되므로 이어서 진행함 (규칙 배포 01:52, `minVersionCode` 02:03, 한국 시간). 함수 6개는 닉네임 이전 뒤 게시 전에 배포함. 명령은 #939
  - 프로덕션 신청: 2026-12-17 대시보드에서 조건 충족을 확인하고 2026-12-18 오전 12:01에 신청함 (`docs/CLOSED_TEST_FEEDBACK.md` 6절)
  - 프로덕션 신청 검토 결과: 승인 (2026-12-24 계정 소유자가 알림. 결과 메일을 받은 날짜는 기록되지 않음, `docs/CLOSED_TEST_FEEDBACK.md` 6절 "프로덕션 신청 검토 결과")
  - 포그라운드 서비스 영상(1절 "지난 녹화 기록", `4f3d5f28`)과 비교: `4f3d5f28..3d6c6e9e`에서 1절 비교 경로와, 경로 밖이지만 영상에 나오는 종료 확인 창(`presentation/core/component/ConfirmDialog.kt`)의 변경은 글자 스타일(#825, 버튼 글자와 일부 화면 글자의 typography 변경, 홈 화분 변경 창 취소 버튼의 글자색 지정 포함), 학습 화면 위 여백 배치(#847), 홈 업그레이드 진행도 줄(#843), 출석·레벨업 창 안내 줄 삭제와 출석판 다음 칸의 TalkBack 상태 설명 "다음 출석" 추가(#804·#805)뿐 (그 밖의 파일 변경은 주석뿐). 출석·레벨업 창은 영상 장면에 없고, 영상에 나오는 화면 문구(`strings.xml` 포함)·알림·서비스 시작·중지 동작은 그대로라 다시 찍지 않음 (2026-12-01, diff로 확인)

### R8과 매핑 파일 (#631)

release 빌드는 R8로 코드·리소스를 축소하고 클래스·함수 이름을 줄인다. 줄인 이름을 원래대로 되돌리려면 그 빌드의 매핑 파일이 필요하다.

| 보는 곳 | 매핑 파일이 전달되는 방법 |
|---------|--------------------------|
| Play Console (비정상 종료·ANR) | AAB 안에 들어 있어 따로 올리지 않는다 (`BUNDLE-METADATA/com.android.tools.build.obfuscation/proguard.map`, 2026-12-24 로컬 `bundleRelease` 결과에서 확인) |
| Crashlytics | release를 빌드할 때 Gradle 작업 `uploadCrashlyticsMappingFileRelease`가 운영 프로젝트로 올린다. 인터넷이 필요하다 |

- 올리지 않을 release를 로컬에서 확인용으로 빌드할 때는 `-x uploadCrashlyticsMappingFileRelease`를 붙이면 매핑 파일을 올리지 않는다. **스토어에 올릴 빌드에는 붙이지 않는다**
- 새 AAB를 올린 뒤 확인할 것: 미리보기에 "가독화 파일 없음" 경고가 없는지, Crashlytics 스택트레이스가 원래 클래스 이름과 줄 번호로 보이는지
  - 2026-12-26 콘솔 확인 (2.0.0, `versionCode` 5): 번들 세부정보 "다운로드" 탭의 애셋에 "ReTrace 매핑 파일"(`mapping.txt`)이 있음
  - 같은 화면 "세부정보" 탭: DEX 코드 최적화 "높음", 최적화 비율 69%, 난독화 비율 70%, 축소 비율 70%, 압축되지 않은 총 DEX 크기 8.29MB. 2027-02-15부터 적용되는 Play 요구사항 중 DEX 기준(DEX 10MB 초과 앱은 최적화·축소·난독화 25% 이상, Play 도움말 answer/18852573)에 걸리지 않는다. 같은 날 적용되는 메모리 기준은 아직 확인하지 않음
  - 2026-12-26 Crashlytics 확인 (2.0.0): `AppCheckTokenFailureException` 비치명 기록의 스택 추적이 원래 클래스 이름과 줄 번호로 보이고, 줄 번호가 `7d6eba1b` 코드와 맞음. 일부 파일 이름은 `AppCheckDiagnostics.kt` 대신 클래스 이름으로 보인다 (`CrashlyticsAppCheckFailureReporter.java:74` 등)
  - 확인용 기록을 남기는 방법 (로그인과 저장하지 않은 공부 기록이 지워지므로 테스트 기기에서만 한다): 앱 데이터를 비우고, 앱을 연 직후(약 0.5초) 비행기 모드를 켜서 App Check 토큰 발급 도중에 끊는다. 인터넷을 켜고 앱을 다시 열면 전송된다. 처음부터 비행기 모드면 토큰을 요청하기 전에 멈춰 기록이 남지 않는다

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
- Play Console 확인 (2026-12-26): 내부 테스트에 올린 versionCode 5(2.0.0) 번들도 "16KB 지원"으로 표시됨
- 2026-12-25 재확인 (#1044 1단계, 로컬 `bundleRelease` 결과): `datastore-core`가 1.2.1에서 1.3.0으로 바뀜. `.so`는 그대로 8개(같은 2종 × ABI 4개)이고, 모든 `LOAD` 세그먼트가 `0x4000`, `GNU_RELRO`는 `libdatastore_shared_counter.so` 4개의 끝 주소가 16KB 정렬(`0xC000`)이고, `libandroidx.graphics.path.so` 4개는 같은 `LOAD` 안에 뒤따르는 쓰기 데이터가 없음. AGP는 그대로라 번들 설정은 다시 보지 않았고, 이 AAB는 콘솔에 올리지 않음
- 하지 않은 검사: bundletool로 APK를 직접 만들어 `zipalign -c -P 16`으로 보는 검사 (Gradle 캐시의 bundletool 1.18.3 jar는 `Main-Class`가 없어 단독 실행이 안 됨). 콘솔 표시로 대신함
- 다시 확인할 때 (0절의 의존성·AGP 버전 변경 때)
  1. `./gradlew :app:bundleRelease`로 AAB를 다시 만든다 (결과 `app/build/outputs/bundle/release/app-release.aab`. 서명 값이 없으면 서명 없이 만들어지지만 정렬 확인에는 상관없음). 스토어에 올리지 않을 빌드면 5절 "R8과 매핑 파일" 참고
  2. `unzip -q <AAB> -d <임시 폴더>`로 전부 푼다 (`unzip <AAB> 'base/lib/*'`처럼 경로 패턴을 주면 Git Bash의 unzip에서 `filename not matched`로 아무것도 꺼내지 못한 적이 있음)
  3. 그 안의 **모든** `.so`(새로 생긴 것만이 아니라 이름이 같은 것도. 버전이 바뀌면 내용만 바뀔 수 있음)를 `llvm-readelf -lW`로 열어 `LOAD` 정렬이 `0x4000` 이상인지 확인한다. 같은 출력에 `GNU_RELRO`가 있으면 위 개발자 문서의 "Check the RELRO security flag" 절 조건도 확인한다
  4. AGP를 바꿨으면 위 표 "번들 설정의 네이티브 라이브러리 처리" 행의 방법으로 `BundleConfig.pb`의 정렬 값도 확인한다. 단독 실행되는 bundletool이 있으면 `bundletool dump config --bundle=<AAB>` 결과에 `PAGE_ALIGNMENT_16K`가 있는지 보면 된다 (위 개발자 문서 기준, 이 명령은 직접 실행하지 않음). 콘솔 표시가 이 값까지 보는지는 미확인
  5. 새 AAB를 올리면 6절의 콘솔 표시도 그 버전으로 다시 확인한다

## 6. 입력 전 확인 목록

체크한 줄은 괄호 안 확인 날짜 기준이다. 처리방침·계정 삭제 안내를 다시 배포하거나, 탈퇴 처리(`functions/accountDeletion.js`, `functions/index.js`의 `deleteAccount`)·`firestore.rules`·색인·스토어 등록정보의 앱 이름이나 개발자 이름·`docs/ACCOUNT_DELETION_REQUEST.md`를 바꾸면, 콘솔 입력 전에 해당 줄을 다시 확인한다.

- [x] 계정 삭제 안내 페이지가 배포되어 로그인 없이 열린다 (2026-11-26 배포 확인, #632. 2026-11-30 로그인 없이 받은 `account-deletion.html`이 HTTP 200이고 develop 빌드와 같음)
- [x] 운영 Firestore에 `users/{uid}/blocks` 규칙이 배포되어 있다 (사용자 차단 설명 전에) (2026-11-30 확인: 그때 운영 규칙은 2026-11-27 #779 배포본이고 develop `firestore.rules`와 같음. 그 뒤 다시 배포해 2026-12-18에는 develop `ec675be5`, 2026-12-25에는 `7d5eedb0`, 2026-12-26에는 main `7d6eba1b`의 규칙과 같았고, 세 커밋 모두 `blocks` 규칙이 있음)
- [x] 2절의 "(분류 미확인)"·"(목적 미확인)"·"미확인" 줄(IP 주소, 앱 무결성 확인 정보, Firebase 인스턴스 ID 토큰, Firebase 사용 환경 정보, Google 계정 프로필 사진 주소, Google 계정 이름의 목적 등)을 콘솔 도움말로 확인해 정했다 (괄호 안 항목은 #781에서 정하지 못하고 넘긴 것) (2026-12-01: 도움말 answer 10787469 기준으로 2절 "도움말 기준"·"수집 항목"·"넣지 않은 항목"에 정함)
- [x] Firebase 콘솔 Authentication의 reCAPTCHA 설정이 꺼져 있다 (켜져 있으면 2절 "#781 확인 내용" `recaptcha` 행대로 처리방침 등을 먼저 고침) (2026-12-01: Authentication > 설정 > 사기 예방 > Fraud Defense 화면이 "먼저 reCAPTCHA를 설정하여 사이트 키를 만든 다음 여기로 돌아와 이 기능을 구성해야 합니다"로 나와 구성되지 않은 것으로 판단 (reCAPTCHA 키 목록은 직접 보지 않음). 2절 `recaptcha` 행의 "적지 않음" 유지)
- [x] Google Analytics 관리 > 데이터 수집의 Google 신호(Google signals)가 꺼져 있다 (켜져 있으면 처리방침 1절 마를 먼저 고침. 2절 "#781 확인 내용" `firebase-analytics` 행) (2026-12-01: GA 속성 plant-82b09 > 관리 > 데이터 수집 및 수정 > 데이터 수집에서 "Google 신호 데이터 수집"에 켜는 "사용" 버튼만 보여 꺼진 상태)
- [x] 최신 처리방침(#779·#785 반영본, 2026년 11월 27일 시행)이 배포되어 있다 (2026-11-27 Hosting 배포. 2026-11-30 운영 `privacy-policy.html`이 develop 빌드와 같음)
- [x] 배포된 처리방침과 데이터 보안 답변의 항목이 같다 (데이터 보안 양식 입력 때 대조) (2026-12-01, 2절 "콘솔 입력 기록". 2절 "넣지 않은 항목"에 이유를 적은 항목은 제외)
- [x] 광고 ID 선언을 "사용 안 함"으로 바꾸기 전에, 광고 ID 수집을 끈 AAB(#785)를 올렸다 (4절 "광고 ID" 행) (2026-11-30: Play에 올린 versionCode 2(#777, main `3d6c6e9e`, PR #795 포함. `docs/API_KEY_OAUTH.md` "다시 볼 때")를 Play 스토어로 설치한 SM-F711N(Android 15, 설치 시각 19:41)에서 요청 권한에 `AD_ID`·`ACCESS_ADSERVICES_*`가 없고, 20:54 Analytics 업로드 묶음 1개의 `resettable_device_id`가 빈 값(`app_instance_id`는 있음)임을 FA 로그로 확인. 그 뒤 콘솔 광고 ID 선언을 "아니요"로 저장. 그전에 콘솔에 저장되어 있던 값은 미확인. 그때는 데이터 보안 양식을 입력하기 전이라 광고 ID를 뺄 것이 없었다. 2026-12-01 입력함: "기기 또는 기타 ID"에 광고 ID 없음, 2절 "콘솔 입력 기록")
- [x] 포그라운드 서비스 영상 링크가 로그인 없이 열린다 (2026-11-27, 2.0.0 영상은 2026-12-25 확인. 1절 "녹화 기록")
- [x] #781(IP 주소·App Check 토큰의 처리방침 반영)이 끝났다 (데이터 보안 양식 입력 전에) (2026-11-26 닫힘, PR #790. 반영한 문장이 운영 처리방침(11월 27일 시행본)에 들어 있음을 2026-11-30 확인)
- [x] #778(메일로 받은 삭제 요청 처리 도구)이 준비되어 있다 (처리방침 9절이 2026년 11월 21일 시행본부터 가입을 마치지 않은 계정의 메일 삭제 요청을 안내하고, 11월 26일 시행본은 4절·6절에서 앱 없이 삭제하려는 경우까지 넓히며, 계정 삭제 URL을 등록하면 더 늘어남) (2026-11-26 닫힘, PR #789: `functions/scripts/deleteAccountByEmail.js`, 절차 `docs/ACCOUNT_DELETION_REQUEST.md`. 운영 서버에서 실행한 기록은 없음 (`docs/ACCOUNT_DELETION_REQUEST.md` 1절, 2026-11-30 기준))
- [x] 계정 삭제 안내 페이지에 스토어 등록 정보의 앱 이름 또는 개발자 이름이 나온다 (Play 계정 삭제 요구사항 도움말(answer 13327111)은 웹 링크가 스토어 등록정보에 보이는 앱 이름이나 개발자 이름 중 하나를 언급하면 된다고 함, 2026-11-30 원문 확인) (2026-11-30: 앱 이름은 둘 다 `Plant`(#786, `docs/PLAY_STORE_LISTING.md` "앱 이름"). 개발자 이름은 안내 페이지 4절이 "김태환 (taehwan-dev)"이고, 스토어에 보이는 개발자 이름은 미확인(Play Console 첫 화면 머리글의 계정 이름은 "zickk"))
- [x] #779(탈퇴 시 다른 이용자의 차단 목록에 있는 내 기록 삭제)의 함수·색인·규칙이 운영에 배포되어 있다 (처리방침·계정 삭제 안내 11월 27일 시행본이 "탈퇴 시 삭제"로 안내함) (함수·규칙은 2026-11-27 배포, 색인은 배포 시각을 조회하지 않음. 2026-11-30 확인: 운영 `deleteAccount` 갱신 시각이 PR #794 머지 뒤(2026-11-27 01:22 KST)이고 그 뒤 `functions/accountDeletion.js`와 `functions/index.js`의 `deleteAccount` 변경 없음(배포된 소스와 직접 비교하지는 않음), `blocks`의 `blockedUid` 컬렉션 그룹 색인 READY, 운영 규칙이 develop과 같음. 그 뒤 #635에서 `functions/accountDeletion.js`가 바뀌어 2026-12-26 main `7d6eba1b`의 `deleteAccount`를 운영에 다시 배포함. 이 커밋에도 `blockedUid`로 찾아 지우는 코드와 색인 정의가 있음. 다시 배포한 함수로 운영에서 탈퇴해 보지는 않음)
- [x] 올린 AAB의 번들 세부정보("최신 버전 및 번들" 화면에서 해당 버전 코드 줄의 화살표)에 16KB 페이지 크기 경고 없이 "16KB 지원"으로 표시된다 (#611. 2026-11-30 versionCode 2, 2026-12-26 versionCode 5 번들 "16KB 지원" 확인, 5절 "16KB 페이지 크기 지원". AAB를 새로 올리면 그 버전으로 다시 확인. versionCode 3·4 번들의 콘솔 표시를 본 기록은 없음 (미확인))
- [x] #779의 앱 변경(차단할 때 `blockedUid`를 함께 저장)이 Play에 올라가 있다 (#777에서 main으로 만드는 AAB부터) (2026-11-30: Play에 올린 versionCode 2는 main `3d6c6e9e`로 만든 것이고(`docs/API_KEY_OAUTH.md` "다시 볼 때"), main에 차단 기능(#660, `da04dacc`)과 `BlockedUserDto`에 `blockedUid`를 넣은 #779 커밋 `5ad95508`이 들어 있음을 git으로 확인. Play 설치본에서 차단을 실행해 저장된 문서를 보지는 않음. 이후 올린 versionCode 3·4·5도 이 커밋이 든 main으로 만듦)
