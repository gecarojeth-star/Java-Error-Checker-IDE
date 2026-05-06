package errors;

import java.util.*;

public class ErrorManager {
    private final List<CodeError> errors = new ArrayList<>();
    private final Set<String>     dedup  = new HashSet<>();

    // Severity is now part of the dedup key so ERROR and WARNING on the
    // same line/col for the same message don't collapse into one entry.
    private void add(String msg, String hint, int line, int col, int start, int end, CodeError.Severity sev) {
        String key = line + ":" + col + ":" + sev.name() + ":" + msg;
        if (!dedup.contains(key)) { dedup.add(key); errors.add(new CodeError(msg, hint, line, col, start, end, sev)); }
    }

    public void addSyntaxError  (String m, String h, int ln, int col, int s, int e) { add(m, h, ln, col, s, e, CodeError.Severity.ERROR); }
    public void addSemanticError(String m, String h, int ln, int col, int s, int e) { add(m, h, ln, col, s, e, CodeError.Severity.ERROR); }
    public void addError        (String m, String h, int ln, int col, int s, int e, CodeError.Severity sv) { add(m, h, ln, col, s, e, sv); }
    public void addWarning      (String m, String h, int ln, int col, int s, int e) { add(m, h, ln, col, s, e, CodeError.Severity.WARNING); }
    public void addInfo         (String m, String h, int ln, int col, int s, int e) { add(m, h, ln, col, s, e, CodeError.Severity.INFO); }
    public void addHint         (String m, String h, int ln, int col, int s, int e) { add(m, h, ln, col, s, e, CodeError.Severity.HINT); }

    public List<CodeError> getErrors() {
        List<CodeError> out = new ArrayList<>(errors);
        Collections.sort(out);
        return out;
    }

    public boolean hasErrors()   { return errors.stream().anyMatch(e -> e.severity == CodeError.Severity.ERROR); }
    public boolean hasIssues()   { return !errors.isEmpty(); }
    public void    clear()       { errors.clear(); dedup.clear(); }

    public int getErrorCount()   { return (int) errors.stream().filter(e -> e.severity == CodeError.Severity.ERROR).count(); }
    public int getWarningCount() { return (int) errors.stream().filter(e -> e.severity == CodeError.Severity.WARNING).count(); }
    public int getInfoCount()    { return (int) errors.stream().filter(e -> e.severity == CodeError.Severity.INFO || e.severity == CodeError.Severity.HINT).count(); }
}