<style>
@media print {
  .report-page { break-before: page; page-break-before: always; }
  body { font-family: "Malgun Gothic", "Noto Sans KR", sans-serif; font-size: 10.5pt; line-height: 1.55; color: #182334; word-break: keep-all; }
  h1 { font-size: 26pt; }
  h2 { font-size: 17pt; }
  h3 { font-size: 12pt; }
  h1, h2, h3 { break-after: avoid; }
  img { display: block; max-width: 100%; max-height: 146mm; object-fit: contain; border: 1px solid #dbe3ec; border-radius: 4px; }
  table { width: 100%; border-collapse: collapse; font-size: 9.5pt; margin: 8pt 0; }
  th, td { text-align: left; vertical-align: top; padding: 5pt 7pt; border-bottom: 1px solid #dbe3ec; overflow-wrap: anywhere; }
  th { background: #edf3fb; }
  th:first-child { min-width: 26pt; }
  table:has(th:nth-child(3)) th:first-child { width: 19%; }
  table:has(th:nth-child(3)) th:nth-child(2) { width: 37%; }
  blockquote { margin-left: 0; padding: 0 9pt; border-left: 3px solid #1758a8; }
  table, img, tr { break-inside: avoid; }
}
@page { size: A4; margin: 17mm 17mm 18mm; }
</style>

# CampusPet 결과보고서

**학교 일정과 출결을 한곳에서 확인하는 Windows 데스크톱 프로그램**

| 제출 정보 | 내용 |
|---|---|
| 과목 | `과목명 입력` |
| 학번 · 이름 | `학번 입력` · `이름 입력` |
| 제출일 | `제출일 입력` |
| **유튜브 시연 영상** | **[CampusPet 시연 영상 보기](https://www.youtube.com/watch?v=VIDEO_ID)** · 3분 이내 |

> 영상 업로드 후 위 링크의 예시 URL을 실제 유튜브 주소로 바꿉니다.

## 프로젝트 소개

과제 마감일을 보려면 e-Class를 엽니다. 수업에 몇 번 빠졌는지는 전자출결을 따로 열어 확인해야 합니다. 학교 계정으로 CampusPet에 로그인하면 과제·시험·강의·출결을 한 화면에서 확인할 수 있습니다. 데스크톱의 플로팅 펫을 누르면 캘린더가 바로 열립니다.

| 주요 기능 | 사용자가 할 수 있는 일 |
|---|---|
| 캘린더 | 과제·시험 날짜를 확인하고 개인 일정을 추가·수정·삭제합니다. |
| 출결 | 과목별 전자출결을 조회하고 예상 출결 점수와 F 기준까지 남은 결석 교시를 확인합니다. |
| 온라인 강의 | 강의 마감과 진도율을 확인하고 e-Class 플레이어를 엽니다. |
| 공지·과제 상세 | 과목과 마감 조건으로 목록을 좁혀 게시물 상세와 학교 원본을 확인합니다. |
| 플로팅 펫 | 펫을 누르면 캘린더가 열립니다. 드래그로 옮기거나 사진과 크기를 조절할 수 있습니다. |

**개발 환경** · Java 17 · Swing 및 FlatLaf · SQLite JDBC · Playwright Java · Maven

<div class="report-page"></div>

## 1. 실행과 학교 계정 연결

1. Windows에서 배포 ZIP 전체를 풉니다. Windows x64용 실행 폴더에는 Java 런타임이 들어 있습니다.
2. `실행본/CampusPet/CampusPet.exe`를 실행합니다. 학교 기록을 조회하려면 Microsoft Edge 또는 Chrome과 인터넷 연결이 필요합니다.
3. 학교 계정으로 로그인하면 캘린더가 열립니다. 저장된 기록이 있으면 먼저 표시하고 최신 학교 기록은 백그라운드에서 가져옵니다.

![CampusPet 로그인 화면. 번호 1은 학번과 비밀번호 입력란, 2는 로그인 버튼, 3은 로그인 상태 유지 체크박스.](images/01-login.png)

| 표시 | 사용 방법 |
|---|---|
| **①** | 학교 포털 학번과 비밀번호를 입력합니다. |
| **②** | **로그인**을 누릅니다. |
| **③** | 다음 실행 때 학교 연결을 복원하려면 **로그인 상태 유지**를 선택합니다. |

*그림 1. CampusPet의 Swing 화면을 캡처했습니다. 이후 화면의 과목명, 날짜, 점수, 게시물은 설명용 예시 데이터입니다. 빨간 테두리와 번호는 조작하거나 확인할 위치를 가리킵니다.*

<div class="report-page"></div>

## 2. 캘린더에서 과제와 시험 확인

![CampusPet 월간 캘린더. 번호 1은 날짜 칸, 2는 선택한 일정의 상세 버튼, 3은 일정 추가 버튼.](images/02-calendar.png)

| 표시 | 사용 방법 |
|---|---|
| **①** | 날짜를 선택하면 오른쪽에 그날 일정과 상태가 표시됩니다. **오늘**, 월 이동 버튼 또는 휠로 원하는 날짜를 찾습니다. |
| **②** | **상세**를 눌러 과제나 시험의 본문과 마감·제출 정보를 확인합니다. |
| **③** | **일정 추가**에서 과목, 종류, 날짜, 제목을 입력합니다. 개인 일정을 수정하거나 삭제하려면 상세 화면을 엽니다. |

앱이 실행 중일 때 데스크톱의 플로팅 펫을 누르면 캘린더가 열립니다. 사진이나 크기를 바꾸려면 펫을 마우스 오른쪽 버튼으로 클릭하거나 왼쪽 아래 계정 메뉴에서 **펫 설정**을 선택합니다.

<div class="report-page"></div>

## 3. 과목별 출결 확인

![CampusPet 출결 화면. 번호 1은 과목 선택 상자, 2는 F 기준까지 남은 교시, 3은 주차별 전자출결 표.](images/03-attendance.png)

| 표시 | 사용 방법 |
|---|---|
| **①** | 왼쪽 메뉴에서 **출결**을 열고 조회할 과목을 선택합니다. |
| **②** | 상단 요약에서 출결 배점, 예상 점수, 결석 교시와 **F 기준까지** 남은 교시를 확인합니다. |
| **③** | 주차별 표에서 날짜, 차시, 출석·지각·결석 상태를 확인합니다. |

앱은 총 수업 교시의 4분의 1을 올림해 기준 교시를 계산한 뒤 기록된 결석 교시를 뺍니다. 예시에서 총 45교시의 기준은 **12교시**입니다. 현재 결석이 **1교시**이므로 **11교시**가 남습니다. 점수 계산에 필요한 기준이 없으면 **확인 필요**로 표시합니다. 과목별 기준을 입력하려면 **출결 계산 기준**을, 학교 기록을 보려면 **전자출결 원본**을 누릅니다.

<div class="report-page"></div>

## 4. 온라인 강의 확인

![CampusPet 온라인 강의 목록. 번호 1은 남은 강의와 전체 필터, 2는 과목 필터, 3은 강의 제목, 4는 진도율.](images/04-videos.png)

| 표시 | 사용 방법 |
|---|---|
| **①** | **남은 강의** 또는 **전체**를 선택합니다. |
| **②** | 과목을 고르면 해당 과목의 강의만 표시됩니다. |
| **③** | 제목을 누르면 학교 e-Class 플레이어에서 영상이 열립니다. |
| **④** | 학습 마감과 진도율을 보고 먼저 볼 영상을 고릅니다. |

영상 시청 진도는 **온라인 강의**에서, 출결 인정 여부는 **출결** 화면에서 확인합니다.

<div class="report-page"></div>

## 5. 공지와 과제 상세 확인

![CampusPet 공지 화면. 번호 1은 마감 필터, 2는 과목 필터, 3은 상세를 여는 게시물 제목.](images/05-notices.png)

| 표시 | 사용 방법 |
|---|---|
| **①** | **이번 주 마감**, **마감 예정**, **전체** 중 원하는 범위를 선택합니다. 마감일 없는 일반 공지는 **전체**에서 확인합니다. |
| **②** | 과목을 선택해 해당 과목의 공지·과제·시험을 확인합니다. |
| **③** | 제목을 누르면 상세 창이 열립니다. 학교 게시물을 보려면 상세 창에서 **원본 열기**를 누릅니다. |

`SchoolBoards.readBoard()`가 목록을 읽습니다. 상세 화면에 저장된 본문이 있으면 먼저 표시합니다. 갱신이 필요할 때는 `SchoolBoards.readDetail()`로 본문을 가져옵니다. 과제 상세에서는 제출 시각과 상태를 확인합니다. 학교가 공개한 평가점수·의견·분포도 함께 표시됩니다.

<div class="report-page"></div>

## 6. 필수 요구사항 대응표

| 과제 요구사항 | CampusPet 구현 | 담당 클래스·메서드 |
|---|---|---|
| Swing GUI | 로그인, 대시보드, 월간 캘린더와 플로팅 펫을 Windows 앱에 구현했습니다. | `Dashboard.render()`, `CalendarPage.render()`, `PetWindow` 생성자 |
| 이벤트 처리 | 사이드바 버튼으로 화면을 바꿉니다. 달력에서 휠을 움직이면 월이 바뀌고 펫을 클릭하면 캘린더가 열립니다. | `Dashboard.navigate()`, `CalendarPage.moveByWheel()`, `PetWindow.mouseActions()`, `CampusPet.openCalendarFromPet()` |
| 스레드 사용 | 학교 조회와 DB 쓰기를 서로 다른 단일 작업 스레드에 맡깁니다. 작업 결과는 Swing 이벤트 디스패치 스레드에서 화면에 반영합니다. | `CampusPet.fetchAndSave()`, `CampusPet.worker()`의 `doInBackground()`·`done()` |
| DB 연동 | SQLite에서 과목과 학사 기록을 갱신하고 개인 일정, 출결 계산 기준, 펫 설정을 저장합니다. | `AcademicStore.connect()`, `importSchool()`, `savePersonalSchedule()`, `saveAttendanceRules()`, `setPetSize()` |
| 실행 가능한 PC 프로그램 | Windows 실행 폴더의 압축을 풀고 EXE를 실행합니다. | `CampusPet.main()`, `package-windows.ps1` |

### 스레드 처리 흐름

**화면 이벤트 → 학교 조회 스레드 → DB 작업 스레드 → Swing 화면 갱신**

`fetchAndSave()`가 조회 결과를 DB 작업 스레드에 넘깁니다. 결과를 저장한 뒤 `SwingWorker.done()`에서 화면을 갱신합니다. 개인 일정은 DB 큐에 직접 저장을 요청해 학교 응답을 기다리는 중에도 처리할 수 있습니다.

### 주요 데이터

| SQLite 테이블 | 담는 내용 |
|---|---|
| `course`, `item` | 과목과 과제·시험·강의·공지, 개인 일정 |
| `electronic_attendance`, `electronic_lesson` | 과목별 전자출결 집계와 주차·차시 단위 기록 |
| `attendance_rules`, `preferences` | 사용자가 입력한 출결 계산 기준과 펫 설정 |

학교 기록을 갱신할 때 `AcademicStore.importSchool()`에서 트랜잭션으로 반영합니다. 학교 연결을 유지할 때 쓰는 브라우저 세션은 Windows DPAPI로 암호화해 DB 옆 파일에 저장합니다.

<div class="report-page"></div>

## 7. 어려웠던 점과 해결 과정

### 조회 중에도 화면과 저장 기능을 사용할 수 있게 하기

학교 사이트에서 응답이 늦어지면 뒤에 요청한 작업도 기다려야 했습니다. 학교 조회와 로컬 DB 쓰기를 별도 큐로 분리하고 조회 결과를 저장한 뒤 Swing 화면에 반영하도록 했습니다. 공지 본문은 항목을 열 때 가져옵니다. 출결은 선택한 과목만 조회합니다.

### 학교 서버 오류와 세션 만료 구분하기

초기에는 일정 시간 안에 e-Class 로그인 완료 표시가 나오지 않으면 앱이 저장된 연결을 지웠습니다. 테스트에서는 서버가 HTTP 503을 반환했을 때도 같은 문제가 일어났습니다. `SchoolBrowser.openClassHome()`에서 학교의 공식 로그인 화면과 입력 양식을 확인한 경우에만 재로그인으로 분류하도록 바꿨습니다. 서버 오류, 응답 지연, 요청 제한이 발생해도 저장된 로그인 정보를 보존합니다. **로그인 상태 유지**를 선택했다면 앱을 종료할 때 마지막으로 확인된 세션을 저장합니다.

### 학교에 게시된 일정과 개인 일정 함께 관리하기

학교 목록을 다시 가져올 때 모든 항목을 일괄 교체하면 개인 일정이나 일시적으로 조회할 수 없는 게시판의 목록까지 지워질 수 있습니다. `AcademicStore.importSchool()`에서 조회가 끝난 게시판만 정리하도록 했습니다. 개인 일정은 별도 규칙으로 관리합니다. `ExamNotice.find()`로 시험 메뉴 외에 과목 공지에 적힌 시험 일정도 읽어 캘린더에 표시합니다.

### 검증과 AI 활용

최근 배포 빌드에서 자동 테스트 36개가 통과했습니다. 공지 날짜 해석, 출결 계산, 계정별 기록 분리, 개인 일정 보존, 로그인 오류 분류를 테스트했습니다. Windows 실행본을 압축 해제해 시작과 종료를 확인했습니다. 학교 기록 조회 흐름과 서버 오류 시 저장된 연결이 유지되는지도 검증했습니다.

AI는 기능과 화면 구성안을 비교하는 데 활용했습니다. 학교 조회 지연과 로그인 오류를 재현할 조건을 찾고 테스트 사례를 정리할 때도 활용했습니다.

### 참고 자료

- 학교 로그인과 과목별 강의·과제·공지 화면 흐름. [한국공학대학교 e-Class 학생 매뉴얼](https://eclass.tukorea.ac.kr/ilos/manual/student_ko.pdf)
- Swing UI 스레드와 백그라운드 작업 정의. [Oracle Java 17 SwingWorker](https://docs.oracle.com/en/java/javase/17/docs/api/java.desktop/javax/swing/SwingWorker.html)
- Java에서 SQLite에 연결하는 JDBC 드라이버. [Xerial SQLite JDBC](https://github.com/xerial/sqlite-jdbc)
- Microsoft Edge와 Chrome을 여는 브라우저 채널. [Playwright Java 브라우저 문서](https://playwright.dev/java/docs/browsers)
- 버튼, 표, 포커스 표시를 위한 Swing 테마. [FormDev FlatLaf](https://www.formdev.com/flatlaf/)
- 저장된 브라우저 세션 암호화에 사용한 Windows API. [Microsoft CryptProtectData](https://learn.microsoft.com/en-us/windows/win32/api/dpapi/nf-dpapi-cryptprotectdata)

<!-- HUMANIZE-SUMMARY
본문 글자 수 6384 → 6505, 변경률 약 7% (본문 기준, 인쇄용 CSS 제외)
C-11 연결어미 뒤 쉼표 11 → 0, C-2 검증 문단의 연속 불릿 1블록 → 0블록, A-15 기계적 주어 1 → 0, 문체 통일은 사용자 요청에 따라 적용
자체검증 6/6. 사실·고유명사·수치·인용·내용 앵커 보존, 변경률, 리포트 장르, 요청한 문체, S1 잔존 여부, 인공 표현 자제 확인.
B 등급. S1 잔존 0, 원문을 보수적으로 다듬어 변경률은 10% 미만. 문장 단위 검토 및 자동 보호 구간 대조.
데스크톱의 플로팅 펫을 누르면 캘린더에 바로 접근할 수 있다 → 데스크톱의 플로팅 펫을 누르면 캘린더가 바로 열립니다.
펫 클릭은 캘린더를 연다 → 펫을 클릭하면 캘린더가 열립니다.
학교 사이트 응답 시간이 길어지면 뒤에 요청한 작업까지 지연될 수 있었다 → 학교 사이트에서 응답이 늦어지면 뒤에 요청한 작업도 기다려야 했습니다.
-->
