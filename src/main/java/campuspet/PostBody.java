package campuspet;

import com.google.gson.Gson;
import java.util.List;
import java.util.function.IntPredicate;

/** 원본 게시물의 텍스트와 표를 저장할 수 있도록 정리한 데이터다. */
record PostBody(List<Block> blocks) {
    record Block(String text, Table table) {}
    record Table(String caption, List<List<Cell>> rows) {}
    /** 병합에 사용하는 행·열 수와 헤더 표시를 원본에서 가져온다. */
    record Cell(String text, int columns, int rows, boolean header) {}

    static final int MIN_TABLE_WIDTH = 280;
    private static final Gson JSON = new Gson();

    /** 구조화된 본문이 없으면 텍스트 본문을 사용하는 화면으로 처리할 수 있도록 null을 반환한다. */
    static PostBody fromJson(String value) {
        return value == null || value.isBlank() ? null : JSON.fromJson(value, PostBody.class);
    }

    String toJson() { return JSON.toJson(this); }

    /** 원본 태그를 그대로 사용하지 않고, 저장된 텍스트·표 구조에서 필요한 HTML만 조립한다. */
    String html(IntPredicate useMinimumWidth) {
        StringBuilder html = new StringBuilder("<html><body>");
        int tableIndex = 0;
        for (Block block : blocks) {
            if (block.table() == null) {
                html.append("<p>").append(escape(block.text())).append("</p>");
                continue;
            }
            Table table = block.table();
            if (!table.caption().isBlank()) html.append("<p><b>").append(escape(table.caption())).append("</b></p>");
            html.append("<table cellspacing='0'");
            if (useMinimumWidth.test(tableIndex++)) html.append(" width='").append(MIN_TABLE_WIDTH).append("'");
            html.append('>');
            for (List<Cell> row : table.rows()) {
                html.append("<tr>");
                for (Cell cell : row) {
                    String tag = cell.header() ? "th" : "td";
                    String text = cell.text();
                    html.append('<').append(tag).append(" colspan='").append(Math.max(1, cell.columns()))
                            .append("' rowspan='").append(Math.max(1, cell.rows())).append("'");
                    if (text.length() <= 8 && !text.contains("\n")) html.append(" class='compact-cell'");
                    html.append('>').append(text.isBlank() ? "&nbsp;" : escape(text))
                            .append("</").append(tag).append('>');
                }
                html.append("</tr>");
            }
            html.append("</table>");
        }
        return html.append("</body></html>").toString();
    }

    /** 태그에 쓰이는 문자를 이스케이프하고, 줄바꿈과 코드 들여쓰기는 표시할 수 있게 바꾼다. */
    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\t", "    ").replace("\u00a0", "&nbsp;")
                .replace("  ", "&nbsp; ").replaceAll("(?m)^ ", "&nbsp;").replace("\n", "<br>");
    }
}
