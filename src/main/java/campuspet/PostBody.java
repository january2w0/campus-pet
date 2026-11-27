package campuspet;

import com.google.gson.Gson;
import java.util.List;

record PostBody(List<Block> blocks) {
    record Block(String text, Table table) {}
    record Table(String caption, List<List<Cell>> rows) {}
    record Cell(String text, int columns, int rows, boolean header) {}

    private static final Gson JSON = new Gson();

    static PostBody fromJson(String value) {
        return value == null || value.isBlank() ? null : JSON.fromJson(value, PostBody.class);
    }

    String toJson() { return JSON.toJson(this); }

    String html() {
        StringBuilder html = new StringBuilder("<html><body>");
        for (Block block : blocks) {
            if (block.table() == null) {
                html.append("<p>").append(escape(block.text())).append("</p>");
                continue;
            }
            Table table = block.table();
            if (!table.caption().isBlank()) html.append("<p><b>").append(escape(table.caption())).append("</b></p>");
            html.append("<table width='100%' border='1' cellspacing='0' cellpadding='6'>");
            for (List<Cell> row : table.rows()) {
                html.append("<tr>");
                for (Cell cell : row) {
                    String tag = cell.header() ? "th" : "td";
                    html.append('<').append(tag).append(" colspan='").append(Math.max(1, cell.columns()))
                            .append("' rowspan='").append(Math.max(1, cell.rows())).append("'>")
                            .append(cell.text().isBlank() ? "&nbsp;" : escape(cell.text()))
                            .append("</").append(tag).append('>');
                }
                html.append("</tr>");
            }
            html.append("</table>");
        }
        return html.append("</body></html>").toString();
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\t", "    ").replace("\u00a0", "&nbsp;")
                .replace("  ", "&nbsp; ").replaceAll("(?m)^ ", "&nbsp;").replace("\n", "<br>");
    }
}
