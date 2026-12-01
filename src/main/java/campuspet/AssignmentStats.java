package campuspet;

import com.google.gson.Gson;
import java.util.List;

/** 학교가 공개한 평가 결과와 점수 분포를 상세 화면과 SQLite에서 함께 쓰는 형태로 담는다. */
record AssignmentStats(String score, String feedback, String participation,
                       List<Metric> summary, List<ScoreGroup> distribution) {
    record Metric(String label, String value) {}
    /** 점수 구간 하나의 인원과 분포율을 학교가 제공한 표기 그대로 저장한다. */
    record ScoreGroup(String score, String students, String rate) {}

    private static final Gson JSON = new Gson();

    /** 저장된 평가가 없는 항목은 평가 영역을 만들지 않도록 null로 읽는다. */
    static AssignmentStats fromJson(String value) {
        return value == null || value.isBlank() ? null : JSON.fromJson(value, AssignmentStats.class);
    }

    String toJson() { return JSON.toJson(this); }
}
