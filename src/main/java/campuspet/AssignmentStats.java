package campuspet;

import com.google.gson.Gson;
import java.util.List;

record AssignmentStats(String score, String feedback, String participation,
                       List<Metric> summary, List<ScoreGroup> distribution) {
    record Metric(String label, String value) {}
    record ScoreGroup(String score, String students, String rate) {}

    private static final Gson JSON = new Gson();

    static AssignmentStats fromJson(String value) {
        return value == null || value.isBlank() ? null : JSON.fromJson(value, AssignmentStats.class);
    }

    String toJson() { return JSON.toJson(this); }
}
