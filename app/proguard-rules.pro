# Credential Manager가 Play 서비스 구현을 리플렉션으로 찾습니다.
-if class androidx.credentials.CredentialManager
-keep class androidx.credentials.playservices.** {
  *;
}

# 카카오 SDK: 내부 통신(Retrofit)과 응답 모델(Gson)은 리플렉션으로 쓰여서
# 배포 빌드(R8)에서 지우거나 이름·제네릭 정보를 바꾸면 앱이 켜질 때 멈춥니다.
-keepattributes Signature, InnerClasses, EnclosingMethod, RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations, AnnotationDefault
-keep class com.kakao.sdk.** { *; }
-keep interface com.kakao.sdk.** { *; }
-keep class * extends com.google.gson.TypeAdapter
-keep,allowobfuscation,allowshrinking interface retrofit2.Call
-keep,allowobfuscation,allowshrinking class retrofit2.Response
-keep,allowobfuscation,allowshrinking class kotlin.coroutines.Continuation
-if interface * { @retrofit2.http.* <methods>; }
-keep,allowobfuscation interface <1>
-dontwarn org.bouncycastle.jsse.**
-dontwarn org.conscrypt.*
-dontwarn org.openjsse.**
