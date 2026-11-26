package campuspet;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static campuspet.AcademicData.*;
import static org.junit.jupiter.api.Assertions.*;

class AcademicAppTest {
    @TempDir Path temp;

    @Test
    void separatesRecognizedPortalFieldsAndPreservesTheBody() {
        String stored = "실습과제\n과제\n제목\t과제 안내\n\n게시일\t어제\n마감일\t2026.12.07 오후 11:59\n점수공개\t\n미공개\n\n"
                + "첫 문단\n\n게시일\t본문에 작성한 항목\n목록\n 댓글 0";
        LocalDateTime due = LocalDateTime.of(2026, 12, 7, 23, 59);
        var portal = new Item("eclass-test", "course", Kind.ASSIGNMENT, "과제 안내", due,
                State.NOT_SUBMITTED, null, null, stored, "", due);
        assertEquals(List.of(new ItemDetails.Fact("게시일", "어제"), new ItemDetails.Fact("점수공개", "미공개")),
                ItemDetails.portalContent(portal).facts());
        assertEquals("첫 문단\n\n게시일\t본문에 작성한 항목", ItemDetails.portalContent(portal).body());

        var manual = new Item("manual", "course", Kind.ASSIGNMENT, "과제 안내", due,
                State.NOT_SUBMITTED, null, null, stored, "", due);
        assertEquals(stored, ItemDetails.portalContent(manual).body());
    }

    @Test
    void calculatesByPeriodAndWaitsForMissingRules() {
        Course course = new Course("course", "과목", 45, new BigDecimal("20"), new BigDecimal("2"), null, null, "");
        var absence = new Attendance("a", course.id(), LocalDate.of(2026, 11, 1), 1, Mark.ABSENT);
        var late = new Attendance("l", course.id(), LocalDate.of(2026, 11, 1), 2, Mark.LATE);
        assertEquals(11, summarize(course, List.of(absence)).untilF());
        assertEquals(new BigDecimal("18"), summarize(course, List.of(absence)).score());
        assertNull(summarize(course, List.of(absence, late)).score());
        assertNull(summarize(course, List.of()).untilF());
        Course exact = new Course("exact", "과목", 4, null, null, null, null, "");
        assertEquals(0, summarize(exact, List.of(absence)).untilF());
    }

    @Test
    void readsSchoolDateSubmissionAndPlanSeparately() {
        assertEquals(LocalDateTime.of(2026, 12, 7, 23, 59),
                SchoolSync.lastDate("2026.12.01 오전 12:00 ~ 2026.12.07 오후 11:59"));
        assertEquals(LocalDateTime.of(2026, 12, 7, 0, 0), SchoolSync.lastDate("2026.12.07 오전 12:00"));
        assertEquals(State.SUBMITTED, SchoolSync.submission("제출"));
        assertEquals(State.NOT_SUBMITTED, SchoolSync.submission("미제출"));
        assertEquals(State.UNKNOWN, SchoolSync.submission("진행중"));
        assertEquals(new BigDecimal("6"), SchoolSync.points("수시(10%), 출석(6%), 발표(10%)"));
        assertEquals(new BigDecimal("0.5"), SchoolSync.perPeriodDeduction("결석 1교시당 0.5점 감점", Mark.ABSENT));
        assertNull(SchoolSync.perPeriodDeduction("결석 1회당 0.5점 감점", Mark.ABSENT));
        assertEquals("출석 2 · 지각 1 · 결석 0", SchoolSync.onlineCounts("출석(\n2\n) 지각(1) 결석(0)"));
        assertEquals(2, SchoolSync.populatedWeeks(List.of(List.of("주차", "강의범위 및 내용"),
                List.of("제 1주", "학습목표 : 오리엔테이션"), List.of("제 2주", "학습목표 : 시험"),
                List.of("제 3주", "주요학습내용 :\u00a0\n학습목표 :\n수업운영방법 :\n학습준비사항 :\n교재,참고도서 :\u00a0"))));
    }

    @Test
    void storesSubmissionAndOneRevisionAcrossRepeatedSyncs() throws Exception {
        var store = new AcademicStore(temp.resolve("academic.db"));
        var course = new Course("course", "과목", 45, null, null, null, null, "");
        LocalDateTime submitted = LocalDateTime.of(2026, 11, 26, 12, 0);
        Item original = new Item("item", course.id(), Kind.ASSIGNMENT, "과제", submitted.plusDays(3),
                State.UNKNOWN, submitted, null, "초기 안내", "", submitted);
        Item updated = new Item("item", course.id(), Kind.ASSIGNMENT, "과제", submitted.plusDays(4),
                State.UNKNOWN, submitted, null, "수정 안내", "", submitted.plusHours(1));

        store.save(course);
        store.save(original);
        store.save(updated);
        store.save(updated);
        store.setPetLocation(12, 17);
        var persisted = new AcademicStore(temp.resolve("academic.db")).read();
        assertEquals(State.SUBMITTED, persisted.items().get(0).displayState());
        assertEquals(original.due(), persisted.revisions().get(0).previousDue());
        assertEquals(1, persisted.revisions().size());
        assertEquals(12, persisted.pet().x());
    }

    @Test
    void preservesManuallyEnteredRulesAndKeepsSchoolAccountsSeparate() throws Exception {
        var store = new AcademicStore(temp.resolve("school.db"));
        var course = new Course("school-course", "과목", 45, null, new BigDecimal("1.5"), null, null, "");
        store.save(course);
        var imported = new Course(course.id(), course.name(), null, new BigDecimal("6"), null, null, null, "");
        var official = new AttendanceTotals(29, 1, 0, 8);
        var download = new SchoolSync.Download(List.of(imported), List.of(), List.of(), List.of(),
                Map.of(course.id(), official), "");
        store.importSchool(download, "account-key", "동기화 완료");
        var saved = store.read().courses().get(0);
        assertEquals(45, saved.totalPeriods());
        assertEquals(new BigDecimal("6"), saved.points());
        assertEquals(new BigDecimal("1.5"), saved.absenceDeduction());
        assertEquals(official, store.read().electronic().get(course.id()));
        assertEquals(4, summarize(saved, official).untilF());
        assertThrows(IllegalStateException.class, () -> store.importSchool(download, "another-account", "동기화 완료"));
    }

    @Test
    void preservesPngTransparencyAndRestoresPetSizeFromAnExistingDatabase() throws Exception {
        Path photo = temp.resolve("pet.png");
        var image = new BufferedImage(600, 300, BufferedImage.TYPE_INT_ARGB);
        var brush = image.createGraphics();
        brush.setColor(java.awt.Color.BLUE);
        brush.fillRect(0, 0, 200, 100);
        brush.dispose();
        ImageIO.write(image, "png", photo.toFile());
        BufferedImage thumbnail = CampusPet.readPhoto(photo);
        assertEquals(256, thumbnail.getWidth());
        assertEquals(128, thumbnail.getHeight());
        var display = new BufferedImage(128, 128, BufferedImage.TYPE_INT_ARGB);
        var pen = display.createGraphics();
        PetWindow.drawAvatar(pen, thumbnail, 0, 0, 128);
        pen.dispose();
        assertEquals(java.awt.Color.BLUE.getRGB(), display.getRGB(0, 32));
        assertEquals(0, display.getRGB(127, 95));

        Path file = temp.resolve("pet.db");
        try (var database = java.sql.DriverManager.getConnection("jdbc:sqlite:" + file);
             var sql = database.createStatement()) {
            sql.executeUpdate("CREATE TABLE preferences (id INTEGER PRIMARY KEY, pet_image BLOB, pet_x INTEGER, pet_y INTEGER)");
            sql.executeUpdate("INSERT INTO preferences (id, pet_x, pet_y) VALUES (1, 100, 200)");
        }
        try (var output = new java.io.ByteArrayOutputStream()) {
            ImageIO.write(thumbnail, "png", output);
            var store = new AcademicStore(file);
            assertEquals(PetWindow.DEFAULT_SIZE, store.read().pet().size());
            assertEquals(100, store.read().pet().x());
            store.setPetImage(output.toByteArray());
            store.setPetSize(160, -20, 500);
            AcademicStore.Pet pet = new AcademicStore(file).read().pet();
            assertArrayEquals(output.toByteArray(), pet.image());
            assertEquals(-20, pet.x());
            assertEquals(500, pet.y());
            assertEquals(160, pet.size());
        }
    }
}
