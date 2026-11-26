# 캠퍼스 펫 제품 요구사항

한국공학대학교 학생이 PC에서 수강 과목의 출결과 e-Class 일정을 확인하는 Windows용 Swing 프로그램이다. 화면에 떠 있는 캐릭터를 눌러 캘린더와 지금 필요한 정보를 바로 연다. 과제의 기술·제출 요건은 [requirement.md](requirement.md)를 따른다.

## 기능 요구사항

| 항목 | 동작 |
| --- | --- |
| 학교 계정 | 앱의 학교 연결에서 공식 포털 인증으로 이동한다. 본인 수강 과목의 전자출결과 e-Class 정보를 가져오며, 앱 데이터베이스에 학교 비밀번호를 저장하지 않는다. |
| 출결 | 이번 학기 과목별 출석·지각·조퇴·결석 등을 표시한다. 강의계획서의 출결 배점과 확인된 감점 규칙을 적용해 현재 출결 예상 점수를 계산하고, F 기준까지 남은 결석 교시를 보여준다. 원본 규칙이나 학기 총 수업 교시가 확인되지 않으면 해당 계산을 보류한다. |
| 캘린더 | 월간 화면에 과목별 과제와 시험 일정을 표시한다. 날짜를 선택하면 마감 시각, 제출 상태, 원본 링크를 확인한다. |
| 온라인 강의 | 과목별 미시청·시청 중 차시와 학습 인정 마감, 확인 가능한 진도율을 표시한다. 항목을 누르면 e-Class 강의 화면을 연다. |
| 과제 제출 확인 | 과제 마감과 제출 여부를 별도로 표시한다. 마감 전이라도 상세 화면에 제출일시나 명시적인 제출 기록이 있으면 `제출 완료`로 표시한다. 근거가 확인되지 않으면 `확인 필요`로 두고 직접 확인할 수 있게 한다. |
| 공지와 변경 | 시험·과제 공지를 쉽게 읽고 원본을 연다. 다시 가져올 때 같은 항목의 마감이나 공지 내용이 바뀌면 최신 내용으로 갱신하고 변경을 표시한다. |
| 플로팅 펫 | 기본 캐릭터 또는 투명 배경을 살린 PNG 등 사용자 이미지를 표시한다. 드래그로 옮기고, 펫 설정에서 표시 크기를 48~240px로 조절한다. 클릭하면 캘린더 창을 표시하고, 다음 실행 때 사진·크기·위치를 복원한다. |
| PC 실행 | Java 17, Swing과 로컬 SQLite로 구성한다. 데이터 읽기·쓰기와 가져오기는 작업 스레드에서 실행한다. |

## 출결 계산과 자료 연결

- 학교 전자출결 조회에서 확인한 교시 단위를 사용한다. 학교가 공개한 기준에 따라 총 수업시간의 1/4 이상 결석하는 지점을 표시한다. 예를 들어 총 45교시라면 12교시부터 기준에 해당한다. 지각·조퇴의 결석 환산과 출결 점수 감점은 확인한 과목별 규칙을 적용한다.
- `시청 완료`와 `전자출결 반영`을 독립된 상태로 다룬다. 제출 상세와 출결 반영일에 대한 원본 확인 경로를 제공한다.
- 학교 로그인은 공식 포털 인증 화면을 사용한다. 인증한 학생에게 제공되는 e-Class 정규 과목, 강의계획서, 출석 요약, 온라인 강의·과제·시험·공지 데이터를 가져온다.
- 로그인한 동안 앱에서 갱신할 수 있고, 실행 중에는 20분마다 갱신한다. 비밀번호와 브라우저 세션은 로컬 DB에 기록하지 않는다.
- 학교 전자출결 웹에서 과목별 출석·지각·조퇴·결석 합계를 불러온다. 과목 코드와 분반으로 e-Class와 연결하고, e-Class 온라인 출석 기록은 별도로 표시한다. 전자출결을 가져올 수 없을 때는 저장된 기록을 표시한다.
- 총 수업 교시를 직접 확인할 수 있으면 그 값을 사용한다. 강의계획서에 연속된 주차가 표시되고 전자출결에 주당 교시가 표시된 과목은 계획표 기준 총 교시를 계산한다. 출결 감점 기준은 확인한 값을 입력할 수 있다.

## 화면 설계와 공개 자료

- 캐릭터를 누르면 월간 캘린더가 열린다. 상단에서 이달 과제·시험과 남은 강의 수를 확인하고, 오른쪽에서 선택한 날짜의 일정을 본다. 왼쪽에서 출결·온라인 강의·공지로 이동한다.
- 한국공학대의 TU Blue `#1758A8`를 주요 버튼과 선택 상태에 사용한다. 출결과 마감 상태는 글자와 색을 함께 사용해 구별한다. 펫에는 오늘 확인할 마감 건수를 표시한다. [한국공학대학교 심벌과 색상](https://homepage.tukorea.ac.kr/tukorea/8199/subview.do)
- 사이드바에서 학사 메뉴와 앱 설정의 위치를 구분하고, 월별 요약을 한 줄에 모았다. [Notion 사이드바](https://www.notion.com/help/navigate-with-the-sidebar) · [OpenAI 사용량 대시보드](https://help.openai.com/en/articles/10478918-reviewing-api-usage-and-costs) · [Neon 콘솔 예시](https://neon.com/blog/slop-fork-neon)
- 표 안에서 행 선택, 진도 막대, 상태 표시를 한 규칙으로 적용한다. 표의 상단에 필터·상세 보기·추가를 배치해 선택한 행을 바로 다룰 수 있다. [Supabase Table Editor](https://supabase.com/blog/how-design-works-at-supabase) · [Vercel Geist 데이터 표](https://vercel.com/geist/table)
- Windows 창의 제목 표시 영역에 앱 이름, 학교 연결, 창 제어 버튼을 배치한다. 앱 전체에서 Pretendard와 공통 버튼 크기, 포커스 링을 사용한다. [FlatLaf 창 꾸미기](https://www.formdev.com/flatlaf/window-decorations/) · [Pretendard와 OFL 라이선스](https://github.com/orioncactus/pretendard/tree/v1.3.9)
- 공지와 강의 표는 제목을 첫 열에 표시하고 과목·종류·상태를 이어서 보여준다. 상세 화면은 종류와 상태, 제목, 과목·마감 등 요약, 본문 순으로 배치한다. 변경 기록이 있으면 별도 탭에서 확인한다.
- [MigLayout](https://www.miglayout.com/)과 [JGoodies FormLayout](https://www.jgoodies.com/freeware/libraries/forms)은 Swing 폼 배치를 위한 공개 자료다. 초기 화면에는 표준 Swing 레이아웃으로 필요한 구성이 가능하다.
- [Java의 투명 창 문서](https://docs.oracle.com/en/java/javase/17/docs/api/java.desktop/java/awt/Window.html)와 [SQLite JDBC](https://github.com/xerial/sqlite-jdbc)를 구현에 사용한다.

### 정렬 기준

2026-11-26 디자인 개편에서 정한 Swing 논리 픽셀 기준이다.

| 영역 | 정렬선 |
| --- | --- |
| 상단바 | 높이 48px. 앱 이름, 학교 연결과 Windows 창 제어를 한 가로선에 배치 |
| 사이드바 | 너비 200px, 메뉴 행 높이 36px. 아이콘과 레이블은 위아래 메뉴에서 같은 위치 사용 |
| 페이지 | 제목·본문·상태 표시줄에 좌우 28px 여백 적용 |
| 패널과 툴바 | 요약 지표와 달력 패널의 내부 여백 16px. 버튼 최소 높이 34px와 공통 포커스 표시 적용 |
| 데이터 표 | 머리글과 데이터 행은 각 열 왼쪽에서 16px. 행 높이 42px, 마감일 열 너비 156px, 진도 수치와 막대는 고정 폭 |
| 팝업 | 제목과 본문, 버튼 영역을 24px 안쪽에서 시작한다. 상세 본문을 스크롤해도 하단 작업 버튼은 고정한다. 입력 오류는 폼 아래에서 바로 확인한다 |

## 학교 자료

- [한국공학대 e-Class 학생 매뉴얼](https://eclass.tukorea.ac.kr/ilos/manual/student_ko.pdf)
- [한국공학대 2026 요람 전자출결 조회 안내](https://tukorea.ac.kr/sites/contract/contents/files/2026_contract.pdf)
- [한국공학대 학사운영팀 전자출결 및 F 기준 안내](https://www.tukorea.ac.kr/bbs/tukorea/107/133805/artclView.do)
- [e-Class 온라인 강의 전자출결 반영 안내](https://eclass.tukorea.ac.kr/ilos/community/notice_view_form.acl?ARTL_NUM=3147913)

## 프로젝트 실행

Windows 실행본은 `target/windows/CampusPet/CampusPet.exe`다. JDK 17의 `jpackage`가 설치된 환경에서 `.\package-windows.ps1`을 실행하면 이 경로의 실행본이 갱신된다. 실행 중이면 먼저 `앱 종료`를 선택한다. 실행본에는 Java 런타임과 앱 라이브러리가 들어 있고, 학사 기록과 펫 설정은 `%LOCALAPPDATA%\CampusPet\campus.db`에 저장된다. 학교 기록을 가져올 때는 PC에 설치된 Microsoft Edge 또는 Chrome을 사용한다.

소스에서 실행할 때는 Windows에서 JDK 17을 사용한다. 작업 폴더에서 `mvnw.cmd package`로 빌드하고, `java -jar target/campus-pet.jar`로 실행한다. 앱의 `학교 연결`에서 기록을 불러온다. 기록을 한 번 가져오면 다음 시작에서는 화면 구석의 캐릭터를 눌러 캘린더를 연다.

초기 동기화에서 확인하는 범위는 현재 학기 정규 과목의 기본 주차 강의와 과제·시험·공지 목록의 첫 페이지다. 시험 일정은 e-Class 시험 목록의 날짜를 사용한다. 공지에만 있는 일정은 원문에서 확인하거나 캘린더에 직접 추가한다.

`src/main/java`에는 Swing 화면, 학사 모델, SQLite 저장소와 학교 연동이 있다. `src/main/java/campuspet/school`은 학교 브라우저와 인증 흐름을 담당하고, `src/test/java`는 계산·파싱·저장 검증을 담당한다. [Playwright Java](https://playwright.dev/java/docs/browsers)는 가져오는 동안 PC에 설치된 브라우저를 사용한다.
