package campuspet;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.DayOfWeek;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAdjusters;
import java.util.regex.Pattern;

/** 조회, 저장, 화면 계층이 공유하는 학사 자료와 출결 계산 규칙을 정의한다. */
final class AcademicData {
    static final ZoneId SCHOOL_ZONE = ZoneId.of("Asia/Seoul");
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final Pattern COURSE_SPACING = Pattern.compile("\\s+", Pattern.UNICODE_CHARACTER_CLASS);

    enum Kind {
        ASSIGNMENT("과제"), EXAM("시험"), VIDEO("온라인 강의"), NOTICE("공지");

        final String label;

        Kind(String label) { this.label = label; }

        @Override
        public String toString() { return label; }
    }

    /** 마감 기준의 화면 필터다. 전체 보기에는 마감이 없는 공지도 포함한다. */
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
        Course {
            name = normalizeCourseName(name);
        }

        /** 사용자가 입력한 항목만 학교 기준 위에 적용한다. */
        Course withAttendanceRules(AttendanceRules rules) {
            if (rules == null) return this;
            return new Course(id, name, fallback(rules.totalPeriods(), totalPeriods), fallback(rules.points(), points),
                    fallback(rules.absenceDeduction(), absenceDeduction), fallback(rules.lateDeduction(), lateDeduction),
                    fallback(rules.earlyDeduction(), earlyDeduction), syllabusUrl);
        }

        @Override
        public String toString() { return name; }
    }

    /** e-Class의 줄바꿈과 들여쓰기를 한 칸으로 줄이면서 과목명과 분반 정보는 유지한다. */
    static String normalizeCourseName(String name) {
        return COURSE_SPACING.matcher(name).replaceAll(" ").strip();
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

        /** 시험 공지는 실제 시험일을 우선하고, 과제와 시험은 마감 날짜에 놓는다. */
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

        Item(String id, String courseId, Kind kind, String title, LocalDateTime due,
             State state, LocalDateTime submittedAt, Integer progress, String detail, String url, LocalDateTime updatedAt) {
            this(id, courseId, kind, title, due, state, submittedAt, progress, detail, url, updatedAt, null, null, null);
        }

        /** 상세에서 확인한 제출 시각이 있으면 목록 상태와 관계없이 제출 완료로 표시한다. */
        State displayState() {
            return kind == Kind.ASSIGNMENT && submittedAt != null ? State.SUBMITTED : state;
        }

        boolean isPersonalSchedule() {
            // The original schedule form also generated UUIDs for local items.
            return (kind == Kind.ASSIGNMENT || kind == Kind.EXAM) && due != null
                    && id.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
        }

        /** 오늘 배지와 남은 강의 목록에서 확인할 항목을 종류와 상태에 따라 고른다. */
        boolean needsAction() {
            return switch (kind) {
                case ASSIGNMENT -> displayState() != State.SUBMITTED;
                case EXAM -> true;
                case VIDEO -> state != State.WATCHED;
                case NOTICE -> false;
            };
        }

    }

    record AttendanceSummary(Integer untilF, BigDecimal score, int absencesForF) {}

    record AttendanceTotals(int present, int late, int early, int absent) {}

    static AttendanceSummary summarize(Course course, AttendanceTotals totals) {
        // 전자출결의 원래 합계에 시행세칙 제38조를 적용해, 요약 화면과 F 기준에 같은 환산값을 사용한다.
        int absencesForF = totals.absent() + (totals.late() + totals.early()) / 3;
        // 총 교시의 4분의 1 이상 결석하면 기준에 해당한다. 소수 교시는 올림해 실제 결석 교시로 비교한다.
        Integer untilF = course.totalPeriods() == null ? null
                : Math.max(0, ((course.totalPeriods() - 1) / 4 + 1) - absencesForF);
        // 기록이 없거나 실제 감점에 필요한 규칙이 비어 있으면 예상 점수를 확정하지 않는다.
        boolean hasMarks = totals.present() + totals.absent() + totals.late() + totals.early() != 0;
        BigDecimal score = hasMarks ? course.points() : null;
        score = deduct(score, course.absenceDeduction(), totals.absent());
        score = deduct(score, course.lateDeduction(), totals.late());
        score = deduct(score, course.earlyDeduction(), totals.early());
        if (score != null) score = score.max(BigDecimal.ZERO);
        return new AttendanceSummary(untilF, score, absencesForF);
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
