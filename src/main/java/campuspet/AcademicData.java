package campuspet;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.DayOfWeek;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAdjusters;

final class AcademicData {
    static final ZoneId SCHOOL_ZONE = ZoneId.of("Asia/Seoul");
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    enum Kind {
        ASSIGNMENT("과제"), EXAM("시험"), VIDEO("온라인 강의"), NOTICE("공지");

        final String label;

        Kind(String label) { this.label = label; }

        @Override
        public String toString() { return label; }
    }

    enum DeadlineScope {
        THIS_WEEK("이번 주 마감"), UPCOMING("마감 예정"), ALL("전체");

        final String label;

        DeadlineScope(String label) { this.label = label; }

        boolean includes(Item item, LocalDateTime current) {
            if (this == ALL) return true;
            LocalDateTime due = item.due();
            if (due == null || due.isBefore(current)) return false;
            return this == UPCOMING || due.isBefore(current.toLocalDate()
                    .with(TemporalAdjusters.next(DayOfWeek.MONDAY)).atStartOfDay());
        }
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
        Course withAttendanceRules(AttendanceRules rules) {
            if (rules == null) return this;
            return new Course(id, name, fallback(rules.totalPeriods(), totalPeriods), fallback(rules.points(), points),
                    fallback(rules.absenceDeduction(), absenceDeduction), fallback(rules.lateDeduction(), lateDeduction),
                    fallback(rules.earlyDeduction(), earlyDeduction), syllabusUrl);
        }

        @Override
        public String toString() { return name; }
    }

    private static <T> T fallback(T override, T original) { return override == null ? original : override; }

    record AttendanceRules(Integer totalPeriods, BigDecimal points, BigDecimal absenceDeduction,
                           BigDecimal lateDeduction, BigDecimal earlyDeduction) {}

    record ExamInfo(LocalDateTime startsAt, String scoreRelease) {}

    record Item(String id, String courseId, Kind kind, String title, LocalDateTime due,
                State state, LocalDateTime submittedAt, Integer progress, String detail,
                String url, LocalDateTime updatedAt, AssignmentStats statistics, PostBody formattedBody,
                LocalDateTime postedAt, ExamInfo exam, ExamNotice noticeExam) {
        Item(String id, String courseId, Kind kind, String title, LocalDateTime due, State state, LocalDateTime submittedAt,
             Integer progress, String detail, String url, LocalDateTime updatedAt, AssignmentStats statistics, PostBody formattedBody,
             LocalDateTime postedAt, ExamInfo exam) {
            this(id, courseId, kind, title, due, state, submittedAt, progress, detail, url, updatedAt, statistics,
                    formattedBody, postedAt, exam, null);
        }

        LocalDate calendarDay() {
            if (noticeExam != null) return noticeExam.day();
            return due != null && (kind == Kind.ASSIGNMENT || kind == Kind.EXAM) ? due.toLocalDate() : null;
        }
        Item(String id, String courseId, Kind kind, String title, LocalDateTime due, State state, LocalDateTime submittedAt,
             Integer progress, String detail, String url, LocalDateTime updatedAt, AssignmentStats statistics, PostBody formattedBody,
             LocalDateTime postedAt) {
            this(id, courseId, kind, title, due, state, submittedAt, progress, detail, url, updatedAt, statistics, formattedBody,
                    postedAt, null);
        }

        Item(String id, String courseId, Kind kind, String title, LocalDateTime due, State state, LocalDateTime submittedAt,
             Integer progress, String detail, String url, LocalDateTime updatedAt, AssignmentStats statistics, PostBody formattedBody) {
            this(id, courseId, kind, title, due, state, submittedAt, progress, detail, url, updatedAt, statistics, formattedBody, null);
        }

        Item(String id, String courseId, Kind kind, String title, LocalDateTime due,
             State state, LocalDateTime submittedAt, Integer progress, String detail, String url, LocalDateTime updatedAt) {
            this(id, courseId, kind, title, due, state, submittedAt, progress, detail, url, updatedAt, null, null);
        }

        Item(String id, String courseId, Kind kind, String title, LocalDateTime due, State state, LocalDateTime submittedAt,
             Integer progress, String detail, String url, LocalDateTime updatedAt, AssignmentStats statistics) {
            this(id, courseId, kind, title, due, state, submittedAt, progress, detail, url, updatedAt, statistics, null);
        }

        State displayState() {
            return kind == Kind.ASSIGNMENT && submittedAt != null ? State.SUBMITTED : state;
        }

        boolean isPersonalSchedule() {
            // The original schedule form also generated UUIDs for local items.
            return (kind == Kind.ASSIGNMENT || kind == Kind.EXAM) && due != null
                    && id.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
        }

        boolean needsAction() {
            return switch (kind) {
                case ASSIGNMENT -> displayState() != State.SUBMITTED;
                case EXAM -> true;
                case VIDEO -> state != State.WATCHED;
                case NOTICE -> false;
            };
        }

        Item withDetail(String body) {
            return withDetail(body, formattedBody);
        }

        Item withDetail(String body, PostBody format) {
            return new Item(id, courseId, kind, title, due, state, submittedAt, progress, body, url, updatedAt, statistics, format, postedAt, exam, noticeExam);
        }
    }

    record AttendanceSummary(Integer untilF, BigDecimal score) {}

    record AttendanceTotals(int present, int late, int early, int absent) {}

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
        return new AttendanceSummary(untilF, score);
    }

    private static BigDecimal deduct(BigDecimal score, BigDecimal deduction, int count) {
        if (score == null || count == 0) return score;
        return deduction == null ? null : score.subtract(deduction.multiply(BigDecimal.valueOf(count)));
    }

    static LocalDate today() { return LocalDate.now(SCHOOL_ZONE); }

    static String weekday(LocalDate day) { return "월화수목금토일".substring(day.getDayOfWeek().getValue() - 1, day.getDayOfWeek().getValue()); }

    static LocalDateTime now() { return LocalDateTime.now(SCHOOL_ZONE); }

    static String formatDateTime(LocalDateTime date) { return date == null ? "" : DATE_TIME.format(date); }

    private AcademicData() {}
}
