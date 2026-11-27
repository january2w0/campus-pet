package campuspet;

import campuspet.school.ElectronicAttendance.Lesson;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static campuspet.AcademicData.*;

final class AcademicStore {
    record Pet(byte[] image, Integer x, Integer y, int size, boolean visible) {}

    record Snapshot(List<Course> courses, List<Item> items,
                    Pet pet, Map<String, SchoolSync.OnlineAttendance> online,
                    Map<String, AttendanceTotals> electronic, Map<String, List<Lesson>> weekly,
                    Map<String, AttendanceRules> attendanceRules) {
        String courseName(String id) {
            return courses.stream().filter(course -> course.id().equals(id))
                    .map(Course::name).findFirst().orElse("과목 미지정");
        }

        Item currentItem(Item item) {
            return items.stream().filter(current -> current.id().equals(item.id())).findFirst().orElse(item);
        }

        Snapshot withUpdatedItem(Item updated) {
            var list = new ArrayList<>(items);
            for (int index = 0; index < list.size(); index++) {
                Item previous = list.get(index);
                if (!previous.id().equals(updated.id())) continue;
                list.set(index, updated);
                if (!Objects.equals(previous.due(), updated.due()) || !previous.title().equals(updated.title())) {
                    list.sort(Comparator.comparing(Item::due, Comparator.nullsLast(Comparator.naturalOrder()))
                            .thenComparing(Item::title).thenComparing(Item::id));
                }
                return new Snapshot(courses, List.copyOf(list), pet, online, electronic, weekly, attendanceRules);
            }
            return this;
        }
    }

    private final String url;

    AcademicStore(Path file) throws Exception {
        Files.createDirectories(file.toAbsolutePath().getParent());
        url = "jdbc:sqlite:" + file.toAbsolutePath();
        try (Connection connection = connect(); var statement = connection.createStatement()) {
            connection.setAutoCommit(false);
            statement.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS course (
                        id TEXT PRIMARY KEY, name TEXT NOT NULL, total_periods INTEGER CHECK (total_periods > 0),
                        points TEXT, absence_deduction TEXT, late_deduction TEXT, early_deduction TEXT,
                        syllabus_url TEXT NOT NULL
                    )
                    """);
            statement.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS item (
                        id TEXT PRIMARY KEY, course_id TEXT NOT NULL REFERENCES course(id),
                        kind TEXT NOT NULL, title TEXT NOT NULL, due TEXT, state TEXT NOT NULL,
                        submitted_at TEXT, progress INTEGER CHECK (progress BETWEEN 0 AND 100),
                        detail TEXT NOT NULL, url TEXT NOT NULL, updated_at TEXT NOT NULL, statistics TEXT, formatted_body TEXT,
                        posted_at TEXT, exam_starts_at TEXT, exam_score_release TEXT
                    )
                    """);
            var itemColumns = new java.util.HashSet<String>();
            try (var columns = statement.executeQuery("SELECT name FROM pragma_table_info('item')")) {
                while (columns.next()) itemColumns.add(columns.getString("name"));
            }
            if (!itemColumns.contains("statistics")) statement.executeUpdate("ALTER TABLE item ADD COLUMN statistics TEXT");
            if (!itemColumns.contains("formatted_body")) statement.executeUpdate("ALTER TABLE item ADD COLUMN formatted_body TEXT");
            if (!itemColumns.contains("posted_at")) statement.executeUpdate("ALTER TABLE item ADD COLUMN posted_at TEXT");
            if (!itemColumns.contains("exam_starts_at")) statement.executeUpdate("ALTER TABLE item ADD COLUMN exam_starts_at TEXT");
            if (!itemColumns.contains("exam_score_release")) statement.executeUpdate("ALTER TABLE item ADD COLUMN exam_score_release TEXT");
            if (!itemColumns.contains("notice_exam")) statement.executeUpdate("ALTER TABLE item ADD COLUMN notice_exam TEXT");
            statement.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS preferences (
                        id INTEGER PRIMARY KEY CHECK(id = 1), pet_image BLOB, pet_x INTEGER, pet_y INTEGER
                    )
                    """);
            statement.executeUpdate("INSERT OR IGNORE INTO preferences (id) VALUES (1)");
            var preferencesColumns = new java.util.HashSet<String>();
            try (var columns = statement.executeQuery("SELECT name FROM pragma_table_info('preferences')")) {
                while (columns.next()) preferencesColumns.add(columns.getString("name"));
            }
            if (!preferencesColumns.contains("pet_size")) {
                statement.executeUpdate("""
                        ALTER TABLE preferences ADD COLUMN pet_size INTEGER NOT NULL DEFAULT %d
                        CHECK (pet_size BETWEEN %d AND %d)
                        """.formatted(PetWindow.DEFAULT_SIZE, PetWindow.MIN_SIZE, PetWindow.MAX_SIZE));
            }
            if (!preferencesColumns.contains("pet_visible")) {
                statement.executeUpdate("ALTER TABLE preferences ADD COLUMN pet_visible INTEGER NOT NULL DEFAULT 1 CHECK (pet_visible IN (0, 1))");
            }
            statement.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS online_attendance (
                        course_id TEXT PRIMARY KEY REFERENCES course(id), counts TEXT NOT NULL, source TEXT NOT NULL
                    )
                    """);
            statement.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS school_sync (
                        id INTEGER PRIMARY KEY CHECK(id = 1), owner TEXT NOT NULL, status TEXT NOT NULL
                    )
                    """);
            statement.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS electronic_attendance (
                        course_id TEXT PRIMARY KEY REFERENCES course(id), present INTEGER NOT NULL,
                        late INTEGER NOT NULL, early INTEGER NOT NULL, absent INTEGER NOT NULL
                    )
                    """);
            statement.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS attendance_rules (
                        course_id TEXT PRIMARY KEY REFERENCES course(id), total_periods INTEGER CHECK (total_periods > 0),
                        points TEXT, absence_deduction TEXT, late_deduction TEXT, early_deduction TEXT
                    )
                    """);
            statement.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS electronic_lesson (
                        course_id TEXT NOT NULL REFERENCES course(id), week INTEGER NOT NULL, period INTEGER NOT NULL,
                        class_date TEXT NOT NULL, class_time TEXT NOT NULL, state TEXT NOT NULL,
                        PRIMARY KEY (course_id, week, period, class_date, class_time)
                    )
                    """);
            connection.commit();
        }
    }

    private Connection connect() throws SQLException {
        Connection connection = DriverManager.getConnection(url);
        try (var statement = connection.createStatement()) {
            statement.execute("PRAGMA foreign_keys = ON");
            statement.execute("PRAGMA busy_timeout = 3000");
            return connection;
        } catch (SQLException failure) {
            connection.close();
            throw failure;
        }
    }

    Snapshot read() throws SQLException {
        List<Course> courses = new ArrayList<>();
        List<Item> items = new ArrayList<>();
        Map<String, SchoolSync.OnlineAttendance> online = new HashMap<>();
        Map<String, AttendanceTotals> electronic = new HashMap<>();
        Map<String, List<Lesson>> weekly = new HashMap<>();
        Map<String, AttendanceRules> attendanceRules = new HashMap<>();

        try (Connection connection = connect(); var statement = connection.createStatement()) {
            connection.setAutoCommit(false);
            try (var rows = statement.executeQuery("SELECT * FROM course ORDER BY name, id")) {
                while (rows.next()) {
                    courses.add(new Course(rows.getString("id"), rows.getString("name"),
                            integer(rows, "total_periods"), decimal(rows, "points"),
                            decimal(rows, "absence_deduction"), decimal(rows, "late_deduction"),
                            decimal(rows, "early_deduction"), rows.getString("syllabus_url")));
                }
            }
            try (var rows = statement.executeQuery("SELECT * FROM item ORDER BY due IS NULL, due, title, id")) {
                while (rows.next()) items.add(readItem(rows));
            }
            try (var rows = statement.executeQuery("SELECT * FROM online_attendance")) {
                while (rows.next()) {
                    String courseId = rows.getString("course_id");
                    online.put(courseId, new SchoolSync.OnlineAttendance(courseId, rows.getString("counts"), rows.getString("source")));
                }
            }
            try (var rows = statement.executeQuery("SELECT * FROM electronic_attendance")) {
                while (rows.next()) {
                    electronic.put(rows.getString("course_id"), new AttendanceTotals(rows.getInt("present"),
                            rows.getInt("late"), rows.getInt("early"), rows.getInt("absent")));
                }
            }
            try (var rows = statement.executeQuery("SELECT * FROM attendance_rules")) {
                while (rows.next()) {
                    attendanceRules.put(rows.getString("course_id"), new AttendanceRules(integer(rows, "total_periods"),
                            decimal(rows, "points"), decimal(rows, "absence_deduction"), decimal(rows, "late_deduction"),
                            decimal(rows, "early_deduction")));
                }
            }
            try (var rows = statement.executeQuery("""
                    SELECT * FROM electronic_lesson ORDER BY week DESC, class_date, class_time, period
                    """)) {
                while (rows.next()) {
                    weekly.computeIfAbsent(rows.getString("course_id"), ignored -> new ArrayList<>())
                            .add(new Lesson(rows.getInt("week"), rows.getInt("period"),
                                    LocalDate.parse(rows.getString("class_date")), rows.getString("class_time"), rows.getString("state")));
                }
            }
            weekly.replaceAll((course, rows) -> List.copyOf(rows));
            try (var row = statement.executeQuery("SELECT pet_image, pet_x, pet_y, pet_size, pet_visible FROM preferences WHERE id = 1")) {
                if (!row.next()) throw new SQLException("설정을 찾을 수 없습니다.");
                Pet pet = new Pet(row.getBytes("pet_image"), integer(row, "pet_x"), integer(row, "pet_y"),
                        row.getInt("pet_size"), row.getBoolean("pet_visible"));
                return new Snapshot(List.copyOf(courses), List.copyOf(items),
                        pet, Map.copyOf(online), Map.copyOf(electronic), Map.copyOf(weekly), Map.copyOf(attendanceRules));
            }
        }
    }

    Item latestItem(String id) throws SQLException {
        try (var connection = connect()) {
            return latestItem(connection, id);
        }
    }

    private Item latestItem(Connection connection, String id) throws SQLException {
        try (var query = connection.prepareStatement("SELECT * FROM item WHERE id=?")) {
            query.setString(1, id);
            try (var row = query.executeQuery()) {
                if (row.next()) return readItem(row);
                throw new IllegalStateException("목록에서 이 항목을 찾을 수 없습니다.");
            }
        }
    }

    private void saveCourse(Connection connection, Course course) throws SQLException {
        try (var query = connection.prepareStatement("""
                INSERT INTO course VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(id) DO UPDATE SET name=excluded.name,
                total_periods=COALESCE(excluded.total_periods, course.total_periods),
                points=COALESCE(excluded.points, course.points),
                absence_deduction=COALESCE(excluded.absence_deduction, course.absence_deduction),
                late_deduction=COALESCE(excluded.late_deduction, course.late_deduction),
                early_deduction=COALESCE(excluded.early_deduction, course.early_deduction),
                syllabus_url=COALESCE(NULLIF(excluded.syllabus_url, ''), course.syllabus_url)
                """)) {
            query.setString(1, course.id());
            query.setString(2, course.name());
            setInteger(query, 3, course.totalPeriods());
            query.setString(4, string(course.points()));
            query.setString(5, string(course.absenceDeduction()));
            query.setString(6, string(course.lateDeduction()));
            query.setString(7, string(course.earlyDeduction()));
            query.setString(8, course.syllabusUrl().isBlank() ? "" : course.syllabusUrl());
            query.executeUpdate();
        }
    }

    private void saveItem(Connection connection, Item item, boolean preserveDetail, boolean updateNoticeExam) throws SQLException {
        try (var query = connection.prepareStatement("""
                INSERT INTO item (id, course_id, kind, title, due, state, submitted_at, progress, detail, url, updated_at,
                    statistics, formatted_body, posted_at, exam_starts_at, exam_score_release, notice_exam)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(id) DO UPDATE SET course_id=excluded.course_id, kind=excluded.kind,
                title=excluded.title, due=excluded.due, state=excluded.state, submitted_at=excluded.submitted_at,
                progress=excluded.progress, url=excluded.url, updated_at=excluded.updated_at,
                statistics=CASE WHEN ?18 THEN item.statistics ELSE excluded.statistics END,
                detail=CASE WHEN ?18 THEN item.detail ELSE excluded.detail END,
                formatted_body=CASE WHEN ?18 THEN item.formatted_body ELSE excluded.formatted_body END,
                notice_exam=CASE WHEN ?19 THEN excluded.notice_exam ELSE item.notice_exam END,
                posted_at=COALESCE(excluded.posted_at, item.posted_at),
                exam_starts_at=COALESCE(excluded.exam_starts_at, item.exam_starts_at),
                exam_score_release=COALESCE(excluded.exam_score_release, item.exam_score_release)
                """)) {
            query.setString(1, item.id());
            query.setString(2, item.courseId());
            query.setString(3, item.kind().name());
            query.setString(4, item.title());
            query.setString(5, string(item.due()));
            query.setString(6, item.state().name());
            query.setString(7, string(item.submittedAt()));
            setInteger(query, 8, item.progress());
            query.setString(9, item.detail());
            query.setString(10, item.url());
            query.setString(11, item.updatedAt().toString());
            query.setString(12, item.statistics() == null ? null : item.statistics().toJson());
            query.setString(13, item.formattedBody() == null ? null : item.formattedBody().toJson());
            query.setString(14, string(item.postedAt()));
            query.setString(15, item.exam() == null ? null : string(item.exam().startsAt()));
            query.setString(16, item.exam() == null ? null : item.exam().scoreRelease());
            query.setString(17, item.noticeExam() == null ? null : item.noticeExam().display());
            query.setBoolean(18, preserveDetail);
            query.setBoolean(19, updateNoticeExam);
            query.executeUpdate();
        }
    }

    Item saveSchoolDetail(Item item, String owner) throws SQLException {
        try (var connection = connect()) {
            connection.setAutoCommit(false);
            verifyOwner(connection, owner);
            saveItem(connection, item, false, true);
            Item saved = latestItem(connection, item.id());
            connection.commit();
            return saved;
        }
    }

    void saveAttendanceRules(String courseId, AttendanceRules rules, String owner) throws SQLException {
        try (var connection = connect(); var query = connection.prepareStatement("""
                INSERT INTO attendance_rules VALUES (?, ?, ?, ?, ?, ?)
                ON CONFLICT(course_id) DO UPDATE SET total_periods=excluded.total_periods, points=excluded.points,
                absence_deduction=excluded.absence_deduction, late_deduction=excluded.late_deduction,
                early_deduction=excluded.early_deduction
                """)) {
            connection.setAutoCommit(false);
            verifyOwner(connection, owner);
            query.setString(1, courseId);
            setInteger(query, 2, rules.totalPeriods());
            query.setString(3, string(rules.points()));
            query.setString(4, string(rules.absenceDeduction()));
            query.setString(5, string(rules.lateDeduction()));
            query.setString(6, string(rules.earlyDeduction()));
            query.executeUpdate();
            connection.commit();
        }
    }

    void savePersonalSchedule(Item item, String owner) throws SQLException {
        if (!item.isPersonalSchedule()) throw new IllegalArgumentException("직접 추가한 시험과 과제만 저장할 수 있습니다.");
        try (var connection = connect()) {
            connection.setAutoCommit(false);
            verifyOwner(connection, owner);
            saveItem(connection, item, false, true);
            connection.commit();
        }
    }

    void deletePersonalSchedule(Item item, String owner) throws SQLException {
        if (!item.isPersonalSchedule()) throw new IllegalArgumentException("직접 추가한 시험과 과제만 삭제할 수 있습니다.");
        try (var connection = connect(); var query = connection.prepareStatement("DELETE FROM item WHERE id = ?")) {
            connection.setAutoCommit(false);
            verifyOwner(connection, owner);
            query.setString(1, item.id());
            query.executeUpdate();
            connection.commit();
        }
    }

    void verifyOwner(String key) throws SQLException {
        try (var connection = connect()) { verifyOwner(connection, key); }
    }

    private void verifyOwner(Connection connection, String key) throws SQLException {
        try (var query = connection.prepareStatement("SELECT owner FROM school_sync WHERE id = 1");
             var row = query.executeQuery()) {
            if (row.next() && !key.equals(row.getString(1))) {
                throw new IllegalStateException("이 데이터 파일에는 다른 학교 계정의 기록이 있습니다.");
            }
        }
    }

    void importSchool(SchoolSync.Download download, String owner) throws SQLException {
        try (var connection = connect()) {
            connection.setAutoCommit(false);
            verifyOwner(connection, owner);
            for (Course course : download.courses()) saveCourse(connection, course);
            if (!download.replacedVideoIds().isEmpty()) {
                try (var remove = connection.prepareStatement("DELETE FROM item WHERE kind='VIDEO' AND id=?")) {
                    for (String id : download.replacedVideoIds()) {
                        remove.setString(1, id);
                        remove.addBatch();
                    }
                    remove.executeBatch();
                }
            }
            for (Item item : download.items()) {
                boolean summary = item.kind() == Kind.NOTICE || item.kind() == Kind.EXAM
                        || item.kind() == Kind.ASSIGNMENT && item.detail().isBlank() && item.statistics() == null && item.formattedBody() == null;
                saveItem(connection, item, summary, download.checkedNoticeExams() || !ExamNotice.candidate(item.title()));
            }
            try (var query = connection.prepareStatement("""
                    INSERT INTO online_attendance VALUES (?, ?, ?)
                    ON CONFLICT(course_id) DO UPDATE SET counts=excluded.counts, source=excluded.source
                    """)) {
                for (var entry : download.onlineAttendance()) {
                    query.setString(1, entry.courseId());
                    query.setString(2, entry.counts());
                    query.setString(3, entry.source());
                    query.addBatch();
                }
                query.executeBatch();
            }
            try (var query = connection.prepareStatement("""
                    INSERT INTO school_sync (id, owner, status) VALUES (1, ?, '')
                    ON CONFLICT(id) DO NOTHING
                    """)) {
                query.setString(1, owner);
                query.executeUpdate();
            }
            try (var query = connection.prepareStatement("""
                    INSERT INTO electronic_attendance VALUES (?, ?, ?, ?, ?)
                    ON CONFLICT(course_id) DO UPDATE SET present=excluded.present, late=excluded.late,
                    early=excluded.early, absent=excluded.absent
                    """)) {
                for (var entry : download.electronicAttendance().entrySet()) {
                    AttendanceTotals counts = entry.getValue();
                    query.setString(1, entry.getKey());
                    query.setInt(2, counts.present());
                    query.setInt(3, counts.late());
                    query.setInt(4, counts.early());
                    query.setInt(5, counts.absent());
                    query.addBatch();
                }
                query.executeBatch();
            }
            try (var remove = connection.prepareStatement("DELETE FROM electronic_lesson WHERE course_id = ?");
                 var insert = connection.prepareStatement("INSERT OR REPLACE INTO electronic_lesson VALUES (?, ?, ?, ?, ?, ?)")) {
                for (var week : download.weeklyAttendance().entrySet()) {
                    remove.setString(1, week.getKey());
                    remove.executeUpdate();
                    for (Lesson lesson : week.getValue()) {
                        insert.setString(1, week.getKey());
                        insert.setInt(2, lesson.week());
                        insert.setInt(3, lesson.period());
                        insert.setString(4, lesson.date().toString());
                        insert.setString(5, lesson.time());
                        insert.setString(6, lesson.state());
                        insert.addBatch();
                    }
                }
                insert.executeBatch();
            }
            connection.commit();
        }
    }

    void setPetImage(byte[] image) throws SQLException {
        try (var connection = connect(); var query = connection.prepareStatement(
                "UPDATE preferences SET pet_image = ? WHERE id = 1")) {
            query.setBytes(1, image);
            query.executeUpdate();
        }
    }

    void setPetLocation(int x, int y) throws SQLException {
        try (var connection = connect(); var query = connection.prepareStatement(
                "UPDATE preferences SET pet_x = ?, pet_y = ? WHERE id = 1")) {
            query.setInt(1, x);
            query.setInt(2, y);
            query.executeUpdate();
        }
    }

    void setPetSize(int size, int x, int y) throws SQLException {
        try (var connection = connect(); var query = connection.prepareStatement(
                "UPDATE preferences SET pet_size = ?, pet_x = ?, pet_y = ? WHERE id = 1")) {
            query.setInt(1, size);
            query.setInt(2, x);
            query.setInt(3, y);
            query.executeUpdate();
        }
    }

    void setPetVisible(boolean visible) throws SQLException {
        try (var connection = connect(); var query = connection.prepareStatement(
                "UPDATE preferences SET pet_visible = ? WHERE id = 1")) {
            query.setBoolean(1, visible);
            query.executeUpdate();
        }
    }

    private static Item readItem(ResultSet row) throws SQLException {
        LocalDateTime starts = dateTime(row, "exam_starts_at");
        String scoreRelease = row.getString("exam_score_release");
        ExamInfo exam = starts == null && scoreRelease == null ? null : new ExamInfo(starts, scoreRelease);
        return new Item(row.getString("id"), row.getString("course_id"), Kind.valueOf(row.getString("kind")),
                row.getString("title"), dateTime(row, "due"), State.valueOf(row.getString("state")),
                dateTime(row, "submitted_at"), integer(row, "progress"), row.getString("detail"),
                row.getString("url"), dateTime(row, "updated_at"), AssignmentStats.fromJson(row.getString("statistics")),
                PostBody.fromJson(row.getString("formatted_body")), dateTime(row, "posted_at"), exam, ExamNotice.stored(row.getString("notice_exam")));
    }

    private static void setInteger(PreparedStatement query, int index, Integer value) throws SQLException {
        if (value == null) query.setNull(index, Types.INTEGER);
        else query.setInt(index, value);
    }

    private static Integer integer(ResultSet row, String column) throws SQLException {
        int value = row.getInt(column);
        return row.wasNull() ? null : value;
    }

    private static BigDecimal decimal(ResultSet row, String column) throws SQLException {
        String value = row.getString(column);
        return value == null ? null : new BigDecimal(value);
    }

    private static LocalDateTime dateTime(ResultSet row, String column) throws SQLException {
        String value = row.getString(column);
        return value == null ? null : LocalDateTime.parse(value);
    }

    private static String string(Object value) { return value == null ? null : value.toString(); }
}
