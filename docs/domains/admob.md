# AdMob 광고 실적

> 관련 패키지: `src/main/java/com/dongsoop/dongsoop/admob/**`

## Responsibility

동숲 Android·iOS 앱의 광고 요청수, 일치 요청수, 노출수, 클릭수, 추정 수익을 관리자 웹에 제공한다. 일반 사용자, 모바일 클라이언트, 웹 광고 집행, 확정 지급액, 타 광고 네트워크 수익은 범위에 포함하지 않는다.

## Terminology

- **AdMob Network report**: Google AdMob Reporting API의 네트워크 보고서. 미디에이션으로 연결된 다른 네트워크 수익을 합산하지 않는다.
- **추정 수익**: 조회한 보고서 통화의 잠정 수익. API에는 1 통화 단위의 백만분의 일(micros)을 정수 문자열로 제공한다. 요청수·일치 요청수·노출수·클릭수는 0 이상의 64비트 정수 문자열로 제공한다.
- **실적 스냅샷**: 특정 보고서 종료일을 기준으로 마지막 성공 시 가져온 30일 실적.

## Main Flow

```text
관리자 웹 → Next.js BFF → JWT·App Check·관리자 권한과 웹 서버 키 확인
                            ↓
                      최근 실적 스냅샷
                            ↓ 조회 날짜가 바뀐 첫 요청
                      Google OAuth 갱신 → 동숲 앱 두 개의 AdMob 보고서
```

`GET /admin/admob/report?days=7|30` 으로 어제까지의 실적을 조회한다. Google API가 지정 가능한 `America/Los_Angeles` 기준이며, 기준 시간대·시작/종료일·마지막 성공 시각·오래된 자료 여부·보고서 경고 여부를 함께 반환한다. Android·iOS 앱 ID 둘 다 설정하지 않으면 전체 AdMob 계정 단위로 가져오는 대신 비활성화한다. Google 요청은 앱 ID로 필터링하며, 다른 앱 또는 범위 밖 행을 포함한 응답은 저장하지 않는다.

응답 `rows`의 일자·플랫폼 행에는 광고 요청수(`adRequests`), 광고가 반환된 요청수(`matchedRequests`), 노출수(`impressions`), 클릭수(`clicks`), 추정 수익(`estimatedEarningsMicros`)이 포함된다. 7일/30일, 플랫폼별 비율은 동일 범위의 합계로 계산한다. CTR = 클릭수 ÷ 노출수, 일치율 = 일치 요청수 ÷ 광고 요청수, 표시율 = 노출수 ÷ 일치 요청수, eCPM = 추정 수익 ÷ 노출수 × 1,000. 분모가 0이면 비율을 표시하지 않는다. 추가 지표 값이 누락되거나 유효하지 않으면 해당 값만 `null`로 두고 `upstreamWarning`을 반환한다. 기존 노출수와 추정 수익은 계속 표시할 수 있으며, 추가 지표가 일부 행에서 누락된 집계 범위에서는 해당 지표 및 관련 비율을 표시하지 않는다. 기존 필수 지표가 누락된 보고서는 갱신 실패로 처리한다. 광고 단위·국가·앱 버전별 세부 분류는 포함하지 않는다.

## Decisions

- 백엔드에서 Google 토큰과 보고서를 처리한다. 웹에는 AdMob OAuth 자격증명과 앱 ID를 내려주지 않는다. 브라우저에는 관리자 세션이 필요하며, 백엔드는 별도의 서버 간 요청 키도 요구한다. 단순히 UI 링크를 숨기는 조치는 권한 검사로 취급하지 않는다. 응답에는 `Cache-Control: private, no-store`를 적용한다.
- 7일·30일 모두 동일한 30일 스냅샷에서 읽는다. 변경된 날짜의 첫 조회 시 1회만 갱신하며, 조용한 기간에 불필요한 정기 호출·DB 변경을 추가하지 않는다. 이 초기 설계에서 캐시는 백엔드 인스턴스별 메모리에 있고, 인스턴스 재시작 후 첫 조회는 Google 호출이 필요하다.
- 오늘 수치는 제외한다. 수익은 통합 정산 값으로 간주하지 않는다. Google이 반환한 경고는 웹에서 안내하며, 보고서 통화와 숫자의 정밀도를 유지한다.

## Failure Handling

- 설정이 없거나 새 데이터를 가져오지 못했고 사용할 스냅샷도 없으면 503을 반환한다. 비어 있는 정상 보고서와 장애를 구분한다.
- 마지막 정상 결과가 7일 이내라면, 갱신 실패 시 그 보고서를 원래 날짜 범위·성공 시각과 `stale=true`로 보여준다. 갱신 실패 뒤 15분 동안 재호출을 제한한다.
- 응답과 로그에 Google 오류 원문과 자격증명을 노출하지 않는다.

## Configuration

기본값은 비활성화다. Google Cloud에서 AdMob API를 활성화하고, 동숲 AdMob 계정 보고서를 읽을 수 있는 사용자에게 [Google OAuth 설정](https://developers.google.com/admob/api/v1/auth)에 따라 `https://www.googleapis.com/auth/admob.report`만 요청해 오프라인 갱신 토큰을 준비한다. 장기 사용 시 External/Testing 토큰은 [만료 조건](https://developers.google.com/identity/protocols/oauth2#expiration)을 확인한다.

| 설정 | 입력 위치 |
|---|---|
| `ADMOB_ENABLED` | 백엔드에서만 켜기 |
| `ADMOB_PUBLISHER_ID` (`pub-…`) | 백엔드 |
| `ADMOB_ANDROID_APP_ID`, `ADMOB_IOS_APP_ID` (`ca-app-pub-…~…`) | 백엔드 |
| `ADMOB_CLIENT_ID`, `ADMOB_CLIENT_SECRET`, `ADMOB_REFRESH_TOKEN` | 백엔드 전용 비밀 관리 |
| `ADMOB_WEB_ACCESS_KEY` | 백엔드와 Next.js 서버 런타임에만 같은 임의 비밀 키 (예: CSPRNG로 생성한 32바이트 키) |

어떤 값도 저장소, 공개 빌드 인자, `NEXT_PUBLIC_` 환경변수 또는 로그에 넣지 않는다.

## Related Documents

- [AdMob Network report API](https://developers.google.com/admob/api/reference/rest/v1/accounts.networkReport/generate)
- 공통 용어 → [Glossary](../glossary.md)
