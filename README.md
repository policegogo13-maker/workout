# 운동수첩 (Android)

등산·달리기·걷기·자전거·그룹운동 기록 앱. 기록은 모두 휴대폰 안에만 저장된다.

![화면 미리보기 (시험용 기록과 사진)](docs/preview.png)

- `Engine.kt` 거리·시간·고도 계산 (기록 중과 다시 볼 때 같은 코드)
- `Recorder.kt` / `RecordService.kt` 진행 중인 기록, 화면이 꺼져도 도는 GPS 서비스
- `Geo.kt` 국가지점번호, 일몰, 길 이탈 판정
- `assets/www` 화면(HTML/JS), `Bridge`로 네이티브와 연결

빌드: `local.properties`에 `sdk.dir`를 적고 `gradle :app:assembleRelease`
시험: `gradle :app:testDebugUnitTest`, 기기 연결 후 `gradle :app:connectedDebugAndroidTest`

`signing/`의 키로 서명해야 기존 앱 위에 업데이트된다. 잃어버리면 업데이트할 수 없고, 공개 저장소에 올리면 안 된다.
