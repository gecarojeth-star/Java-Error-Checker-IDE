package errors;

import java.awt.Color;
import utils.Theme;

public class CodeError implements Comparable<CodeError> {

    public enum Severity {
        ERROR  ("Error", Theme.DANGER_COLOR),
        WARNING("Warn",  Theme.WARNING_COLOR),
        INFO   ("Info",  Theme.TEXT_MUTED),
        HINT   ("Hint",  Theme.CYAN_COLOR);

        public final String label;
        public final Color  color;

        Severity(String label, Color color) { this.label = label; this.color = color; }
    }

    public final String   message, hint;
    public final int      line, column, startOffset, endOffset;
    public final Severity severity;

    public CodeError(String message, String hint,
                     int line, int column,
                     int startOffset, int endOffset,
                     Severity severity) {
        this.message = message; this.hint = hint;
        this.line = line; this.column = column;
        this.startOffset = startOffset; this.endOffset = endOffset;
        this.severity = severity;
    }

    @Override
    public int compareTo(CodeError o) {
        int c = Integer.compare(this.line, o.line);
        return c != 0 ? c : Integer.compare(this.column, o.column);
    }
}