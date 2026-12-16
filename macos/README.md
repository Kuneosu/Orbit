# Orbit for Mac 1.0.2

메뉴 막대의 궤도 아이콘을 **왼쪽 클릭**하면 서비스별 잔여량과 초기화까지 남은 시간이 표시됩니다. 아이콘을 다시 누르거나 Esc를 누르면 닫힙니다. **오른쪽 클릭** 또는 **Control + 클릭**으로 새로고침, 조회 기준 시각, 설정, 종료 메뉴를 엽니다. 검은색 게이지가 남은 비율입니다. 남은 한도가 15% 이하인 구간이 하나라도 있으면 궤도가 느낌표 아이콘으로 바뀝니다.

## 빌드와 실행

macOS 13 이상, Swift 6.2 이상과 macOS SDK, Xcode 명령줄 도구가 필요합니다. 저장소 루트에서 실행하세요.

~~~sh
cd macos
swift test
./build.sh
open build/Orbit.app
~~~

빌드 스크립트는 현재 Mac의 아키텍처용 앱을 만들고 로컬 서명과 검증을 수행합니다. 다른 Mac에 배포하기 위한 Developer ID 서명이나 공증은 포함하지 않습니다. 계속 사용하려면 실행 중인 Orbit을 종료한 뒤 Finder에서 `build/Orbit.app`을 응용 프로그램 폴더로 옮겨 실행하세요. Dock에 별도 창을 두지 않습니다.

## 서비스 연결

- **Codex**는 이 Mac의 로그인 세션을 이용해 [Codex 앱 서버](https://developers.openai.com/codex/app-server/)의 `account/rateLimits/read`를 호출합니다. 먼저 Codex CLI에서 `codex login`을 완료하세요. 계정에 따라 주간 한도만 제공될 수 있습니다. 앱은 Codex.app, ChatGPT.app에 포함된 CLI와 일반 설치 경로를 찾습니다.
- **Gemini**는 [Antigravity CLI](https://antigravity.google/docs/cli/commands/usage/)에서 `agy login --status`를 확인한 뒤 `agy usage --json`의 Gemini 그룹만 읽습니다. 최초 로그인에는 터미널에서 `agy login`을 사용합니다.
- **Claude Code**는 설정에서 표시를 켜고 **등록**을 누릅니다. [사용량 화면](https://claude.ai/settings/usage)의 **사용한** 비율과 초기화까지 남은 시간·분을 직접 입력하거나, [Claude Code 상태줄](https://code.claude.com/docs/en/statusline)의 한도만 추린 JSON을 연결할 수 있습니다. 5시간과 주간 중 한 구간만 입력해도 됩니다. 주간은 일수를 시간으로 환산해 최대 168시간까지 입력하세요. 직접 입력한 수치는 다음에 입력할 때까지 고정되며, 초기화된 구간은 자동으로 사라집니다.

Finder에서 실행한 앱은 터미널의 셸 설정을 읽지 않을 수 있습니다. CLI 탐색 경로에는 `~/.local/bin`, `/opt/homebrew/bin`, `/usr/local/bin` 및 앱 환경의 절대 PATH가 포함됩니다. CLI가 없다는 메시지가 뜨면 실행 파일의 설치 위치를 확인하세요.

### Claude Code 파일 연결

1. [한도 내보내기 도구](../android/claude_status.py)를 Python 3.9 이상으로 실행할 수 있도록 준비합니다. 기존 Claude Code 설정은 유지하고, [상태줄 설정 예시](../README.md#선택-사항--claude-code-상태줄-파일-연결)의 두 경로를 이 Mac의 실제 절대 경로로 바꿉니다. 상태줄 명령을 이미 사용한다면 기존 명령에 같은 입력을 전달하도록 통합해야 합니다.
2. 한도가 제공되는 Claude Code 세션에서 응답을 받아 `orbit-claude.json`이 생성되면 Orbit의 **Claude Code 등록 → JSON 파일 선택**에서 엽니다. 인증 파일이나 상태줄 입력 전체를 선택하지 마세요. 읽을 수 있는 파일은 최대 4,096바이트의 일반 JSON 파일입니다.
3. 새로고침할 때 같은 위치를 읽으며 파일이 기록한 기준 시각을 유지합니다. 직접 입력으로 바꾸거나 **등록 해제**를 누르면 파일 연결이 해제됩니다. 원본 파일은 남습니다.

## 설정과 갱신

- 기본값은 Codex와 Gemini, 바코드입니다. 아이콘을 우클릭하고 **설정…** 창에서 **표시 항목**을 하나 이상 선택하고 **일반 막대** 또는 **바코드**를 누르면 즉시 저장됩니다. 숨긴 서비스는 자동 조회와 경고에서 제외합니다.
- 앱 시작 시와 약 15분마다 조회합니다. 잔여량을 열거나 잠자기에서 깨어날 때는 지난 조회 시도에서 5분이 지났으면 갱신합니다. 약 1분마다 남은 시간을 계산하고, 구간이 만료되면 새 한도를 요청합니다. 절전 상태에서는 지연될 수 있습니다. 아이콘을 우클릭한 뒤 **새로고침**을 누르면 직접 조회할 수 있습니다.
- 우클릭 메뉴의 기준 시각은 표시 중인 기록 중 가장 오래된 시각입니다. 조회에 실패하면 유효한 이전 값과 오류를 함께 표시합니다. 로그인 필요 또는 전체 만료 응답은 이전 잔여량을 지웁니다. [잔여량과 시간 표시 규칙](../shared/specs/quotas.md)은 Android와 같습니다.
- **Mac 로그인 시 자동 실행**은 기본으로 꺼져 있습니다. 앱을 고정된 위치로 옮긴 후 설정에서 켜고 macOS가 허용을 요청하면 시스템 설정에서 확인합니다. 아이콘을 우클릭한 뒤 **Orbit 종료**를 선택합니다.

## 로컬 데이터

각 CLI가 기존 계정으로 서비스에 연결합니다. Orbit은 별도 계정 서버나 휴대폰을 거치지 않습니다. 이 Mac의 앱 설정에는 표시 항목과 게이지 모양, 서비스별 한도·기준 시각·초기화 시각, 직접 선택한 Claude 파일의 경로만 보관합니다. CLI의 인증 파일을 직접 읽거나 응답 원문, 계정 이름, 로그인 토큰을 저장하지 않습니다.

## 구현과 검증

[NSStatusItem](https://developer.apple.com/documentation/appkit/nsstatusitem)과 [NSPanel](https://developer.apple.com/documentation/appkit/nspanel)로 SwiftUI 콘텐츠에 맞춰 창 크기를 조절하고 자동 실행에는 [SMAppService](https://developer.apple.com/documentation/servicemanagement/smappservice)를 사용합니다. SwiftPM 테스트는 모의 CLI, 임시 파일 및 분리된 테스트 설정을 사용합니다. 실제 계정 조회나 자동 실행 등록은 테스트에서 수행하지 않습니다.
