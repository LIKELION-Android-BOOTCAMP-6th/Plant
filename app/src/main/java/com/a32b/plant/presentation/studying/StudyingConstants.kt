package com.a32b.plant.presentation.studying

import com.a32b.plant.domain.model.StudyLog

object StudyingConstants {
    // 학습 목표 최대 개수 — 처음 진입 입력 다이얼로그 / 확인 다이얼로그 "추가하기" 공통 기준
    const val MAX_STUDY_LOG_SIZE = 10
    const val STUDY_LOG_LIMIT_MESSAGE = "학습 목표는 최대 ${MAX_STUDY_LOG_SIZE}개까지 추가할 수 있어요"
    // 최대 개수일 때 "추가하기" 버튼의 TalkBack 상태 안내 — 버튼 이름 뒤에 이어서 읽힘
    const val STUDY_LOG_LIMIT_STATE_DESCRIPTION = "최대 ${MAX_STUDY_LOG_SIZE}개 도달"
    // 최대 개수 안내 토스트 중복 방지 간격 — Toast.LENGTH_LONG 표시 시간(약 3.5초)과 맞춤
    const val STUDY_LOG_LIMIT_TOAST_INTERVAL_MS = 3_500L
    // 학습 보상을 받을 수 있는 최소 학습 시간 (1시간) — 표시용. 보상 티어 표 원본은 서버(functions/calculations.js STUDY_REWARD_TIERS)
    const val REWARD_MIN_STUDY_TIME_MS = 60 * 60 * 1000L
    // 결과 화면에서 보상이 이 시간 넘게 오지 않으면 "늦어지고 있어요" 안내 (함수 콜드 스타트는 수 초, 재시도는 더 걸릴 수 있음)
    const val REWARD_DELAY_NOTICE_MS = 15_000L
    // 공부 중 로컬 백업 주기 (#668) — 공부 중에 StudySessionController.tick이 이 주기로 7일 경과를 확인하고 학습 시간을 저장한다
    // 앱이 강제 종료되면 마지막 저장 뒤의 시간(최대 이 주기)을 잃는다. 학습 화면이 가려질 때(ON_STOP)와 최근 앱에서 밀어 닫을 때는 바로 저장한다
    const val LOCAL_BACKUP_INTERVAL_MS = 30_000L
    // 공부 중 "공부 중" 표시(studying/{uid}) 갱신 주기 (#615) — Firestore 쓰기와 다른 사람 학습 화면의 공부 중 목록 리스너 읽기를 줄이려고 10분
    // 서버 정리 기준(functions/studyingCleanup.js STUDYING_STALE_MS)과 앱의 유령 숨김 기준(ObserveStudyingUsersUseCase.STALE_THRESHOLD_MS)은
    // 이 주기의 2배 이상으로 둔다 — 주기에 가깝거나 짧으면 갱신이 조금만 늦어도(네트워크 지연·잠깐 끊김) 공부 중인 사람이 지워지거나 숨겨진다
    const val STUDYING_USER_UPDATE_INTERVAL_MS = 10 * 60_000L
    // 일시정지 후 "공부 중" 표시를 지우기까지 기다리는 시간 (#667)
    const val STUDYING_USER_DELETE_DELAY_MS = 10_000L
    // 일시정지 알림이 자동으로 사라지는 시간 (#883) — 그 뒤 앱을 새로 열면 홈 복구 창에서 처리한다
    const val PAUSED_NOTIFICATION_TIMEOUT_MS = 30 * 60_000L
    // 세션 하나에 기록할 수 있는 최대 학습 시간(StudyLog.MAX_STUDYING_TIME_MS)의 시간 단위 표시용 (#623)
    const val MAX_STUDYING_HOURS = StudyLog.MAX_STUDYING_TIME_MS / (60 * 60 * 1000L)
    // 최대 학습 시간에 도달해 타이머를 일시정지했을 때 안내 (#623) — 제목은 학습 화면 안내 창과 알림에 같이 쓴다
    const val TIME_LIMIT_TITLE = "학습 시간이 ${MAX_STUDYING_HOURS}시간에 도달했어요"
    const val TIME_LIMIT_MESSAGE = "한 번에 최대 ${MAX_STUDYING_HOURS}시간까지 기록할 수 있어 타이머를 일시정지했어요.\n학습을 종료하면 ${MAX_STUDYING_HOURS}시간으로 저장돼요."
    const val TIME_LIMIT_NOTIFICATION_MESSAGE = "타이머를 일시정지했어요. 학습을 종료하면 ${MAX_STUDYING_HOURS}시간으로 저장돼요."
}
