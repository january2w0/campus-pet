package campuspet;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The date in the announcement is independent of its publication time. */
record ExamNotice(LocalDate day, String time) {
    private static final Pattern EXAM = Pattern.compile("(?:중간|기말|수시)\\s*(?:고사|시험|평가)|시험|퀴즈|쪽지\\s*시험|(?i:midterm|final exam|quiz)");
    private static final Pattern RESULT = Pattern.compile("점수|성적|채점|정답|해설|결과|취소");
    private static final Pattern OTHER_DATE = Pattern.compile("제출|기한|이의|열람|시험지.{0,12}확인|성적|점수|취소|게시일|등록일|변경\\s*전|기존\\s*일|^\\s*[-·*]?\\s*(?:시험\\s*)?범위");
    private static final Pattern LABEL = Pattern.compile("(?:시험|고사|퀴즈)\\s*(?:일정|일시|날짜|일자|일)|일정|일시|시험일|실시");
    private static final Pattern DATE = Pattern.compile("(?<![\\d.])(?:(20\\d{2})\\s*(?:년|[./-])\\s*)?(\\d{1,2})\\s*(?:월|[./-])\\s*(\\d{1,2})(?!\\d|\\s*(?:월|장|절|문항|점))\\s*일?");
    private static final Pattern CLOCK = Pattern.compile("^\\s*(?:\\([월화수목금토일](?:요일)?\\)|[월화수목금토일]요일)?[\\s,]*(?:(오전|오후)\\s*)?(\\d{1,2})(?::(\\d{2})|시(?:\\s*(\\d{1,2})분)?)");
    private static final Pattern PERIOD = Pattern.compile("^\\s*(?:\\([월화수목금토일](?:요일)?\\)|[월화수목금토일]요일)?\\s*(\\d{1,2})\\s*교시");

    /** 시험 제목이면서 성적 공개나 취소를 알리는 문구가 없는 글을 고른다. */
    static boolean candidate(String title) {
        return EXAM.matcher(title).find() && !RESULT.matcher(title).find();
    }

    /** 본문에 명시된 시험 일정, 제목의 날짜, 본문의 유일한 날짜 순으로 해석한다. */
    static ExamNotice find(String title, String body, LocalDate posted) {
        if (!candidate(title)) return null;
        ExamNotice only = null;
        boolean ambiguous = false;
        for (String line : body.replace('\u00a0', ' ').split("\\R")) {
            int change = line.indexOf("변경 후");
            if (change >= 0) line = "일정 " + line.substring(change);
            // 변경 공지에서는 화살표 뒤 날짜를 사용한다. 제출·이의제기 기간은 시험일에서 제외한다.
            if (line.contains("→")) line = "일정 " + line.substring(line.lastIndexOf('→') + 1);
            if (OTHER_DATE.matcher(line).find()) continue;
            ExamNotice date = dateIn(line, posted);
            if (date == null) continue;
            if (LABEL.matcher(line).find() || EXAM.matcher(line).find()) return date;
            if (only != null && !only.equals(date)) ambiguous = true;
            only = date;
        }
        ExamNotice inTitle = dateIn(title, posted);
        return inTitle != null ? inTitle : ambiguous ? null : only;
    }

    private static ExamNotice dateIn(String line, LocalDate posted) {
        Matcher day = DATE.matcher(line);
        if (!day.find()) return null;
        try {
            int month = Integer.parseInt(day.group(2));
            int year = day.group(1) == null ? posted.getYear() : Integer.parseInt(day.group(1));
            // 12월 공지에서 연도 없이 1월을 안내하면 다음 해 일정으로 해석한다.
            if (day.group(1) == null && posted.getMonthValue() == 12 && month == 1) year++;
            LocalDate date = LocalDate.of(year, month, Integer.parseInt(day.group(3)));
            String rest = line.substring(day.end());
            Matcher clock = CLOCK.matcher(rest);
            if (clock.find()) {
                int hour = Integer.parseInt(clock.group(2));
                if (clock.group(1) != null) {
                    if (hour < 1 || hour > 12) return null;
                    hour = hour % 12 + ("오후".equals(clock.group(1)) ? 12 : 0);
                }
                String minute = clock.group(3) == null ? clock.group(4) : clock.group(3);
                LocalTime time = LocalTime.of(hour, minute == null ? 0 : Integer.parseInt(minute));
                return new ExamNotice(date, String.format(Locale.ROOT, "%02d:%02d", time.getHour(), time.getMinute()));
            }
            // 학교가 시각 대신 교시를 적은 일정은 교시 표기를 남긴다.
            Matcher period = PERIOD.matcher(rest);
            return new ExamNotice(date, period.find() ? period.group(1) + "교시" : "");
        } catch (DateTimeException invalid) { return null; }
    }

    String display() { return time.isEmpty() ? day.toString() : day + " " + time; }

    /** SQLite에 저장한 날짜와 선택적 시각을 시험 일정으로 복원한다. */
    static ExamNotice stored(String value) {
        if (value == null) return null;
        String[] fields = value.split(" ", 2);
        return new ExamNotice(LocalDate.parse(fields[0]), fields.length == 2 ? fields[1] : "");
    }
}
