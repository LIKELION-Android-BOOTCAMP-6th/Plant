# release 빌드의 R8(코드·리소스 축소) 규칙 (#631)
# 여기에는 우리 앱 코드에 필요한 규칙만 둔다. Hilt, kotlinx.serialization(Routes), Compose, Firebase 등은 라이브러리에 들어 있는 규칙이 함께 적용된다
# 적용된 전체 규칙: 빌드 후 app/build/outputs/mapping/release/configuration.txt

# Firestore DTO
# toObject()·set()은 실행 중에 인자 없는 생성자와, 이름이 맞는 getter·setter를 찾고, Firestore 라이브러리에는 이를 지켜 주는 규칙이 없다
# 없으면 release에서만 필드가 비거나 앱이 죽는다. Firestore와 주고받는 클래스는 반드시 이 패키지에 둔다
-keep class com.a32b.plant.data.model.** { *; }

# Firestore가 실행 중에 읽는 정보: @PropertyName·@DocumentId·@ServerTimestamp, List<CommentDto> 같은 제네릭 타입
# 지금은 기본 규칙(proguard-android-optimize.txt)에도 있지만, 빠지면 DTO가 깨지므로 직접 적어 둔다
-keepattributes RuntimeVisibleAnnotations,AnnotationDefault,Signature,InnerClasses,EnclosingMethod

# Crashlytics (#622): 스택트레이스에 줄 번호를 남긴다
# 아래 -keep은 Exception을 상속한 public 클래스의 이름만 지킨다 (Firebase 문서의 선택 항목). AppError는 Throwable을 상속해 대상이 아니다
# App Check 실패 기록(AppCheckDiagnostics)이 예외 클래스 이름을 문자열로 남기므로, 지우면 줄어든 이름이 기록될 수 있다
# 나머지 이름은 빌드할 때 Crashlytics Gradle 플러그인이 올리는 매핑 파일로 콘솔에서 되돌린다
-keepattributes SourceFile,LineNumberTable
-keep public class * extends java.lang.Exception
