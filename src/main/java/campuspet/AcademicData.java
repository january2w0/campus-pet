package campuspet;

import java.math.BigDecimal;
import java.net.URI;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

final class AcademicData {
    static final ZoneId SCHOOL_ZONE = ZoneId.of("Asia/Seoul");
    static final URI PORTAL = URI.create("https://portal.tukorea.ac.kr/");
    static final URI ECLASS = URI.create("https://eclass.tukorea.ac.kr/");

    enum Kind {
        ASSIGNMENT("과제"), EXAM("시험"), VIDEO("온라인 강의"), NOTICE("공지");

        final String label;

        Kind(String label) { this.label = label; }

        @Override
        public String toString() { return label; }
    }

    enum State {
        UNKNOWN("확인 필요"), NOT_SUBMITTED("미제출"), SUBMITTED("제출 완료"),
        NOT_WATCHED("미시청"), WATCHING("시청 중"), WATCHED("시청 완료");

        final String label;

        State(String label) { this.label = label; }

        @Override
        public String toString() { return label; }
    }

    enum Mark {
        PRESENT("출석"), LATE("지각"), EARLY("조퇴"), EXCUSED("출석 인정"),
        ABSENT("결석"), PENDING("확인 필요");

        final String label;

        Mark(String label) { this.label = label; }

        @Override
        public String toString() { return label; }
    }

    record Course(String id, String name, Integer totalPeriods, BigDecimal points,
                  BigDecimal absenceDeduction, BigDecimal lateDeduction,
                  BigDecimal earlyDeduction, String syllabusUrl) {
        @Override
        public String toString() { return name; }
    }

    record Attendance(String id, String courseId, LocalDate date, int period, Mark mark) {}

    record Item(String id, String courseId, Kind kind, String title, LocalDateTime due,
                State state, LocalDateTime submittedAt, Integer progress, String detail,
                String url, LocalDateTime updatedAt) {
        State displayState() {
            return kind == Kind.ASSIGNMENT && submittedAt != null ? State.SUBMITTED : state;
        }

        boolean needsAction() {
            return switch (kind) {
                case ASSIGNMENT -> displayState() != State.SUBMITTED;
                case EXAM -> true;
                case VIDEO -> state != State.WATCHED;
                case NOTICE -> false;
            };
        }

        boolean hasUpdatedContent(Item previous) {
            return !title.equals(previous.title) || !java.util.Objects.equals(due, previous.due)
                    || !detail.equals(previous.detail);
        }
    }

    record Revision(String itemId, LocalDateTime changedAt, String previousTitle, String previousDetail,
                    LocalDateTime previousDue) {}

    record AttendanceSummary(int absences, int late, int early, Integer untilF, BigDecimal score) {}

    record AttendanceTotals(int present, int late, int early, int absent) {}

    static AttendanceSummary summarize(Course course, List<Attendance> marks) {
        int absences = count(marks, Mark.ABSENT);
        int late = count(marks, Mark.LATE);
        int early = count(marks, Mark.EARLY);
        if (marks.isEmpty() || marks.stream().anyMatch(mark -> mark.mark() == Mark.PENDING)) {
            return new AttendanceSummary(absences, late, early, null, null);
        }
        return summarize(course, new AttendanceTotals(count(marks, Mark.PRESENT), late, early, absences));
    }

    static AttendanceSummary summarize(Course course, AttendanceTotals totals) {
        int absences = totals.absent();
        Integer untilF = course.totalPeriods() == null ? null
                : Math.max(0, ((course.totalPeriods() - 1) / 4 + 1) - absences);
        boolean hasMarks = totals.present() + totals.absent() + totals.late() + totals.early() != 0;
        BigDecimal score = hasMarks ? course.points() : null;
        score = deduct(score, course.absenceDeduction(), absences);
        score = deduct(score, course.lateDeduction(), totals.late());
        score = deduct(score, course.earlyDeduction(), totals.early());
        if (score != null) score = score.max(BigDecimal.ZERO);
        return new AttendanceSummary(absences, totals.late(), totals.early(), untilF, score);
    }

    private static int count(List<Attendance> marks, Mark state) {
        return (int) marks.stream().filter(mark -> mark.mark() == state).count();
    }

    private static BigDecimal deduct(BigDecimal score, BigDecimal deduction, int count) {
        if (score == null || count == 0) return score;
        return deduction == null ? null : score.subtract(deduction.multiply(BigDecimal.valueOf(count)));
    }

    static LocalDate today() { return LocalDate.now(SCHOOL_ZONE); }

    static String weekday(LocalDate day) { return "월화수목금토일".substring(day.getDayOfWeek().getValue() - 1, day.getDayOfWeek().getValue()); }

    static LocalDateTime now() { return LocalDateTime.now(SCHOOL_ZONE); }

    private AcademicData() {}
}
