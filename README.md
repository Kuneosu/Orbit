# Orbit · AI 잔여량

Android 홈 위젯과 macOS 메뉴 막대에서 Codex, Gemini, Claude Code의 **남은 한도**와 **초기화까지 남은 시간**을 확인합니다. 각 기기가 독립적으로 조회하며 별도의 중계 서버를 두지 않습니다.

| 플랫폼 | 버전 | 시작하기 |
| --- | --- | --- |
| Android | 1.3.1 | 아래의 홈 위젯 안내와 [Android 소스](android/) |
| macOS | 1.2.0 | [메뉴 막대 앱 빌드와 사용법](macos/README.md) |

두 앱은 [표시 규칙](shared/specs/quotas.md)과 [모의 입력](shared/fixtures/)을 공유합니다. 로그인, 표시 설정, 이전 기록은 각 기기에서 관리합니다.

## Android 홈 위젯

전자잉크 스타일 위젯에 표시할 서비스를 한 개부터 세 개까지 선택할 수 있습니다.

![모의 잔여량으로 그린 세 서비스 위젯](Orbit-preview.png)

위 이미지는 예시 데이터입니다. 백분율과 게이지의 검은 부분은 남은 한도를 나타냅니다. 예를 들어 25%를 사용했다면 위젯에는 75%가 표시됩니다.

### 게이지 선택

오른쪽 위 **표시 설정 → 잔여량 게이지**에서 **일반 막대** 또는 **바코드**를 고른 뒤 **적용**을 누르세요. 미리보기 두 개는 같은 잔여율을 보여 줍니다. 기본값은 바코드입니다.

선택한 모양은 앱 상세 화면과 이 기기의 모든 Orbit 위젯에 함께 적용되며, 재실행 후에도 유지됩니다. 모양만 바꿀 때는 저장된 잔여량을 다시 그립니다. **취소**를 누르면 기존 설정이 유지됩니다.

### 서비스 선택

1. 앱 오른쪽 위 **표시 설정 → 표시 항목**에서 원하는 서비스를 하나 이상 고르고 **적용**을 누릅니다. 기본값은 Codex와 Gemini입니다.
2. 선택한 서비스 카드에서 **로그인** 또는 **등록**을 누릅니다. Claude Code는 아래의 두 가지 등록 방식을 지원합니다.
3. **홈 화면에 위젯 추가**를 누르고 런처에서 확인합니다. 버튼이 보이지 않으면 홈 화면의 빈 곳을 길게 눌러 위젯 목록에서 Orbit을 선택합니다.

선택은 앱과 이 기기의 모든 Orbit 위젯에 함께 적용됩니다. 숨긴 서비스는 로그인과 저장값을 유지하며, 이후 갱신 대상과 위젯의 접근성 설명에서 빠집니다. 다시 표시하려면 **표시 설정**에서 선택하세요. 서비스가 하나면 숫자와 게이지가 커지고, 세 개일 때 위젯 폭이 좁으면 세로 세 줄로 바뀝니다.

### 계정과 한도 연결

| 서비스 | 등록 방법 | 업데이트 방식 |
| --- | --- | --- |
| Codex | 기본 브라우저에서 ChatGPT 계정으로 로그인하고 휴대폰의 로컬 콜백이 완료될 때까지 기다립니다. | 휴대폰의 Codex 앱 서버가 한도를 조회합니다. |
| Gemini | Antigravity에 사용하는 Google 계정으로 로그인하고 인증 코드를 Orbit 입력란에만 붙여 넣습니다. | 휴대폰의 Antigravity CLI가 Gemini Models 한도를 조회합니다. |
| Claude Code | **등록 → 직접 입력** 또는 **상태줄 파일 연결**을 선택합니다. | 직접 입력은 기록을 수정할 때, 파일은 새 한도 데이터가 들어온 뒤 갱신할 때 반영됩니다. |

Codex와 Gemini는 별도 PC나 중계 서버 없이 동작합니다. Antigravity에서 제공하는 다른 모델의 한도는 별도 Claude Code 계정의 한도와 구분합니다. 등록한 서비스를 삭제하려면 해당 카드의 **•••**에서 연결 또는 등록을 해제하세요.

#### Claude Code를 휴대폰에서 직접 등록

**표시 설정 → 표시 항목 → Claude Code → 적용 → 등록 → 직접 입력**으로 이동하세요. **Claude 사용량 열기**로 [공식 사용량 화면](https://claude.ai/settings/usage)을 열 수 있습니다. 브라우저에서 본인이 로그인하고, 현재 세션 또는 전체 모델 주간 한도의 **사용한 비율**과 **초기화까지 남은 시간**을 Orbit에 입력합니다. 한 구간만 입력해도 됩니다. 등록 후 기록을 수정할 때도 새로 저장한 구간만 남습니다.

화면은 잔여율을 보여 주며 남은 시간은 기기에서 계산합니다. 직접 입력한 사용률은 자동으로 바뀌지 않습니다. 시간이 지나면 해당 구간을 숨깁니다. 표시되는 값은 [Claude 구독의 세션 및 주간 한도](https://support.claude.com/en/articles/9797557-usage-limit-best-practices)입니다. API 비용, 토큰 수 또는 특정 모델만의 사용 기록과 다릅니다.

#### 선택 사항 · Claude Code 상태줄 파일 연결

Orbit은 [Anthropic의 인증 지침](https://code.claude.com/docs/en/legal-and-compliance)에 따라 외부 앱용 Claude.ai 구독 로그인을 제공하지 않습니다. 대신 [Claude Code 상태줄](https://code.claude.com/docs/en/statusline)의 `rate_limits`를 선택한 파일로 가져올 수 있습니다. 로그인 토큰, 쿠키 또는 인증 파일을 Orbit에 전달할 필요가 없습니다.

1. Claude Code가 실행되는 POSIX 환경에서 Python 3.9 이상을 준비합니다. 기존 설정을 보존하면서 Claude Code의 `settings.json`에 아래 항목을 병합합니다. 예시 경로는 실제 절대 경로로 바꾸세요. 출력 폴더는 쓰기 가능한 실제 디렉터리여야 합니다. 최초 파일은 스크립트가 생성합니다. 이미 상태줄 명령을 사용 중이면 기존 명령을 덮어쓰지 말고 같은 입력을 두 명령에 전달하는 방식으로 통합하세요.

```json
{
  "statusLine": {
    "type": "command",
    "command": "python3 /path/to/Orbit/android/claude_status.py /path/to/data/orbit-claude.json"
  }
}
```

2. 지원되는 세션에서 응답을 받아 한도 필드가 생기면 도구가 관측 시각과 5시간·주간 사용률, 초기화 시각만 기록합니다. 세션 ID, 작업 디렉터리, 대화 내용은 출력 파일에서 제외합니다. 한도 데이터가 없으면 마지막 파일을 유지합니다.
3. **등록 → 상태줄 파일 연결 → 파일 선택**에서 휴대폰이 읽을 수 있는 해당 JSON만 선택합니다. 기기가 다르면 사용자가 관리하는 파일 동기화가 필요합니다. Orbit에 별도의 전송 서버는 없습니다. 한 번 복사한 파일에는 이후 변경이 자동으로 들어오지 않습니다.
4. 위젯을 새로고침하면 같은 파일을 다시 읽습니다. 파일을 삭제하거나 교체해서 읽기 권한이 사라지면 다시 연결합니다. 파일 연결과 직접 입력은 서로 대체됩니다. 등록 해제 시 읽기 권한과 Orbit의 저장값만 지우고 원본 파일은 유지합니다.

### 표시와 갱신

- 주간 또는 5시간 라벨은 큰 숫자의 기준입니다. 구간이 두 개면 아래에 다른 구간의 잔여율도 표시합니다. 0%와 1% 사이는 `<1%`, 99%와 100% 사이는 `>99%`입니다. 실패를 0%로 표시하지 않습니다.
- 초기화까지 남은 시간은 ‘2일 3시간 뒤 초기화’, ‘1시간 20분 뒤 초기화’, ‘곧 초기화’처럼 표시합니다. 위젯 본문을 누르면 각 구간의 상세 시간을 볼 수 있습니다. 시간 표시만 바꿀 때는 네트워크를 사용하지 않으며 절전 중에는 바뀌는 시점이 늦어질 수 있습니다.
- 위젯이 있으면 선택한 자동 갱신 대상에 대해 약 15분마다 확인을 예약합니다. 새로고침 아이콘으로 직접 갱신할 수도 있습니다. 절전 및 데이터 절약 설정에 따라 지연될 수 있습니다. 직접 입력만 있으면 정기 조회를 예약하지 않습니다.
- 상단 기준 시각은 표시 중인 서비스의 기록 중 가장 오래된 시각입니다. 직접 입력, 조회 실패, 오래된 값이 섞이면 저장값임을 표시합니다. 파일을 다시 읽어도 원래 관측 시각을 유지합니다.
- Codex 로그인과 위젯에서 요청한 수동 갱신은 짧은 포그라운드 서비스를 사용합니다. 로그인 시간 초과가 발생하면 이전 인증 탭을 새로고침하지 말고 앱에서 다시 시도하세요.

### 저장 정보와 공개 범위

- 각 CLI는 앱 전용 백업 제외 폴더를 사용합니다. Codex 앱 서버 0.177.4는 `account/rateLimits/read`, Antigravity 1.5.30은 `agy usage --json`을 사용합니다. Codex의 이름 해석을 위해 실행 중에만 휴대폰 내부 임시 연결을 사용하며 TLS 내용을 해독하지 않습니다.
- 앱은 표시 설정, 등록 상태, 구간별 수치와 시간, 사용자가 연결한 문서의 URI를 앱 내부에 저장합니다. 홈 화면에서 잔여량을 볼 수 있고 별도로 만든 상태줄 파일에는 한도 정보가 있으니 공개하지 마세요.
- 이 프로젝트는 공급사의 공식 앱이 아닙니다. 인증 절차와 응답 형식이 바뀌면 업데이트가 필요할 수 있습니다. 저장소에는 APK, 공급사 실행 파일, 서명키, 계정 데이터 및 실기기 이미지를 넣지 않습니다.
- 기존 설치본을 업데이트하려면 앱 ID와 서명키가 같아야 합니다. 다른 앱 ID로 빌드한 사본은 별개 앱으로 설치됩니다. 앱을 지우면 해당 앱의 로그인 정보도 삭제됩니다.

### 소스에서 다시 빌드하기

소스에는 Java 코드, 리소스, 런타임 준비 스크립트, 모의 데이터 미리보기와 검사가 들어 있습니다. 계정 정보, 서명키, 두 실행 파일은 포함하지 않습니다. JDK 21, Android SDK 플랫폼 36, Build Tools 36.0.0, Python 3.9 이상, zip, unzip, Bash가 필요합니다. Android Studio의 로컬 개발 서명키가 있어야 하며 ANDROID_HOME을 지정할 수 있습니다. 공백이 있는 경로라면 공백이 없는 폴더에 압축을 푸세요.

    bash android/build.sh
    adb install -r build/Orbit.apk

최초 빌드 시 공식 배포처에서 정해진 두 버전을 받아 압축 파일과 실행 파일 해시를 모두 대조합니다. 이후에는 로컬 파일을 다시 검증합니다. 기존 설치본을 갱신하려면 최초 설치 때 사용한 개발 서명키가 필요합니다.

### 검사

상태줄 내보내기는 `python3 -B android/tests/test_claude_status.py`로 검사합니다. Android 기기 검사는 진행 중인 로그인과 앱을 중단할 수 있으므로 인증 중에는 실행하지 마세요. 연결 기기가 여러 대라면 먼저 대상 기기를 지정하세요.

- `quota`는 세 서비스의 모의 한도, 표시 대상, 비율, 만료와 남은 시간을 검사합니다.
- `status`는 연결과 표시 여부, 유효 구간 수, 위젯 수를 확인합니다. 구체적인 잔여량과 초기화 시각을 콘솔에 출력하지 않습니다.
- `render.py`는 고정된 시각과 모의 수치로만 23종의 이미지를 그립니다. 실제 화면이나 계정 기록을 수집하지 않습니다.
- 기본 `smoke`는 등록되지 않은 Codex와 Gemini의 로그인 안내까지 확인하고 사용자 입력 전 종료합니다.

```sh
bash android/build.sh tests
adb install -r build/OrbitChecks.apk
adb shell am instrument -w dev.orbitmeter.app.checks/dev.orbitmeter.app.Check
adb shell am instrument -w -e mode quota dev.orbitmeter.app.checks/dev.orbitmeter.app.Check
adb shell am instrument -w -e mode status dev.orbitmeter.app.checks/dev.orbitmeter.app.Check
python3 android/render.py
adb uninstall dev.orbitmeter.app.checks
```

### 참고 자료

- [Codex 앱 서버 계정 관리와 사용량 조회](https://developers.openai.com/codex/app-server/)
- [OpenAI의 0.177.4 배포본](https://github.com/openai/codex/releases/tag/rust-v0.177.4)
- [Antigravity CLI 사용량 출력](https://antigravity.google/docs/cli/commands/usage/)
- [Antigravity Android ARM64 배포 관련 변경 내역](https://antigravity.google/docs/changelog/?tab=cli)
- [Android 위젯 가변 크기 지원](https://developer.android.com/develop/ui/views/appwidgets/layouts)
- [Android 데이터 절약 모드](https://developer.android.com/develop/connectivity/network-ops/data-saver)
- [Android 단기 포그라운드 서비스](https://developer.android.com/develop/background-work/services/fgs/service-types#short-service)
- [Android 예약 갱신과 절전 시 동작](https://developer.android.com/develop/background-work/services/alarms)
- [Android 정기 작업](https://developer.android.com/reference/android/app/job/JobInfo.Builder#setPeriodic(long))
