# 운동수첩 (Android)

등산·달리기·걷기·자전거·그룹운동 기록 앱. 기록은 모두 휴대폰 안에만 저장된다.

![화면 미리보기 (시험용 기록과 사진)](docs/preview.png)

- `Engine.kt` 거리·시간·고도 계산 (기록 중과 다시 볼 때 같은 코드)
- `Recorder.kt` / `RecordService.kt` 진행 중인 기록, 화면이 꺼져도 도는 GPS 서비스
- `Geo.kt` 국가지점번호, 일몰
- `Guide.kt` 지난 코스 따라가기 (진행, 남은 거리·오르막·시간, 이탈·도착 판정)
- `assets/www` 화면(HTML/JS), `Bridge`로 네이티브와 연결

빌드: `local.properties`에 `sdk.dir`를 적고 `gradle :app:assembleRelease`
시험: `gradle :app:testDebugUnitTest`, 기기 연결 후 `gradle :app:connectedDebugAndroidTest`

`signing.properties`와 `release.jks`가 든 폴더를 `SIGNING_DIR`로 알려줘야 서명된 APK가 나온다. 같은 키로 서명해야 기존 앱 위에 업데이트된다. 잃어버리면 업데이트할 수 없고, 공개 저장소에 올리면 안 된다.

## 새 버전 배포

앱은 `download` 브랜치의 `version.json`을 보고 스스로 업데이트한다.

1. `app/build.gradle.kts`의 `versionCode`(1씩 증가)와 `versionName`을 올리고 `main`에 커밋
2. `SIGNING_DIR=... gradle :app:assembleRelease`
3. `download` 브랜치에 APK와, `versionCode`·`versionName`·`notes`·`file`·`sha256`을 맞춘 `version.json`을 올린다

## PC 화면

`pc/`는 앱의 백업 zip을 브라우저에서 여는 정적 페이지다. 파일은 브라우저 안에서만 읽는다. `gh-pages` 브랜치에 `pc/`의 내용과 `app/src/main/assets/www/lib`를 함께 올려 배포한다.

![PC 화면 (시험용 기록과 사진)](docs/pc.png)

`pc/engine.js`와 `pc/relief.js`는 `Engine.kt`, `Relief.kt`와 같은 계산을 한다. 고칠 때는 양쪽을 함께 고치고 `gradle :app:testDebugUnitTest && node tools/pc_check.js`로 대조한다.

## 지도 자료

지도 © OpenStreetMap 기여자. 지형도의 음영과 등고선은 [Terrain Tiles](https://registry.opendata.aws/terrain-tiles/) 고도 자료로 앱이 직접 그린다([출처 표기](https://github.com/tilezen/joerd/blob/master/docs/attribution.md)). 약 30m 간격 자료라 좁은 바위 봉우리는 실제보다 낮고 둥글게 나온다. 원본 곳곳에 있는 잘못된 줄(-수천 m)은 읽을 때 메운다.
