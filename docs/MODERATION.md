# 신고·숨김 게시물 운영 방법 (#635)

신고가 쌓였거나 운영진이 숨긴 게시글·댓글은 서버 함수가 원래 내용을 작성자 본인만 읽을 수 있는 `moderation`으로 옮기고, 공개 문서의 내용은 비운다. 다른 사용자에게 앱은 비워진 글을 "숨김 처리된 게시글"로 보여 준다 (#428).

코드: `functions/moderation.js` (처리), `functions/index.js` (트리거), `firestore.rules` (접근 제한)

## 저장 위치

| 대상 | 공개 문서 (비움) | 원래 내용 |
|---|---|---|
| 게시글 | `posts/{postId}`의 `title`, `content`, `studyLogs`(공유한 학습 기록) | `moderation/{postId}` |
| 댓글 | `posts/{postId}/comments/{commentId}`의 `content` | `moderation/{postId}/hiddenComments/{commentId}` |

보관 문서의 필드: `original`(원래 내용), `hiddenBy`(`reports` = 신고 누적, `operator` = 운영진), `hiddenAt`(숨긴 시각), `authorId`(작성자 uid. 규칙이 이 값으로 작성자만 읽게 하므로 고치지 않는다. 탈퇴로 익명화된 댓글은 `""`)

내 활동(`activities`)에 복사된 제목·댓글도 숨김 문구로 바뀌고, 숨김을 풀면 원래 내용으로 돌아온다.

## 자동 처리

- 기각(`dismissed`)하지 않은 신고가 5건 이상이면 숨긴다
- 신고를 기각하거나 지워 5건 미만이 되면 자동으로 되돌린다. 운영진이 숨긴 글(`hiddenBy: operator`)은 되돌리지 않는다
- 게시글·댓글을 지우거나 작성자가 탈퇴하면 보관한 원래 내용도 지운다. 탈퇴로 익명화되는 댓글은 보관한 내용도 "- 삭제된 댓글입니다. -"로 바꾼다

## 콘솔에서 하는 일

Firebase 콘솔 > Firestore에서 필드 하나만 바꾼다. 나머지는 함수가 맞춘다.

| 하려는 일 | 방법 |
|---|---|
| 숨긴 글의 원래 내용 확인 | 위 표의 `moderation` 문서에서 `original`을 본다 |
| 글·댓글 숨기기 | 게시글·댓글 문서의 `isHidden`을 `true`로 바꾼다 |
| 숨김 풀기 | 게시글·댓글 문서의 `isHidden`을 `false`로 바꾼다. 원래 내용이 돌아오고, **그 글에 남은 신고는 모두 기각되어 신고 수가 0이 된다** (신고 수가 5 이상으로 남으면 앱이 계속 가리기 때문) |
| 허위 신고 한 건만 기각 | `reports` 문서의 `status`를 `dismissed`로 바꾼다. 신고 수는 함수가 다시 센다 |
| 신고로 숨겨진 글을 신고 수와 관계없이 계속 숨기기 | `moderation` 문서의 `hiddenBy`를 `operator`로 바꾼다 |

- 신고가 기각된 사람은 같은 글을 다시 신고할 수 없다 (신고 문서가 남아 있어 앱과 규칙이 막는다). 숨김을 푼 뒤 다시 문제가 되면 `isHidden`을 `true`로 바꿔 직접 숨긴다
- `reportCount`는 직접 고치지 않는다. 다음 신고·기각 때 신고 문서 수로 다시 계산된다
- `moderation` 문서를 직접 지우지 않는다. 원래 내용을 되돌릴 수 없다

## 작성자에게 보이는 모습

- 게시글 상세 화면에서 숨긴 내 글·내 댓글의 원래 내용이 "숨김 처리되어 나에게만 보여요" 안내와 함께 보인다. 게시글 작성자라도 남이 쓴 숨긴 댓글은 볼 수 없다
- 커뮤니티 목록과 내 활동에는 다른 사용자와 똑같이 숨김 문구만 보인다
- 삭제는 할 수 있고, 수정은 앱과 보안 규칙이 모두 막는다
- 지운 직후 보관 문서가 정리되기 전에는 같은 문서 ID로 다시 만들 수 없다 (규칙). 다시 만들면 함수가 숨김을 푼 것으로 보기 때문이다. 앱은 새 ID를 쓰므로 영향이 없다
- 원래 내용을 받지 못하면(오프라인 등) 숨김 문구가 보인다

## 처음 배포할 때

- 함수: `onReportWritten`, `onPostHiddenChanged`, `onCommentHiddenChanged`, `cleanUpModerationOnCommentDelete`(새 함수), `onPostDeleted`, `deleteAccount`(바뀐 함수). 규칙: `firestore.rules`. 개발 → 운영 순서로 한다 (`docs/FIREBASE_PROJECTS.md`)
- 배포 전에 이미 숨겨진 글은 함수가 스스로 찾아 옮기지 않는다. 콘솔에서 아래 문서를 찾아 처리한다

| 배포 전 상태 | 방법 |
|---|---|
| `reportCount`가 5 이상, `isHidden`이 `false` | `isHidden`을 `true`로 바꾼다 |
| `isHidden`이 이미 `true` | `false`로 바꿨다가 `true`로 바꾼다 (값이 바뀌어야 함수가 실행된다). 신고가 5건 이상이면 `false`로 바꿨을 때 함수가 바로 다시 숨기므로, `isHidden`이 `true`로 돌아왔는지 보고 아니면 바꾼다 |

- `isHidden`을 직접 `true`로 바꿔 숨긴 글은 운영진 숨김(`hiddenBy: operator`)으로 기록되어 신고를 기각해도 풀리지 않는다. 신고 수에 따라 풀리게 하려면 `moderation` 문서의 `hiddenBy`를 `reports`로 바꾼다
