package campuspet;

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
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static campuspet.AcademicData.*;

final class AcademicStore {
    record Pet(byte[] image, Integer x, Integer y, int size) {}

    record Snapshot(List<Course> courses, List<Attendance> attendance, List<Item> items,
                    List<Revision> revisions, Pet pet, Map<String, SchoolSync.OnlineAttendance> online,
                    Map<String, AttendanceTotals> electronic, String schoolStatus) {
        String courseName(String id) {
            return courses.stream().filter(course -> course.id().equals(id))
                    .map(Course::name).findFirst().orElse("과목 미지정");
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
                    CREATE TABLE IF NOT EXISTS attendance (
                        id TEXT PRIMARY KEY, course_id TEXT NOT NULL REFERENCES course(id),
                        class_date TEXT NOT NULL, period INTEGER NOT NULL CHECK (period > 0), mark TEXT NOT NULL,
                        UNIQUE (course_id, class_date, period)
                    )
                    """);
            statement.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS item (
                        id TEXT PRIMARY KEY, course_id TEXT NOT NULL REFERENCES course(id),
                        kind TEXT NOT NULL, title TEXT NOT NULL, due TEXT, state TEXT NOT NULL,
                        submitted_at TEXT, progress INTEGER CHECK (progress BETWEEN 0 AND 100),
                        detail TEXT NOT NULL, url TEXT NOT NULL, updated_at TEXT NOT NULL
                    )
                    """);
            statement.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS revision (
                        sequence INTEGER PRIMARY KEY, item_id TEXT NOT NULL REFERENCES item(id) ON DELETE CASCADE,
                        changed_at TEXT NOT NULL, previous_title TEXT NOT NULL,
                        previous_detail TEXT NOT NULL, previous_due TEXT
                    )
                    """);
            statement.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS preferences (
                        id INTEGER PRIMARY KEY CHECK(id = 1), pet_image BLOB, pet_x INTEGER, pet_y INTEGER
                    )
                    """);
            statement.executeUpdate("INSERT OR IGNORE INTO preferences (id) VALUES (1)");
            boolean hasPetSize;
            try (var columns = statement.executeQuery("SELECT name FROM pragma_table_info('preferences') WHERE name = 'pet_size'")) {
                hasPetSize = columns.next();
            }
            if (!hasPetSize) {
                statement.executeUpdate("""
                        ALTER TABLE preferences ADD COLUMN pet_size INTEGER NOT NULL DEFAULT %d
                        CHECK (pet_size BETWEEN %d AND %d)
                        """.formatted(PetWindow.DEFAULT_SIZE, PetWindow.MIN_SIZE, PetWindow.MAX_SIZE));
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
        List<Attendance> marks = new ArrayList<>();
        List<Item> items = new ArrayList<>();
        List<Revision> revisions = new ArrayList<>();
        Map<String, SchoolSync.OnlineAttendance> online = new HashMap<>();
        Map<String, AttendanceTotals> electronic = new HashMap<>();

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
            try (var rows = statement.executeQuery("SELECT * FROM attendance ORDER BY class_date DESC, period")) {
                while (rows.next()) {
                    marks.add(new Attendance(rows.getString("id"), rows.getString("course_id"),
                            LocalDate.parse(rows.getString("class_date")), rows.getInt("period"),
                            Mark.valueOf(rows.getString("mark"))));
                }
            }
            try (var rows = statement.executeQuery("SELECT * FROM item ORDER BY due IS NULL, due, title")) {
                while (rows.next()) items.add(readItem(rows));
            }
            try (var rows = statement.executeQuery("SELECT * FROM revision ORDER BY sequence DESC")) {
                while (rows.next()) {
                    revisions.add(new Revision(rows.getString("item_id"), dateTime(rows, "changed_at"),
                            rows.getString("previous_title"), rows.getString("previous_detail"),
                            dateTime(rows, "previous_due")));
                }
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
            String schoolStatus = "";
            try (var row = statement.executeQuery("SELECT status FROM school_sync WHERE id = 1")) {
                if (row.next()) schoolStatus = row.getString(1);
            }
            try (var row = statement.executeQuery("SELECT pet_image, pet_x, pet_y, pet_size FROM preferences WHERE id = 1")) {
                if (!row.next()) throw new SQLException("설정을 찾을 수 없습니다.");
                Pet pet = new Pet(row.getBytes("pet_image"), integer(row, "pet_x"), integer(row, "pet_y"), row.getInt("pet_size"));
                return new Snapshot(List.copyOf(courses), List.copyOf(marks), List.copyOf(items),
                        List.copyOf(revisions), pet, Map.copyOf(online), Map.copyOf(electronic), schoolStatus);
            }
        }
    }

    void save(Course course) throws SQLException {
        try (var connection = connect()) { saveCourse(connection, course); }
    }

    private void saveCourse(Connection connection, Course course) throws SQLException {
        try (var query = connection.prepareStatement("""
                INSERT INTO course VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(id) DO UPDATE SET name=excluded.name, total_periods=excluded.total_periods,
                points=excluded.points, absence_deduction=excluded.absence_deduction,
                late_deduction=excluded.late_deduction, early_deduction=excluded.early_deduction,
                syllabus_url=excluded.syllabus_url
                """)) {
            query.setString(1, course.id());
            query.setString(2, course.name());
            setInteger(query, 3, course.totalPeriods());
            query.setString(4, string(course.points()));
            query.setString(5, string(course.absenceDeduction()));
            query.setString(6, string(course.lateDeduction()));
            query.setString(7, string(course.earlyDeduction()));
            query.setString(8, course.syllabusUrl());
            query.executeUpdate();
        }
    }

    void save(Attendance record) throws SQLException {
        try (var connection = connect(); var query = connection.prepareStatement("""
                INSERT INTO attendance VALUES (?, ?, ?, ?, ?)
                ON CONFLICT(id) DO UPDATE SET class_date=excluded.class_date, period=excluded.period, mark=excluded.mark
                ON CONFLICT(course_id, class_date, period) DO UPDATE SET mark=excluded.mark
                """)) {
            query.setString(1, record.id());
            query.setString(2, record.courseId());
            query.setString(3, record.date().toString());
            query.setInt(4, record.period());
            query.setString(5, record.mark().name());
            query.executeUpdate();
        }
    }

    void save(Item item) throws SQLException {
        try (var connection = connect()) {
            connection.setAutoCommit(false);
            saveItem(connection, item);
            connection.commit();
        }
    }

    private void saveItem(Connection connection, Item item) throws SQLException {
            Item previous;
            try (var lookup = connection.prepareStatement("SELECT * FROM item WHERE id = ?")) {
                lookup.setString(1, item.id());
                try (var row = lookup.executeQuery()) { previous = row.next() ? readItem(row) : null; }
            }
            if (previous != null && item.hasUpdatedContent(previous)) {
                try (var query = connection.prepareStatement("""
                        INSERT INTO revision (item_id, changed_at, previous_title, previous_detail, previous_due)
                        VALUES (?, ?, ?, ?, ?)
                        """)) {
                    query.setString(1, item.id());
                    query.setString(2, item.updatedAt().toString());
                    query.setString(3, previous.title());
                    query.setString(4, previous.detail());
                    query.setString(5, string(previous.due()));
                    query.executeUpdate();
                }
            }
            try (var query = connection.prepareStatement("""
                    INSERT INTO item VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    ON CONFLICT(id) DO UPDATE SET course_id=excluded.course_id, kind=excluded.kind,
                    title=excluded.title, due=excluded.due, state=excluded.state, submitted_at=excluded.submitted_at,
                    progress=excluded.progress, detail=excluded.detail, url=excluded.url, updated_at=excluded.updated_at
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
                query.executeUpdate();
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

    void importSchool(SchoolSync.Download download, String owner, String status) throws SQLException {
        Map<String, Course> existing = new HashMap<>();
        for (Course course : read().courses()) existing.put(course.id(), course);
        try (var connection = connect()) {
            connection.setAutoCommit(false);
            verifyOwner(connection, owner);
            for (Course course : download.courses()) {
                Course saved = existing.get(course.id());
                Course merged = saved == null ? course : new Course(course.id(), course.name(),
                        course.totalPeriods() == null ? saved.totalPeriods() : course.totalPeriods(),
                        course.points() == null ? saved.points() : course.points(),
                        course.absenceDeduction() == null ? saved.absenceDeduction() : course.absenceDeduction(),
                        course.lateDeduction() == null ? saved.lateDeduction() : course.lateDeduction(),
                        course.earlyDeduction() == null ? saved.earlyDeduction() : course.earlyDeduction(),
                        course.syllabusUrl().isBlank() ? saved.syllabusUrl() : course.syllabusUrl());
                saveCourse(connection, merged);
            }
            for (Item item : download.items()) saveItem(connection, item);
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
                    INSERT INTO school_sync VALUES (1, ?, ?)
                    ON CONFLICT(id) DO UPDATE SET status=excluded.status
                    """)) {
                query.setString(1, owner);
                query.setString(2, status);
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

    void delete(Item item) throws SQLException {
        try (var connection = connect(); var query = connection.prepareStatement("DELETE FROM item WHERE id = ?")) {
            query.setString(1, item.id());
            query.executeUpdate();
        }
    }

    private static Item readItem(ResultSet row) throws SQLException {
        return new Item(row.getString("id"), row.getString("course_id"), Kind.valueOf(row.getString("kind")),
                row.getString("title"), dateTime(row, "due"), State.valueOf(row.getString("state")),
                dateTime(row, "submitted_at"), integer(row, "progress"), row.getString("detail"),
                row.getString("url"), dateTime(row, "updated_at"));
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
