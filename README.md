# 창의경영고 분실물 센터

창의경영고 학생들이 분실물을 신고하고 습득물을 사진과 함께 올리는 앱입니다. 주인과 주운 사람은 앱 안에서 바로 채팅해서 돌려받을 장소와 시간을 정합니다. 로그인하지 않아도 앱을 열면 익명 계정이 자동으로 만들어져 바로 쓸 수 있습니다.

- 설치 페이지: https://eunyool10.github.io/changui-lost-found/
- 웹 버전: https://eunyool10.github.io/changui-lost-found/app/

## 기능

| 화면 | 할 수 있는 일 |
| --- | --- |
| 홈 | 보관 중인 습득물·찾는 중인 분실물 수, 분실물 신고, 습득물 등록, 최근 등록 |
| 습득물 / 분실물 | 종류 버튼, 검색, 해결된 물건 보기, 사진 목록 |
| 등록·수정 | 사진(촬영·앨범), 물건명, 종류, 장소, 날짜, 맡겨 둔 곳, 특징 |
| 상세 | 채팅하기, 상태 바꾸기, 공유(사진 포함), 수정, 삭제, 글 신고, 이 물건으로 온 대화, 비슷한 물건 추천 |
| 채팅 | 실시간 메시지, 사진 보내기, 오른쪽 위 메뉴: 사진 모아보기, 약속 잡기, 돌려줌 표시, 물건 정보, 신고, 차단, 나가기 |
| 이용 방법 | 잃어버렸을 때·주웠을 때 할 일, 채팅 주의, 자주 묻는 질문, 닉네임, 내가 올린 물건 |

1.0에서 휴대폰에만 저장해 둔 신고가 있으면, 2.0을 처음 열 때 목록에 올릴지 물어봅니다.

## 구성

| 폴더 | 내용 |
| --- | --- |
| `app/` | Android 앱 (Java, 외부 UI 라이브러리 없음, Firebase Auth·Firestore) |
| `web/app/` | 웹 버전 (같은 서버, Windows·Mac·iPhone에서는 설치형 웹 앱) |
| `web/` | 앱 소개·설치 페이지, 매니페스트, 서비스 워커, 아이콘 |
| `firestore.rules` | 서버 보안 규칙 |

### 서버 (Firebase 프로젝트 `changui-lostfound`)

- Firestore `(default)`, 서울(asia-northeast3), 무료 Spark 요금제
- Authentication: 익명 로그인
- 사진은 JPEG를 줄여 Firestore 문서에 넣습니다 (목록용 200px 썸네일은 글 안에, 1024px 원본은 `items/{id}/photo/main`)
- 무료 한도: 하루 읽기 5만 회, 쓰기 2만 회. 앱은 최근 글 150건만 받아 옵니다.

| 컬렉션 | 내용 | 읽기 | 쓰기 |
| --- | --- | --- | --- |
| `items` | 물건 글 | 앱 사용자 누구나 | 올린 사람만 |
| `items/{id}/photo` | 원본 사진 | 앱 사용자 누구나 | 올린 사람만 |
| `chats` | 물건 하나를 두고 두 사람이 나누는 대화 | 대화하는 두 사람만 | 두 사람만 (차단·나가기 반영) |
| `chats/{id}/messages` | 메시지 | 두 사람만 | 만들기만 |
| `abuseReports` | 신고 | 아무도 (운영자는 Firebase 콘솔에서 확인) | 만들기만 |

## 빌드

Android Studio에서 이 폴더를 열거나 명령줄에서 빌드합니다. JDK 17 이상이 필요합니다.

```
./gradlew assembleDebug
```

배포용 APK는 서명 키를 환경 변수로 넘겨 만듭니다. 키가 없으면 디버그 키로 서명됩니다.

```
KEYSTORE_PATH=... KEY_ALIAS=lostfound KEY_PASSWORD=... ./gradlew assembleRelease
```

| 항목 | 값 |
| --- | --- |
| 최소 Android | 6.0 (API 23) |
| compile / target SDK | 36 |
| Android Gradle Plugin | 9.1.1 (Gradle 9.3.1) |

웹 버전은 빌드가 필요 없는 정적 파일입니다. `web/` 폴더를 그대로 올리면 됩니다.

## 운영 안내

- 불쾌한 글이나 대화의 신고는 Firebase 콘솔 › Firestore › `abuseReports`에서 확인합니다.
- 글 내용에 개인정보를 쓰지 않도록 앱과 설치 페이지에서 안내합니다. 실제 학교 배포 전에는 학교 승인과 개인정보 처리 안내를 확인해 주세요.
- 학교 공식 홈페이지: https://cem-h.goegm.kr/cem-h/main.do
