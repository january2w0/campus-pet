package campuspet;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;

import static campuspet.AcademicData.*;

final class LiveSchoolCheck {
    public static void main(String[] arguments) throws Exception {
        var console = System.console();
        if (console == null) throw new IllegalStateException("대화형 콘솔에서 실행해 주세요.");
        char[] accountEntry = console.readPassword("학생 계정: ");
        if (accountEntry == null) return;
        String account = new String(accountEntry);
        Arrays.fill(accountEntry, '\0');
        char[] password = console.readPassword("비밀번호: ");
        if (account == null || password == null) return;
        try {
            String owner = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(account.strip().getBytes(StandardCharsets.UTF_8)));
            var store = new AcademicStore(Path.of(System.getenv("LOCALAPPDATA"), "CampusPet", "campus.db"));
            store.verifyOwner(owner);
            var records = SchoolSync.read(account.strip(), password, null, System.out::println);
            String summary = "e-Class " + records.courses().size() + "과목 · " + records.items().size() + "개 갱신"
                    + " · 전자출결 " + records.electronicAttendance().size() + "과목";
            store.importSchool(records, owner, summary);
            var result = store.read();
            System.out.println(summary);
            System.out.printf("출결 배점 %d과목 · e-Class 출석 %d과목%n",
                    result.courses().stream().filter(course -> course.points() != null).count(), result.online().size());
            System.out.printf("F 기준 계산 가능 %d과목%n", result.courses().stream().filter(course ->
                    result.electronic().containsKey(course.id()) && course.totalPeriods() != null).count());
            for (Kind kind : Kind.values()) {
                System.out.printf("%s %d건%n", kind.label, result.items().stream().filter(item -> item.kind() == kind).count());
            }
            System.out.printf("제출 완료 %d건 · 시청 진도 %d건 · 마감 입력 %d건%n",
                    result.items().stream().filter(item -> item.displayState() == State.SUBMITTED).count(),
                    result.items().stream().filter(item -> item.progress() != null).count(),
                    result.items().stream().filter(item -> item.due() != null).count());
            if (!records.warnings().isEmpty()) System.out.println("일부 화면 확인 필요: " + records.warnings().size() + "건");
        } finally {
            Arrays.fill(password, '\0');
        }
    }
}
