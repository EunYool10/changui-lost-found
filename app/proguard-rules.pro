# Credential Manager가 Play 서비스 구현을 리플렉션으로 찾습니다.
-if class androidx.credentials.CredentialManager
-keep class androidx.credentials.playservices.** {
  *;
}

