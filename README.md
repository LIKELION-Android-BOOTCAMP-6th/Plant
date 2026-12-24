# 플랜트 (Plant)

## 🌱 프로젝트 소개

> "공부할수록 자라나는 나만의 정원"
>
> 집중 시간을 모아 나만의 화분을 키우고, 함께 공부하는 학습 관리 앱.

---

## 📖 서비스 배경

대부분의 학습 보조 앱은 개인의 기록에만 치중하여, 타인과의 소통을 통한 동기부여나 구체적인 학습 계획 공유에는 한계가 있습니다.

Plant는 학습 시간을 바탕으로 나만의 식물을 키우며 학습하는 재미를 부여하고, 게시판을 통해 동료들과 학습 기록을 공유하며 꾸준히 공부할 수 있는 환경을 제공하고자 개발되었습니다.

---

## 🎯 대상 사용자

| 유형 | 설명 |
|------|------|
| 기록형 학습자 | 공부 시간을 측정하고, 내 정원에 학습 기록이 쌓여가는 과정을 시각적으로 확인하고 싶은 분 |
| 자극형 학습자 | 다른 유저들의 실시간 공부 현황과 학습 게시글을 보며 동기부여를 얻고 싶은 분 |
| 전략형 학습자 | 다른 유저들이 공유한 학습 계획과 노하우를 참고하여 나만의 학습 경로를 설계하고 싶은 분 |

---

## ✨ 핵심 기능
 
### 1. 학습 중 (Studying)
 
- **스톱워치**: 학습 시작 시 경과 시간을 측정하며, 일시 정지 및 재개 기능을 제공합니다.
- **실시간 학습 현황**: Firebase를 활용하여 현재 함께 공부 중인 유저들의 상태를 실시간으로 확인할 수 있습니다. 동료들의 존재를 통해 혼자 공부할 때보다 더 높은 소속감과 동기부여를 얻습니다.
 
### 2. 학습 기록 (Study Records)
 
- **화분 키우기**: 누적 학습 시간을 채우고 성장 아이템(정성·햇빛·물·비료·영양제)을 소비하여 화분을 Lv.0에서 Lv.6까지 성장시킵니다. 학습 성과가 내 정원에 식물로 쌓여갑니다.
- **학습 보상**: 공부 시간에 따라 성장 아이템과 보너스박스를 획득하고, 상점에서 Gold로 성장 아이템과 새로운 화분 종류를 구매할 수 있습니다.
- **출석체크**: 하루 한 번 출석할 수 있고, 정해진 횟수를 채운 날에는 Gold나 성장 아이템을 받습니다.
- **리포트**: 달력과 일간·월간 통계로 공부한 날과 시간을 확인할 수 있습니다.
- **개별 학습 기록 확인**: 날짜별·화분별 학습 시간과 누적 기록을 시각적으로 확인하여 자신의 성장 과정을 한눈에 파악할 수 있습니다.
 
### 3. 공유 (Sharing & Community)
 
- **학습 기록 공유**: 자신의 학습 기록을 게시글로 공유하여 꾸준한 공부 습관을 인증합니다.
- **다른 유저의 기록 탐색**: 다른 유저들이 공유한 학습 계획과 노하우를 참고하여 나만의 학습 경로를 설계할 수 있습니다.
- **커뮤니티 소통**: 게시글에 댓글·좋아요로 학습 정보를 나누고 자유롭게 소통합니다.
- **신고·차단**: 부적절한 글과 댓글을 신고하고, 원하지 않는 사용자를 차단할 수 있습니다.
- **제보·제안**: 마이페이지에서 버그를 제보하거나 개선 사항을 제안할 수 있습니다.

---

## 📁 프로젝트 문서

- **프로젝트**: [GitHub 링크](https://github.com/LIKELION-Android-BOOTCAMP-6th/Plant/tree/develop)
- **발표자료**: [구글 드라이브](https://drive.google.com/file/d/1Mwvug51RlhaJiB6CjpF8rBXy9hWRgweU/view?usp=drive_link)

---

## 🖥️ 시연 영상

- **시연 영상**: [유튜브](https://youtu.be/ipBhhjw6aRo)

---

## 📆 개발 인원 및 기간

- **1차 개발 기간**: 2026/03/12 ~ 2026/04/07
- **개발 인원**: Android 5명
- **범위**: 인증, 홈, 학습, 커뮤니티, 마이페이지 기본 기능

- **2차 개발 기간**: 2026/06/23 ~ 진행 중
- **개발 인원**: Android 4명
- **범위**: CA 마이그레이션, Hilt 전환, 기능 고도화, 신규 기능
 

---

## 🙌 팀원 소개

| 이름 | GitHub |
|------|--------|
| 장지은 | [zzingenius](https://github.com/zzingenius) |
| 손지희 | [starlightfjh](https://github.com/starlightfjh) |
| 김태환 | [zickk-kth(taehwan-dev)](https://github.com/zickk-kth) |
| 김명준 | [jssmt247-crypto](https://github.com/jssmt247-crypto) |
| 송성호 | [sdfg7979-glitch](https://github.com/sdfg7979-glitch) |

---

## 📖 팀원 역할

| 코드 | 역할 | 담당 기능 |
|------|------|-----------|
| F1 | 인증·세션 | 회원가입, Google 로그인, 로그아웃, 자동 로그인, 회원 탈퇴 |
| F2 | 앱 골격·네비 | Bottom Navigation 구조 설계, Navigation Graph 구성, 화면 간 라우팅 처리 |
| F3 | 전체 UI 컨셉 | 앱 디자인 시스템 정의 (컬러·타이포·컴포넌트), Figma 화면 설계, 공통 UI 가이드라인 수립 |
| F4 | 홈 메인 | 홈 UI, 학습 현황 요약, 정원 표시, 식물 성장 로직 |
| F5 | 스터디 | 스톱워치(학습 시간 측정), 학습 기록 저장 |
| F6 | 커뮤니티 | 게시글 CRUD, 댓글·좋아요, 게시판 목록·상세 화면, 게시판 태그, 커뮤니티 활동 내역 |
| F7 | 마이페이지·설정 | 프로필 관리, 닉네임 설정, 다크모드 테마 설정 |
| F8 | QA | 기능별 테스트, 버그 리포트 및 추적, 릴리스 전 통합 테스트 수행 |

**1차 개발**

| 이름 | 담당 |
|------|------|
| 장지은 | F2, F3, F5, F6 |
| 김태환 | F1, F6, F8 |
| 손지희 | F3, F4, F6 |
| 김명준 | F7, F8 |
| 송성호 | F6 |

**2차 개발**

| 이름 | 담당 |
|------|------|
| 장지은 | 앱 골격·네비, 스터디, 커뮤니티, 아이템 |
| 김태환 | 인증·세션, 커뮤니티, 아이템, QA |
| 손지희 | 홈 메인, 리포트 |
| 김명준 | 마이페이지·설정, 출석체크, 리포트, QA |

---

## 📄 협업 문서

**설계**

- **PRD (기능 명세)**: [PRD](docs/PRD.md)
- **System Flow (처리 흐름·Cloud Functions)**: [SYSTEM_FLOW](docs/SYSTEM_FLOW.md)
- **User Flow (화면 목록·이동)**: [USER_FLOW](docs/USER_FLOW.md)
- **데이터 모델**: [데이터 모델](docs/DATA_MODEL.md)
- **화분 종류**: [POT_TYPES](docs/POT_TYPES.md)
- **화면 명세서**: [화면명세서](docs/SCREEN_SPEC.pdf)
- **기술 스택 및 선정 근거**: [Wiki](https://github.com/LIKELION-Android-BOOTCAMP-6th/Plant/wiki/기술-스택-및-선정-근거)

**개발 환경·서버**

- **개발·운영 Firebase 프로젝트, 배포 순서**: [FIREBASE_PROJECTS](docs/FIREBASE_PROJECTS.md)
- **Firebase 에뮬레이터**: [FIREBASE_EMULATOR](docs/FIREBASE_EMULATOR.md)
- **App Check**: [APP_CHECK](docs/APP_CHECK.md)
- **API 키·OAuth**: [API_KEY_OAUTH](docs/API_KEY_OAUTH.md)
- **Firestore 백업·복구**: [FIRESTORE_BACKUP](docs/FIRESTORE_BACKUP.md)
- **수동 UI 확인**: [MANUAL_UI_CHECK](docs/MANUAL_UI_CHECK.md)

**운영·출시**

- **강제 업데이트**: [FORCE_UPDATE](docs/FORCE_UPDATE.md)
- **신고·숨김 운영**: [MODERATION](docs/MODERATION.md)
- **계정 삭제 요청 처리**: [ACCOUNT_DELETION_REQUEST](docs/ACCOUNT_DELETION_REQUEST.md)
- **약관·이용 가이드 웹 페이지**: [LEGAL_HOSTING](docs/LEGAL_HOSTING.md)
- **Play Console**: [PLAY_CONSOLE](docs/PLAY_CONSOLE.md)
- **스토어 등록 정보**: [PLAY_STORE_LISTING](docs/PLAY_STORE_LISTING.md)
- **비공개 테스트**: [테스터 안내문](docs/CLOSED_TEST_TESTER_GUIDE.md), [피드백 정리](docs/CLOSED_TEST_FEEDBACK.md)

---

## 🛠️ 기술 스택

| 분류 | 기술 |
|------|------|
| Language | <img src="https://img.shields.io/badge/Kotlin-7F52FF?style=flat-square&logo=Kotlin&logoColor=white"> |
| UI Framework | <img src="https://img.shields.io/badge/Jetpack%20Compose-4285F4?style=flat-square&logo=Android&logoColor=white"> |
| Async | <img src="https://img.shields.io/badge/Coroutines%20%26%20Flow-7F52FF?style=flat-square&logo=Kotlin&logoColor=white"> |
| Architecture | <img src="https://img.shields.io/badge/MVVM-3DDC84?style=flat-square&logo=Android&logoColor=white"> <img src="https://img.shields.io/badge/Clean%20Architecture-3DDC84?style=flat-square&logo=Android&logoColor=white"> <img src="https://img.shields.io/badge/Feature--based-3DDC84?style=flat-square&logo=Android&logoColor=white"> <img src="https://img.shields.io/badge/Hilt%20%28DI%29-3DDC84?style=flat-square&logo=Android&logoColor=white"> |
| Navigation | <img src="https://img.shields.io/badge/Navigation%20Compose-4285F4?style=flat-square&logo=Android&logoColor=white"> |
| Backend | <img src="https://img.shields.io/badge/Firebase%20Auth-FFCA28?style=flat-square&logo=Firebase&logoColor=white"> <img src="https://img.shields.io/badge/Cloud%20Firestore-FFCA28?style=flat-square&logo=Firebase&logoColor=white"> <img src="https://img.shields.io/badge/Cloud%20Functions-FFCA28?style=flat-square&logo=Firebase&logoColor=white"> <img src="https://img.shields.io/badge/App%20Check-FFCA28?style=flat-square&logo=Firebase&logoColor=white"> <img src="https://img.shields.io/badge/Crashlytics-FFCA28?style=flat-square&logo=Firebase&logoColor=white"> <img src="https://img.shields.io/badge/Analytics-FFCA28?style=flat-square&logo=Firebase&logoColor=white"> |
| Local Storage | <img src="https://img.shields.io/badge/Preferences%20DataStore-3DDC84?style=flat-square&logo=Android&logoColor=white"> |
| Build | <img src="https://img.shields.io/badge/Gradle%20KTS-02303A?style=flat-square&logo=Gradle&logoColor=white"> <img src="https://img.shields.io/badge/KSP-7F52FF?style=flat-square&logo=Kotlin&logoColor=white"> |
| Design & Tools | <img src="https://img.shields.io/badge/Figma-F24E1E?style=flat-square&logo=Figma&logoColor=white"> <img src="https://img.shields.io/badge/Android%20Studio-3DDC84?style=flat-square&logo=android&logoColor=white"> <img src="https://img.shields.io/badge/GitHub-181717?style=flat-square&logo=GitHub&logoColor=white"> <img src="https://img.shields.io/badge/Notion-000000?style=flat-square&logo=Notion&logoColor=white"> |

---
 
## 🏗️ 앱 구조 / 아키텍처
 
Plant 프로젝트는 코드의 구조를 명확하게 나누고 유지보수를 쉽게 하기 위해 **MVVM(Model-View-ViewModel)** 아키텍처 패턴과 **클린 아키텍처(Clean Architecture)** 원칙을 기반으로 설계되었습니다.
 
- **UI Layer**: Jetpack Compose를 사용해 구성하였으며, 화면에 필요한 데이터는 ViewModel에서 StateFlow를 통해 관리합니다.
- **ViewModel**: 앱의 상태를 관리하고 비즈니스 로직을 처리하는 역할을 수행하며, UI는 이 상태를 관찰하여 데이터가 변경될 때 자동으로 화면이 갱신되도록 구성하였습니다.
- **DataSource**: Firebase(Firestore, Authentication) 등 외부 데이터 소스와의 실제 통신을 담당합니다. Remote/Local로 나누고 기능별로 구현하였으며, 한 DataSource가 여러 Firebase 서비스를 함께 쓰기도 합니다.
- **Repository**: 하나 이상의 DataSource를 조합하여 도메인에 필요한 데이터를 제공하는 역할을 수행합니다. 이를 통해 상위 계층(UseCase·ViewModel)은 데이터가 어디서 오는지 알 필요 없이 Repository 인터페이스에만 의존하게 되어, 데이터 접근 로직과 비즈니스 로직이 분리되고 유지보수성과 테스트 용이성이 향상되었습니다.
- **Hilt (DI)**: `Hilt`를 사용하여 의존성 주입을 관리합니다. `@HiltViewModel`, `@Inject`, `@Module`/`@InstallIn` 등을 통해 Repository, DataSource 등 각 계층의 객체 생성과 주입을 자동화하였으며, 이를 통해 객체 간 결합도를 낮추고 테스트 용이성과 유지보수성을 향상시켰습니다.
 
```
UI (Composable) → ViewModel → UseCase → Repository → DataSource (Firebase, DataStore)
```

단순한 조회·저장은 ViewModel이 UseCase 없이 Repository를 직접 부르기도 합니다.
 
## ⚙️ 환경 설정
 
- `google-services.json` 파일이 필요합니다. debug 빌드는 개발 Firebase 프로젝트, release 빌드는 운영 프로젝트를 씁니다 ([docs/FIREBASE_PROJECTS.md](docs/FIREBASE_PROJECTS.md)).
  - 개발용은 `app/src/debug/google-services.json`, 운영용은 `app/src/release/google-services.json`에 둡니다.
  - debug 빌드는 패키지명이 `com.a32b.plant.dev`, 앱 이름이 "Plant Dev"라 운영 앱과 같은 기기에 함께 설치됩니다.
  - 새 팀원·새 PC는 debug SHA-1을 개발 프로젝트의 Android 앱과 개발 프로젝트 Android API 키 앱 제한 두 곳에 추가해야 합니다 ([docs/FIREBASE_PROJECTS.md](docs/FIREBASE_PROJECTS.md#팀원이-처음-받을-때-pc마다-한-번), 등록하지 않았을 때의 실패는 운영 프로젝트에서 확인한 동작). 운영 프로젝트에도 debug SHA-1을 등록하는 것은 #846 이전 브랜치의 debug 빌드를 쓸 때만 필요합니다 ([docs/API_KEY_OAUTH.md](docs/API_KEY_OAUTH.md#새-팀원새-pc가-생기면)). 그런 브랜치를 빌드할 때의 주의점은 [docs/FIREBASE_PROJECTS.md](docs/FIREBASE_PROJECTS.md#846이-들어가지-않은-브랜치를-빌드할-때)에 있습니다.
- 로컬 키는 커밋하지 않고 별도 설정 파일로 관리합니다.
- Firestore 색인은 `firestore.indexes.json`, 보안 규칙은 `firestore.rules`로 관리합니다. 콘솔에서 직접 만들지 않고 파일을 고쳐 배포합니다 ([배포 순서](docs/FIREBASE_PROJECTS.md#서버-배포-순서)).
- Cloud Functions 코드는 `functions/`, 보안 규칙 테스트는 `rules-test/`에 있습니다. Node.js 24(규칙 테스트는 24.12 이상)를 쓰며, 로컬 실행과 테스트는 [docs/FIREBASE_EMULATOR.md](docs/FIREBASE_EMULATOR.md)를 봅니다.
 
---
 
## 🚀 실행 방법
 
- Android Studio Otter 3 Feature Drop (2025.2.3) 이상 필요 (AGP 9.0 지원 버전)
- JDK 17 (CI 빌드 기준, 컴파일 대상은 Java 11)
- Android SDK min 26 / target 36 / compile 36
- 프로젝트 오픈 후 Gradle Sync
- 에뮬레이터 또는 실기기에서 실행

