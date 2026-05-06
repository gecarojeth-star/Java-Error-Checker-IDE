package semantics;

import errors.CodeError;
import errors.ErrorManager;
import java.util.*;
import java.util.regex.*;
import lexer.Token;
import lexer.TokenRepository;
import parser.ASTNode;

public class SemanticAnalyzer {
    private final ErrorManager em;
    private final String       source;
    private final List<Token>  tokens;
    private final List<Token>  code;
    private final Set<String>  classFieldNames = new HashSet<>();
    private       String       fileName        = null;

    public SemanticAnalyzer(String source, List<Token> tokens, ASTNode ast, ErrorManager em) {
        this.source = source;
        this.em     = em;
        this.tokens = tokens;
        this.code   = new ArrayList<>();
        for (Token t : tokens)
            if (!t.isComment()
                    && t.type != TokenRepository.TokenType.WHITESPACE
                    && t.type != TokenRepository.TokenType.NEWLINE)
                code.add(t);
    }

    public void setFileName(String name) { this.fileName = name; }

    // =========================================================================
    // Entry point
    // =========================================================================
    public void analyze() {
        if (code.isEmpty()) return;
        // Lexical errors (unterminated literals, illegal chars) are reported
        // directly by JavaLexer — checkLexicalErrors() is intentionally empty.
        checkIllegalCharacters(); 
        checkBracketMatching();
        checkDoubleSemicolon();
        checkMissingSemicolons();
        checkModifierConflicts();
        checkDuplicateVariablesInScope();
        checkClassFieldDuplicates();
        checkDivisionByZero();
        checkReturnVoid();
        checkEmptyBlocks();
        checkTypos();
        checkWrongCaseIdentifier();
        checkStringEquality();
        checkNullToPrimitive();
        checkInfiniteWhileTrue();
        checkEmptyCatchBlocks();
        validateImports();
        checkPublicClassMatchesFilename();
        checkUndeclaredVariables();
        checkTypeMismatch();
        checkDuplicateMethods();
        checkMissingReturn();
        checkUnreachableCode();
        checkUnusedVariables();
    }

    // =========================================================================
    // Illegal characters (characters that cannot appear in Java source outside
    // string/char literals and comments)
    // =========================================================================
private void checkIllegalCharacters() {
    // Every character that may legally appear in Java source *outside*
    // string/char literals and comments.
    final String VALID_PUNCT = "(){}[];,.<>!@_$+-*/%=&|^~?:\"'\\ \t\r\n";

    boolean inLineComment  = false;
    boolean inBlockComment = false;
    boolean inString       = false;
    boolean inChar         = false;
    boolean inTextBlock    = false;

    int line = 1, col = 1;
    char[] src = source.toCharArray();

    for (int i = 0; i < src.length; i++) {
        char c    = src[i];
        char peek = (i + 1 < src.length) ? src[i + 1] : 0;

        // ── maintain line/col ─────────────────────────────────────────
        if (c == '\n') {
            line++;
            col = 1;
            inLineComment = false;          // line comment ends at newline
            continue;
        }

        // ── skip interior of active contexts ─────────────────────────
        if (inLineComment) { col++; continue; }

        if (inBlockComment) {
            if (c == '*' && peek == '/') { inBlockComment = false; i++; col += 2; }
            else col++;
            continue;
        }

        if (inTextBlock) {
            if (c == '"' && peek == '"' && i + 2 < src.length && src[i + 2] == '"') {
                inTextBlock = false; i += 2; col += 3;
            } else if (c == '\\') { i++; col += 2; }   // skip escape
            else col++;
            continue;
        }

        if (inString) {
            if      (c == '\\') { i++; col += 2; }     // skip escape
            else if (c == '"')  { inString = false; col++; }
            else col++;
            continue;
        }

        if (inChar) {
            if      (c == '\\') { i++; col += 2; }
            else if (c == '\'') { inChar = false; col++; }
            else col++;
            continue;
        }

        // ── detect start of new context ───────────────────────────────
        if (c == '/' && peek == '/') { inLineComment = true;  i++; col += 2; continue; }
        if (c == '/' && peek == '*') { inBlockComment = true; i++; col += 2; continue; }
        if (c == '"' && peek == '"' && i + 2 < src.length && src[i + 2] == '"') {
            inTextBlock = true; i += 2; col += 3; continue;
        }
        if (c == '"')  { inString = true; col++; continue; }
        if (c == '\'') { inChar   = true; col++; continue; }

        // ── check legality ────────────────────────────────────────────
        if (!Character.isLetterOrDigit(c) && VALID_PUNCT.indexOf(c) < 0) {
            em.addSyntaxError(
                "Illegal character: '" + c + "' (U+" + String.format("%04X", (int) c) + ")",
                "Remove this character; it is not valid Java source",
                line, col, i, i + 1);
        }
        col++;
    }
}

    // =========================================================================
    // Bracket matching
    // =========================================================================
    private void checkBracketMatching() {
        Stack<Token> stack = new Stack<>();
        for (Token t : code) {
            switch (t.type) {
                case LBRACE: case LPAREN: case LBRACKET: stack.push(t); break;
                case RBRACE: case RPAREN: case RBRACKET:
                    if (stack.isEmpty()) {
                        em.addSyntaxError("Unmatched closing '" + t.value + "'",
                            "Remove or add opening '" + mirror(t.value) + "'",
                            t.line, t.column, t.startOffset, t.endOffset);
                    } else {
                        Token open = stack.pop();
                        if (!isPair(open, t))
                            em.addSyntaxError(
                                "Mismatched brackets: '" + open.value + "' closed by '" + t.value + "'",
                                "Replace with '" + closingOf(open) + "'",
                                t.line, t.column, t.startOffset, t.endOffset);
                    }
                    break;
                default: break;
            }
        }
        while (!stack.isEmpty()) {
            Token open = stack.pop();
            em.addSyntaxError("Unclosed '" + open.value + "'",
                "Add closing '" + closingOf(open) + "'",
                open.line, open.column, open.startOffset, open.endOffset);
        }
    }

    private String  mirror(String close)   { return close.equals("}") ? "{" : close.equals(")") ? "(" : "["; }
    private String  closingOf(Token open)  { return open.type == TokenRepository.TokenType.LBRACE ? "}" : open.type == TokenRepository.TokenType.LPAREN ? ")" : "]"; }
    private boolean isPair(Token open, Token close) {
        return (open.type == TokenRepository.TokenType.LBRACE   && close.type == TokenRepository.TokenType.RBRACE)
            || (open.type == TokenRepository.TokenType.LPAREN   && close.type == TokenRepository.TokenType.RPAREN)
            || (open.type == TokenRepository.TokenType.LBRACKET && close.type == TokenRepository.TokenType.RBRACKET);
    }

    // =========================================================================
    // Double semicolon  ;;
    // =========================================================================
    private void checkDoubleSemicolon() {
        int parenDepth = 0;
        boolean inFor  = false;
        for (int i = 0; i < code.size(); i++) {
            Token t = code.get(i);
            if (t.type == TokenRepository.TokenType.FOR)   inFor = true;
            if (t.type == TokenRepository.TokenType.LPAREN) parenDepth++;
            if (t.type == TokenRepository.TokenType.RPAREN) {
                parenDepth--;
                if (parenDepth <= 0) { parenDepth = 0; inFor = false; }
            }
            if (t.type == TokenRepository.TokenType.SEMICOLON
                    && i + 1 < code.size()
                    && code.get(i+1).type == TokenRepository.TokenType.SEMICOLON
                    && !(inFor && parenDepth > 0)) {
                Token second = code.get(i + 1);
                em.addSyntaxError(
                    "Duplicate semicolon (;;) on line " + second.line,
                    "Remove the extra semicolon",
                    second.line, second.column, second.startOffset, second.endOffset);
            }
        }
    }

    // =========================================================================
    // Missing semicolons — token-pair heuristic
    // =========================================================================
    private void checkMissingSemicolons() {
        int braceDepth = 0;
        int parenDepth = 0;
        for (int i = 0; i + 1 < code.size(); i++) {
            Token cur  = code.get(i);
            Token next = code.get(i + 1);

            if (cur.type == TokenRepository.TokenType.LBRACE) { braceDepth++; continue; }
            if (cur.type == TokenRepository.TokenType.RBRACE) { braceDepth--; continue; }
            if (cur.type == TokenRepository.TokenType.LPAREN) { parenDepth++; continue; }
            if (cur.type == TokenRepository.TokenType.RPAREN) { if (parenDepth > 0) parenDepth--; }

            if (braceDepth < 1 || parenDepth > 0) continue;

            boolean isStatementEnd = false;
            switch (cur.type) {
                case INTEGER_LITERAL: case LONG_LITERAL: case FLOAT_LITERAL:
                case DOUBLE_LITERAL:  case STRING_LITERAL: case CHAR_LITERAL:
                case NULL: case TRUE: case FALSE:
                case RPAREN: case RBRACKET:
                case PLUS_PLUS: case MINUS_MINUS:
                case RETURN: case BREAK: case CONTINUE: case THROW:
                    isStatementEnd = true;
                    break;
                case IDENTIFIER: case TYPE_IDENTIFIER:
                    if (next.type != TokenRepository.TokenType.IDENTIFIER
                            && next.type != TokenRepository.TokenType.TYPE_IDENTIFIER
                            && next.type != TokenRepository.TokenType.LPAREN
                            && next.type != TokenRepository.TokenType.DOT
                            && !next.isModifier()
                            && !next.isType())
                        isStatementEnd = true;
                    break;
                default: break;
            }

            if (!isStatementEnd) continue;

            boolean isContinuation =
                next.type == TokenRepository.TokenType.SEMICOLON   ||
                next.type == TokenRepository.TokenType.DOT         ||
                next.type == TokenRepository.TokenType.COMMA       ||
                next.type == TokenRepository.TokenType.RPAREN      ||
                next.type == TokenRepository.TokenType.RBRACKET    ||
                next.type == TokenRepository.TokenType.LBRACKET    ||
                next.type == TokenRepository.TokenType.LBRACE      ||
                next.type == TokenRepository.TokenType.LPAREN      ||
                next.type == TokenRepository.TokenType.PLUS_PLUS   ||
                next.type == TokenRepository.TokenType.MINUS_MINUS ||
                next.type == TokenRepository.TokenType.COLON       ||
                next.type == TokenRepository.TokenType.QUESTION    ||
                next.isOperator();

            if (isContinuation) continue;

            if (next.type == TokenRepository.TokenType.ELSE    ||
                next.type == TokenRepository.TokenType.CATCH   ||
                next.type == TokenRepository.TokenType.FINALLY ||
                next.type == TokenRepository.TokenType.WHILE   ||
                next.type == TokenRepository.TokenType.CASE    ||
                next.type == TokenRepository.TokenType.DEFAULT) continue;

            if (next.isModifier() || next.isType() ||
                next.type == TokenRepository.TokenType.CLASS     ||
                next.type == TokenRepository.TokenType.INTERFACE ||
                next.type == TokenRepository.TokenType.ENUM      ||
                next.type == TokenRepository.TokenType.AT) continue;

            // Two consecutive literals means an illegal char was consumed between
            // them — that error is already reported by the lexer; suppress this one.
            if (cur.isLiteral() && next.isLiteral()) continue;

            em.addSyntaxError(
                "Missing semicolon after '" + cur.value + "'",
                "Add ';' at the end of the statement on line " + cur.line,
                cur.line, cur.column, cur.startOffset, cur.endOffset);

            }
    }

    // =========================================================================
    // Modifier conflicts
    // =========================================================================
    private void checkModifierConflicts() {
        for (int i = 0; i < code.size(); i++) {
            Token t = code.get(i);
            if (t.type == TokenRepository.TokenType.ABSTRACT) {
                for (int j = i+1; j < Math.min(i+12, code.size()); j++) {
                    TokenRepository.TokenType jt = code.get(j).type;
                    if (jt == TokenRepository.TokenType.FINAL) {
                        em.addSemanticError("Conflicting modifiers: 'abstract' and 'final'", "Remove one",
                            code.get(j).line, code.get(j).column, code.get(j).startOffset, code.get(j).endOffset);
                        break;
                    }
                    if (jt == TokenRepository.TokenType.IDENTIFIER || jt == TokenRepository.TokenType.LBRACE) break;
                }
                for (int j = i+1; j < Math.min(i+12, code.size()); j++) {
                    TokenRepository.TokenType jt = code.get(j).type;
                    if (jt == TokenRepository.TokenType.STATIC) {
                        em.addSemanticError("Conflicting modifiers: 'abstract' and 'static'", "Remove one",
                            code.get(j).line, code.get(j).column, code.get(j).startOffset, code.get(j).endOffset);
                        break;
                    }
                    if (jt == TokenRepository.TokenType.IDENTIFIER || jt == TokenRepository.TokenType.LBRACE) break;
                }
            }
        }
    }

    // =========================================================================
    // Duplicate local variables in scope
    // =========================================================================
    private void checkDuplicateVariablesInScope() {
        List<Set<String>> scopeVars = new ArrayList<>();
        scopeVars.add(new HashSet<>());
        int depth = 0, paren = 0;
        for (int i = 0; i < code.size(); i++) {
            Token t = code.get(i);
            if      (t.type == TokenRepository.TokenType.LBRACE) { depth++; scopeVars.add(new HashSet<>()); }
            else if (t.type == TokenRepository.TokenType.RBRACE) { if (depth > 0) { scopeVars.remove(depth); depth--; } }
            else if (t.type == TokenRepository.TokenType.LPAREN) paren++;
            else if (t.type == TokenRepository.TokenType.RPAREN) { if (paren > 0) paren--; }

            if (depth < 2 || paren > 0) continue;
            if (t.isType() && i + 2 < code.size()) {
                Token next = code.get(i + 1);
                if (next.type == TokenRepository.TokenType.IDENTIFIER) {
                    TokenRepository.TokenType after = code.get(i + 2).type;
                    boolean isDecl = after == TokenRepository.TokenType.EQUAL
                        || after == TokenRepository.TokenType.SEMICOLON
                        || after == TokenRepository.TokenType.COMMA
                        || after == TokenRepository.TokenType.RPAREN
                        || after == TokenRepository.TokenType.LBRACKET;
                    if (isDecl && depth < scopeVars.size()) {
                        String name = next.value;
                        Set<String> cur = scopeVars.get(depth);
                        if (cur.contains(name))
                            em.addSemanticError("Duplicate variable '" + name + "' in the same scope",
                                "Rename this variable or reuse the existing one",
                                next.line, next.column, next.startOffset, next.endOffset);
                        else cur.add(name);
                    }
                }
            }
        }
    }

    // =========================================================================
    // Duplicate class fields
    // =========================================================================
    private void checkClassFieldDuplicates() {
        int depth = 0, paren = 0;
        for (int i = 0; i < code.size(); i++) {
            Token t = code.get(i);
            if      (t.type == TokenRepository.TokenType.LBRACE) { if (depth == 0) classFieldNames.clear(); depth++; }
            else if (t.type == TokenRepository.TokenType.RBRACE) { if (depth > 0) depth--; }
            else if (t.type == TokenRepository.TokenType.LPAREN) paren++;
            else if (t.type == TokenRepository.TokenType.RPAREN) { if (paren > 0) paren--; }

            if (depth != 1 || paren > 0) continue;
            if (t.isType() && i + 1 < code.size()) {
                Token next = code.get(i + 1);
                if (next.type == TokenRepository.TokenType.IDENTIFIER && i + 2 < code.size()) {
                    TokenRepository.TokenType after = code.get(i + 2).type;
                    boolean isDecl = after == TokenRepository.TokenType.EQUAL
                        || after == TokenRepository.TokenType.SEMICOLON
                        || after == TokenRepository.TokenType.COMMA;
                    if (isDecl) {
                        String name = next.value;
                        if (classFieldNames.contains(name))
                            em.addSemanticError("Duplicate field '" + name + "'", "Rename one of the fields",
                                next.line, next.column, next.startOffset, next.endOffset);
                        else classFieldNames.add(name);
                    }
                }
            }
        }
    }

    // =========================================================================
    // Division by zero
    // =========================================================================
    private void checkDivisionByZero() {
        for (int i = 0; i + 1 < code.size(); i++) {
            if (code.get(i).type == TokenRepository.TokenType.SLASH) {
                Token divisor = code.get(i + 1);
                boolean isZero = false;
                if (divisor.type == TokenRepository.TokenType.INTEGER_LITERAL)
                    isZero = divisor.value.replace("_", "").equals("0");
                else if (divisor.type == TokenRepository.TokenType.DOUBLE_LITERAL
                      || divisor.type == TokenRepository.TokenType.FLOAT_LITERAL) {
                    try { isZero = Double.parseDouble(divisor.value.replaceAll("[fFdDlL]", "")) == 0.0; }
                    catch (NumberFormatException ignored) {}
                }
                if (isZero)
                    em.addWarning("Division by zero", "Will throw ArithmeticException at runtime",
                        divisor.line, divisor.column, divisor.startOffset, divisor.endOffset);
            }
        }
    }

    // =========================================================================
    // return void
    // =========================================================================
    private void checkReturnVoid() {
        for (int i = 0; i + 1 < code.size(); i++) {
            if (code.get(i).type == TokenRepository.TokenType.RETURN
                    && code.get(i+1).type == TokenRepository.TokenType.VOID)
                em.addSemanticError("Cannot use 'void' as a return value",
                    "Use  return;  (with no value)",
                    code.get(i+1).line, code.get(i+1).column,
                    code.get(i).startOffset, code.get(i+1).endOffset);
        }
    }

    // =========================================================================
    // Empty blocks
    // =========================================================================
    private void checkEmptyBlocks() {
        for (int i = 0; i + 1 < code.size(); i++) {
            if (code.get(i).type == TokenRepository.TokenType.LBRACE
                    && code.get(i+1).type == TokenRepository.TokenType.RBRACE) {
                if (i > 0 && (code.get(i-1).type == TokenRepository.TokenType.RPAREN
                        || code.get(i-1).type == TokenRepository.TokenType.COMMA
                        || code.get(i-1).type == TokenRepository.TokenType.EQUAL
                        || code.get(i-1).type == TokenRepository.TokenType.NEW)) continue;
                em.addInfo("Empty block detected",
                    "Consider adding code or a comment inside, e.g.  { /* intentionally empty */ }",
                    code.get(i).line, code.get(i).column,
                    code.get(i).startOffset, code.get(i+1).endOffset);
            }
        }
    }

    // =========================================================================
    // Typo detection
    // =========================================================================
    private void checkTypos() {
        Set<String> dict = new HashSet<>(TokenRepository.getAllKeywords());
        dict.addAll(TokenRepository.BUILTIN_TYPES);
        dict.addAll(Arrays.asList(
            "i","j","k","x","y","z","n","s","c","m","v","p","q","r","a","b","d","e","f","g","h",
            "name","index","count","value","data","result","message","file","path","list","map","set","key",
            "entry","output","input","number","size","length","position","state","buffer","source","target",
            "element","item","flag","ignored","ignore","unused"));

        // Build lowercase lookup for wrong-case check guard
        Set<String> dictLower = new HashSet<>();
        for (String word : dict) dictLower.add(word.toLowerCase());

        Map<String, Integer> freq = new HashMap<>();
        for (Token t : code)
            if (t.type == TokenRepository.TokenType.IDENTIFIER) freq.merge(t.value, 1, Integer::sum);
        for (Map.Entry<String, Integer> e : freq.entrySet())
            if (e.getValue() > 1) dict.add(e.getKey());

        for (int i = 0; i < code.size(); i++) {
            Token t = code.get(i);
            if (t.type != TokenRepository.TokenType.IDENTIFIER) continue;
            if (dict.contains(t.value) || freq.getOrDefault(t.value, 0) > 1) continue;
            if (t.value.length() < 5 || t.value.toUpperCase().equals(t.value)) continue;
            if (i + 1 < code.size() && (code.get(i+1).type == TokenRepository.TokenType.LPAREN
                    || code.get(i+1).type == TokenRepository.TokenType.DOT)) continue;
            if (dictLower.contains(t.value.toLowerCase())) continue; // handled by wrong-case check

            String closest = null; int minDist = Integer.MAX_VALUE;
            for (String word : dict) {
                if (Math.abs(word.length() - t.value.length()) > 2) continue;
                int dist = levenshtein(t.value, word);
                if (dist < minDist) { minDist = dist; closest = word; }
            }
            if (closest != null && minDist == 1)
                em.addWarning("Possible typo: '" + t.value + "'", "Did you mean '" + closest + "'?",
                    t.line, t.column, t.startOffset, t.endOffset);
        }
    }

    private int levenshtein(String a, String b) {
        int[] costs = new int[b.length() + 1];
        for (int j = 0; j < costs.length; j++) costs[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            costs[0] = i; int nw = i - 1;
            for (int j = 1; j <= b.length(); j++) {
                int cj = Math.min(1 + Math.min(costs[j], costs[j-1]),
                                  a.charAt(i-1) == b.charAt(j-1) ? nw : nw + 1);
                nw = costs[j]; costs[j] = cj;
            }
        }
        return costs[b.length()];
    }

    // =========================================================================
    // Wrong-case identifier  (PUBLIC instead of public, STRING instead of String)
    // =========================================================================
    private void checkWrongCaseIdentifier() {
        Map<String, String> lowerToCorrect = new HashMap<>();
        for (String kw : TokenRepository.getAllKeywords())
            lowerToCorrect.put(kw.toLowerCase(), kw);
        for (String type : TokenRepository.BUILTIN_TYPES)
            lowerToCorrect.putIfAbsent(type.toLowerCase(), type);

        for (Token t : code) {
            if (t.type != TokenRepository.TokenType.IDENTIFIER) continue;
            String lower = t.value.toLowerCase();
            if (!lowerToCorrect.containsKey(lower)) continue;
            String correct = lowerToCorrect.get(lower);
            if (t.value.equals(correct)) continue;
            em.addSemanticError(
                "'" + t.value + "' is not defined — did you mean '" + correct + "'?",
                "Java is case-sensitive. Use '" + correct + "' with the correct capitalisation",
                t.line, t.column, t.startOffset, t.endOffset);
        }
    }

    // =========================================================================
    // String compared with == / !=
    // =========================================================================
    private void checkStringEquality() {
        for (int i = 1; i + 1 < code.size(); i++) {
            if (code.get(i).type == TokenRepository.TokenType.EQUAL_EQUAL
                    || code.get(i).type == TokenRepository.TokenType.NOT_EQUAL) {
                if (code.get(i+1).type == TokenRepository.TokenType.STRING_LITERAL)
                    em.addWarning("Comparing String with '==' or '!=' may give unexpected results",
                        "Use .equals() instead",
                        code.get(i).line, code.get(i).column,
                        code.get(i).startOffset, code.get(i).endOffset);
            }
        }
    }

    // =========================================================================
    // null assigned to primitive
    // =========================================================================
    private void checkNullToPrimitive() {
        Set<String> primitives = new HashSet<>(
            Arrays.asList("byte","short","int","long","float","double","boolean","char"));
        for (int i = 1; i + 2 < code.size(); i++) {
            if (code.get(i).type == TokenRepository.TokenType.EQUAL
                    && code.get(i-1).type == TokenRepository.TokenType.IDENTIFIER) {
                Token typeTok = i - 2 >= 0 ? code.get(i-2) : null;
                if (typeTok != null && primitives.contains(typeTok.value)
                        && code.get(i+1).type == TokenRepository.TokenType.NULL)
                    em.addError("Cannot assign null to primitive type '" + typeTok.value + "'",
                        "Use a default value instead (e.g. 0)",
                        code.get(i+1).line, code.get(i+1).column,
                        code.get(i+1).startOffset, code.get(i+1).endOffset,
                        CodeError.Severity.ERROR);
            }
        }
    }

    // =========================================================================
    // Infinite while(true) without break/return
    // =========================================================================
    private void checkInfiniteWhileTrue() {
        for (int i = 0; i + 3 < code.size(); i++) {
            if (code.get(i).value.equals("while")
                    && code.get(i+1).type == TokenRepository.TokenType.LPAREN
                    && code.get(i+2).value.equals("true")
                    && code.get(i+3).type == TokenRepository.TokenType.RPAREN) {
                int j = i + 4;
                if (j < code.size() && code.get(j).type == TokenRepository.TokenType.LBRACE) {
                    int depth = 1, k = j + 1; boolean hasExit = false;
                    while (k < code.size() && depth > 0) {
                        if      (code.get(k).type == TokenRepository.TokenType.LBRACE) depth++;
                        else if (code.get(k).type == TokenRepository.TokenType.RBRACE) depth--;
                        else if (code.get(k).value.equals("break")
                              || code.get(k).value.equals("return")) { hasExit = true; break; }
                        k++;
                    }
                    if (!hasExit)
                        em.addWarning(
                            "Possible infinite loop: 'while(true)' with no break or return inside",
                            "Add a break or return to exit the loop",
                            code.get(i).line, code.get(i).column,
                            code.get(i).startOffset, code.get(i).endOffset);
                }
            }
        }
    }

    // =========================================================================
    // Empty catch blocks
    // =========================================================================
    private void checkEmptyCatchBlocks() {
        for (int i = 0; i + 1 < code.size(); i++) {
            if (code.get(i).value.equals("catch")
                    && code.get(i+1).type == TokenRepository.TokenType.LPAREN) {
                int j = i + 1;
                while (j < code.size() && code.get(j).type != TokenRepository.TokenType.RPAREN) j++;
                j++;
                if (j < code.size() && code.get(j).type == TokenRepository.TokenType.LBRACE
                        && j + 1 < code.size()
                        && code.get(j+1).type == TokenRepository.TokenType.RBRACE) {
                    int nameIdx = j - 2;
                    if (nameIdx > i && code.get(nameIdx).type == TokenRepository.TokenType.IDENTIFIER) {
                        String name = code.get(nameIdx).value;
                        if (name.equals("ignored") || name.equals("ignore") || name.equals("unused")) continue;
                    }
                    em.addWarning("Empty catch block — exception is silently swallowed",
                        "Log the exception or handle it explicitly",
                        code.get(j).line, code.get(j).column,
                        code.get(j).startOffset, code.get(j+1).endOffset);
                }
            }
        }
    }

    // =========================================================================
    // Import validation
    // =========================================================================
    private void validateImports() {
        Pattern good   = Pattern.compile(
            "^import\\s+(static\\s+)?([a-zA-Z_$][a-zA-Z0-9_$]*)(\\.[a-zA-Z_$*][a-zA-Z0-9_$]*)*\\s*;$");
        Pattern noSemi = Pattern.compile("^import\\s+[a-zA-Z0-9_.*]+\\s*$");
        String[] srcLines = source.split("\n", -1);
        for (int i = 0; i < srcLines.length; i++) {
            String ln = srcLines[i].trim();
            if (!ln.startsWith("import ")) continue;
            int lineNum = i + 1;
            int approxOffset = 0;
            for (int k = 0; k < i; k++) approxOffset += srcLines[k].length() + 1;
            if (noSemi.matcher(ln).matches()) {
                em.addSyntaxError("Import statement missing semicolon: " + ln,
                    "Add ';' at the end of the import statement",
                    lineNum, 1, approxOffset, approxOffset + ln.length());
                continue;
            }
            if (!good.matcher(ln).matches()) {
                em.addWarning("Malformed import statement: " + ln,
                    "Import must be of the form: import [static] package.Class[.*];",
                    lineNum, 1, approxOffset, approxOffset + ln.length());
                continue;
            }
            if (ln.endsWith(".*;")) {
                em.addHint("Wildcard import used: " + ln,
                    "Prefer explicit imports to improve readability and avoid name clashes",
                    lineNum, 1, approxOffset, approxOffset + ln.length());
            }
        }
    }

    // =========================================================================
    // Public class name must match filename
    // =========================================================================
    private void checkPublicClassMatchesFilename() {
        if (fileName == null || fileName.isEmpty()) return;
        String base = fileName.endsWith(".java")
            ? fileName.substring(0, fileName.length() - 5)
            : fileName;
        for (int i = 0; i + 1 < code.size(); i++) {
            Token t = code.get(i);
            if (t.type != TokenRepository.TokenType.PUBLIC) continue;
            int j = i + 1;
            while (j < code.size() && code.get(j).isModifier()) j++;
            if (j >= code.size()) continue;
            TokenRepository.TokenType kind = code.get(j).type;
            if (kind != TokenRepository.TokenType.CLASS
                    && kind != TokenRepository.TokenType.INTERFACE
                    && kind != TokenRepository.TokenType.ENUM) continue;
            j++;
            if (j >= code.size()) continue;
            Token nameTok = code.get(j);
            if (nameTok.type != TokenRepository.TokenType.IDENTIFIER
                    && nameTok.type != TokenRepository.TokenType.TYPE_IDENTIFIER) continue;
            if (!nameTok.value.equals(base)) {
                em.addSemanticError(
                    "Public class '" + nameTok.value + "' must match filename '" + base + ".java'",
                    "Rename the file to '" + nameTok.value + ".java' or rename the class to '" + base + "'",
                    nameTok.line, nameTok.column, nameTok.startOffset, nameTok.endOffset);
            }
            break;
        }
    }

    // =========================================================================
    // Undeclared variables (best-effort heuristic)
    // =========================================================================
    private void checkUndeclaredVariables() {
        // Pass 1 – collect all declarations into scope lists
        List<Set<String>> scopeVars = new ArrayList<>();
        scopeVars.add(new HashSet<>());
        scopeVars.get(0).addAll(TokenRepository.SAFE_IDENTIFIERS);
        int depth = 0, paren = 0;
        for (int i = 0; i < code.size(); i++) {
            Token t = code.get(i);
            if (t.type == TokenRepository.TokenType.LBRACE) {
                depth++;
                if (depth >= scopeVars.size()) scopeVars.add(new HashSet<>());
            } else if (t.type == TokenRepository.TokenType.RBRACE) {
                if (depth > 0) depth--;
            } else if (t.type == TokenRepository.TokenType.LPAREN) {
                paren++;
            } else if (t.type == TokenRepository.TokenType.RPAREN) {
                if (paren > 0) paren--;
            }
            if (depth < 2 && paren > 0) continue;
            if (t.isType() && i + 1 < code.size()) {
                Token next = code.get(i + 1);
                if (next.type == TokenRepository.TokenType.IDENTIFIER && i + 2 < code.size()) {
                    Token after = code.get(i + 2);
                    if (after.type == TokenRepository.TokenType.EQUAL
                            || after.type == TokenRepository.TokenType.SEMICOLON
                            || after.type == TokenRepository.TokenType.COMMA
                            || after.type == TokenRepository.TokenType.LBRACKET) {
                        if (depth < scopeVars.size()) scopeVars.get(depth).add(next.value);
                    }
                }
            }
            if (t.type == TokenRepository.TokenType.FOR && i + 4 < code.size()
                    && code.get(i+1).type == TokenRepository.TokenType.LPAREN) {
                int j = i + 2;
                if (j < code.size() && code.get(j).isType()
                        && j + 1 < code.size()
                        && code.get(j+1).type == TokenRepository.TokenType.IDENTIFIER) {
                    if (depth < scopeVars.size()) scopeVars.get(depth).add(code.get(j+1).value);
                }
            }
        }

        // Pass 2 – check usages
depth = 0;
for (int i = 0; i < code.size(); i++) {
    Token t = code.get(i);
    if      (t.type == TokenRepository.TokenType.LBRACE) depth++;
    else if (t.type == TokenRepository.TokenType.RBRACE) { if (depth > 0) depth--; }
    if (t.type != TokenRepository.TokenType.IDENTIFIER) continue;
    if (i > 0 && code.get(i-1).isType()) continue;
    if (TokenRepository.isJavaKeyword(t.value)) continue;
    if (i+1 < code.size() && code.get(i+1).type == TokenRepository.TokenType.LPAREN) continue;
    if (i > 0 && code.get(i-1).type == TokenRepository.TokenType.DOT) continue;
    if (i+1 < code.size() && code.get(i+1).type == TokenRepository.TokenType.DOT) continue;

    // skip declaration-position identifiers
    if (i > 0) {
        TokenRepository.TokenType prev = code.get(i-1).type;
        if (prev == TokenRepository.TokenType.CLASS
         || prev == TokenRepository.TokenType.INTERFACE
         || prev == TokenRepository.TokenType.ENUM
         || prev == TokenRepository.TokenType.NEW
         || prev == TokenRepository.TokenType.AT
         || prev == TokenRepository.TokenType.PUBLIC
         || prev == TokenRepository.TokenType.EXTENDS
         || prev == TokenRepository.TokenType.IMPLEMENTS
         || prev == TokenRepository.TokenType.THROWS) continue;
    }
    // skip identifiers followed by tokens that indicate this is a declaration
    if (i+1 < code.size()) {
        TokenRepository.TokenType next = code.get(i+1).type;
        if (next == TokenRepository.TokenType.LESS_THAN
         || next == TokenRepository.TokenType.IDENTIFIER
         || next == TokenRepository.TokenType.TYPE_IDENTIFIER
         || next == TokenRepository.TokenType.LBRACE
         || next == TokenRepository.TokenType.IMPLEMENTS
         || next == TokenRepository.TokenType.EXTENDS) continue;
    }
    // class-level identifiers at depth 0 are always declarations
    if (depth == 0) continue;

    boolean declared = false;
    for (int d = Math.min(depth, scopeVars.size()-1); d >= 0; d--) {
        if (scopeVars.get(d).contains(t.value)) { declared = true; break; }
    }
    if (!declared)
        em.addSemanticError(
            "'" + t.value + "' cannot be resolved to a variable",
            "Declare '" + t.value + "' before using it, or check for typos",
            t.line, t.column, t.startOffset, t.endOffset);
}
    }

    // =========================================================================
    // Type mismatch (basic heuristics)
    // =========================================================================
    private void checkTypeMismatch() {
        Set<String> numericTypes = new HashSet<>(
            Arrays.asList("byte","short","int","long","float","double"));
        for (int i = 0; i + 3 < code.size(); i++) {
            Token t = code.get(i);
            if (!t.isType()) continue;
            Token varName = code.get(i+1);
            Token equals  = code.get(i+2);
            Token value   = code.get(i+3);
            if (varName.type != TokenRepository.TokenType.IDENTIFIER
                    || equals.type != TokenRepository.TokenType.EQUAL) continue;
            String typeName = t.value;
            if (numericTypes.contains(typeName) && value.type == TokenRepository.TokenType.STRING_LITERAL)
                em.addSemanticError("Type mismatch: cannot convert String to " + typeName,
                    "Use a " + typeName + " value or parse the string with Integer.parseInt()",
                    value.line, value.column, value.startOffset, value.endOffset);
            if (numericTypes.contains(typeName)
                    && (value.type == TokenRepository.TokenType.TRUE
                     || value.type == TokenRepository.TokenType.FALSE))
                em.addSemanticError("Type mismatch: cannot convert boolean to " + typeName,
                    "Use a " + typeName + " value instead of true/false",
                    value.line, value.column, value.startOffset, value.endOffset);
            if (typeName.equals("char") && value.type == TokenRepository.TokenType.STRING_LITERAL)
                em.addSemanticError("Type mismatch: cannot convert String to char",
                    "Use single quotes for char literals: 'A' instead of \"A\"",
                    value.line, value.column, value.startOffset, value.endOffset);
            if ((numericTypes.contains(typeName) || typeName.equals("boolean") || typeName.equals("char"))
                    && value.type == TokenRepository.TokenType.NULL)
                em.addSemanticError("Type mismatch: cannot assign null to primitive type " + typeName,
                    "Use a default value instead (0, false, or '\\0')",
                    value.line, value.column, value.startOffset, value.endOffset);
        }
    }

    // =========================================================================
    // Duplicate methods
    // =========================================================================
    private void checkDuplicateMethods() {
    Map<String, Integer> seen = new LinkedHashMap<>();
    Set<Integer> processedNameIndices = new HashSet<>();   // ← NEW
    int depth = 0;
    for (int i = 0; i + 3 < code.size(); i++) {
        Token t = code.get(i);
        if (t.type == TokenRepository.TokenType.LBRACE) { depth++; continue; }
        if (t.type == TokenRepository.TokenType.RBRACE) { if (depth > 0) depth--; continue; }
        if (depth > 2) continue;
        if (!t.isModifier() && !t.isType() && t.type != TokenRepository.TokenType.VOID) continue;
        int nameIdx = -1;
        for (int j = i+1; j < Math.min(i+5, code.size()); j++) {
            if (code.get(j).type == TokenRepository.TokenType.IDENTIFIER
                    && j+1 < code.size()
                    && code.get(j+1).type == TokenRepository.TokenType.LPAREN) {
                nameIdx = j; break;
            }
        }
        if (nameIdx == -1) continue;
        if (processedNameIndices.contains(nameIdx)) continue;  // ← NEW: skip if already seen this exact token
        processedNameIndices.add(nameIdx);                     // ← NEW
        String key = code.get(nameIdx).value + "(" + buildMethodSignature(nameIdx+1) + ")";
        if (seen.containsKey(key)) {
            Token nt = code.get(nameIdx);
            em.addSemanticError("Duplicate method: '" + key + "' is already defined",
                "Rename one of the methods or change the parameter list",
                nt.line, nt.column, nt.startOffset, nt.endOffset);
        } else {
            seen.put(key, nameIdx);
        }
    }
}
    

    private String buildMethodSignature(int startIdx) {
    StringBuilder sig = new StringBuilder();
    int parenCount = 1;
    boolean expectType = true;
    for (int j = startIdx + 1; j < code.size() && parenCount > 0; j++) {
        Token t = code.get(j);
        if (t.type == TokenRepository.TokenType.LPAREN) {
            parenCount++;
        } else if (t.type == TokenRepository.TokenType.RPAREN) {
            parenCount--;
            if (parenCount == 0) break;
        } else if (t.type == TokenRepository.TokenType.COMMA) {
            expectType = true;
            continue;
        }
        if (parenCount > 0 && expectType
                && (t.isType()
                 || t.type == TokenRepository.TokenType.TYPE_IDENTIFIER
                 || t.type == TokenRepository.TokenType.IDENTIFIER)) {
            sig.append(t.value).append(",");
            expectType = false;
        }
    }
    return sig.toString().replaceAll(",$", "");
}

    // =========================================================================
    // Missing return statement in non-void methods
    // =========================================================================
    private void checkMissingReturn() {
        for (int i = 0; i + 2 < code.size(); i++) {
            Token t = code.get(i);
            if ((!t.isType() && t.type != TokenRepository.TokenType.TYPE_IDENTIFIER)
                    || t.type == TokenRepository.TokenType.VOID) continue;
            if (code.get(i+1).type != TokenRepository.TokenType.IDENTIFIER
                    || code.get(i+2).type != TokenRepository.TokenType.LPAREN) continue;

            int bodyStart = -1;
            for (int j = i+2; j < code.size(); j++) {
                if (code.get(j).type == TokenRepository.TokenType.LBRACE) { bodyStart = j; break; }
                if (code.get(j).type == TokenRepository.TokenType.SEMICOLON) break;
            }
            if (bodyStart == -1) continue;

            int depth = 1; boolean hasReturn = false;
            for (int j = bodyStart+1; j < code.size(); j++) {
                if      (code.get(j).type == TokenRepository.TokenType.LBRACE) depth++;
                else if (code.get(j).type == TokenRepository.TokenType.RBRACE) {
                    depth--;
                    if (depth == 0) {
                        if (!hasReturn)
                            em.addSemanticError(
                                "Missing return statement in method '" + code.get(i+1).value + "'",
                                "Add a return statement with a value of type '" + t.value + "'",
                                t.line, t.column, t.startOffset, code.get(j).endOffset);
                        break;
                    }
                } else if (code.get(j).type == TokenRepository.TokenType.RETURN) {
                    hasReturn = true;
                }
            }
        }
    }

    // =========================================================================
    // Unreachable code
    // =========================================================================
    private void checkUnreachableCode() {
        int depth = 0;
        boolean afterJump = false;
        for (int i = 0; i < code.size(); i++) {
            Token t = code.get(i);
            if (t.type == TokenRepository.TokenType.LBRACE) { depth++; afterJump = false; continue; }
            if (t.type == TokenRepository.TokenType.RBRACE) { if (depth > 0) depth--; afterJump = false; continue; }
            if (t.type == TokenRepository.TokenType.SEMICOLON && afterJump) continue;
            if (t.type == TokenRepository.TokenType.RETURN
                    || t.type == TokenRepository.TokenType.BREAK
                    || t.type == TokenRepository.TokenType.CONTINUE
                    || t.type == TokenRepository.TokenType.THROW) {
                afterJump = true; continue;
            }
            if (afterJump
                    && t.type != TokenRepository.TokenType.RBRACE
                    && t.type != TokenRepository.TokenType.CASE
                    && t.type != TokenRepository.TokenType.DEFAULT
                    && t.type != TokenRepository.TokenType.CATCH
                    && t.type != TokenRepository.TokenType.FINALLY) {
                em.addWarning("Unreachable code",
                    "This code will never execute because of an unconditional jump before it",
                    t.line, t.column, t.startOffset, t.endOffset);
                afterJump = false;
            }
        }
    }

    // =========================================================================
    // Unused variables
    // =========================================================================
    private void checkUnusedVariables() {
        Map<String, Token> declarations = new LinkedHashMap<>();
        Set<String>        used         = new HashSet<>();
        int depth = 0;
        for (int i = 0; i < code.size(); i++) {
            Token t = code.get(i);
            if      (t.type == TokenRepository.TokenType.LBRACE) depth++;
            else if (t.type == TokenRepository.TokenType.RBRACE) { if (depth > 0) depth--; }
            if (t.type == TokenRepository.TokenType.IDENTIFIER) used.add(t.value + "_" + depth);
            if (depth >= 2 && t.isType() && i+1 < code.size()) {
                Token next = code.get(i+1);
                if (next.type == TokenRepository.TokenType.IDENTIFIER && i+2 < code.size()) {
                    TokenRepository.TokenType after = code.get(i+2).type;
                    if (after == TokenRepository.TokenType.EQUAL
                            || after == TokenRepository.TokenType.SEMICOLON
                            || after == TokenRepository.TokenType.COMMA) {
                        declarations.put(next.value + "_" + depth, next);
                    }
                }
            }
        }
        for (Map.Entry<String, Token> entry : declarations.entrySet()) {
            if (!used.contains(entry.getKey())) {
                String varName = entry.getValue().value;
                Token  dec     = entry.getValue();
                if (varName.equals("ignored") || varName.equals("unused") || varName.startsWith("_")) continue;
                if (varName.equals("i") || varName.equals("j") || varName.equals("k")) continue;
                em.addWarning("Unused variable '" + varName + "'",
                    "Remove the declaration or use the variable",
                    dec.line, dec.column, dec.startOffset, dec.endOffset);
            }
        }
    }
}