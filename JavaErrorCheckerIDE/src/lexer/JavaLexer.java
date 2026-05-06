package lexer;

import errors.ErrorManager;
import java.util.ArrayList;
import java.util.List;

public class JavaLexer {
    private final String       source;
    private int                pos, line, column;
    private final List<Token>  tokens = new ArrayList<>();
    private final ErrorManager em;

    public JavaLexer(String src, ErrorManager em) {
        this.source = src != null ? src : "";
        this.pos    = 0; this.line = 1; this.column = 1;
        this.em     = em;
    }

    public List<Token> tokenize() {
        tokens.clear();
        while (pos < source.length()) {
            char ch = source.charAt(pos);
            if (ch == ' ' || ch == '\t' || ch == '\r') { advance(); continue; }
            if (ch == '\n') { addToken(TokenRepository.TokenType.NEWLINE, "\n"); advance(); line++; column = 1; continue; }
            if (ch == '/' && peek() == '/') { lexLineComment(); continue; }
            if (ch == '/' && peek() == '*') { lexBlockComment(); continue; }
            if (ch == '"') {
                if (pos + 2 < source.length() && source.charAt(pos+1) == '"' && source.charAt(pos+2) == '"')
                    lexTextBlock();
                else lexString();
                continue;
            }
            if (ch == '\'') { lexChar(); continue; }
            if (Character.isDigit(ch) || (ch == '.' && pos+1 < source.length() && Character.isDigit(source.charAt(pos+1)))) {
                lexNumber(); continue;
            }
            if (Character.isJavaIdentifierStart(ch)) { lexIdentifier(); continue; }
            if (!lexOperatorOrSymbol()) {
                em.addSyntaxError(
                    "Illegal character: '" + ch + "' (U+" + String.format("%04X", (int) ch) + ")",
                    "Remove this character; it is not valid Java source",
                    line, column, pos, pos + 1);
                advance();
            }
        }
        tokens.add(new Token(TokenRepository.TokenType.EOF, "", line, column, pos, pos));
        return tokens;
    }

    private void lexLineComment() {
        int s = pos, sl = line, sc = column;
        StringBuilder sb = new StringBuilder();
        while (pos < source.length() && source.charAt(pos) != '\n') { sb.append(source.charAt(pos)); advance(); }
        tokens.add(new Token(TokenRepository.TokenType.LINE_COMMENT, sb.toString(), sl, sc, s, pos));
    }

    private void lexBlockComment() {
        int s = pos, sl = line, sc = column;
        StringBuilder sb = new StringBuilder();
        sb.append("/*"); advance(); advance();
        while (pos < source.length() - 1 && !(source.charAt(pos) == '*' && source.charAt(pos+1) == '/')) {
            if (source.charAt(pos) == '\n') { line++; column = 1; }
            sb.append(source.charAt(pos)); advance();
        }
        if (pos < source.length() - 1) { sb.append("*/"); advance(); advance(); }
        TokenRepository.TokenType t = sb.toString().startsWith("/**")
            ? TokenRepository.TokenType.JAVADOC_COMMENT
            : TokenRepository.TokenType.BLOCK_COMMENT;
        tokens.add(new Token(t, sb.toString(), sl, sc, s, pos));
    }

    private void lexString() {
        int s = pos, sl = line, sc = column;
        StringBuilder sb = new StringBuilder();
        sb.append('"'); advance();
        while (pos < source.length() && source.charAt(pos) != '"' && source.charAt(pos) != '\n') {
            if (source.charAt(pos) == '\\') {
                sb.append(source.charAt(pos)); advance();
                if (pos < source.length()) { sb.append(source.charAt(pos)); advance(); }
            } else { sb.append(source.charAt(pos)); advance(); }
        }
        boolean closed = pos < source.length() && source.charAt(pos) == '"';
        if (closed) { sb.append('"'); advance(); }
        else {
            em.addSyntaxError("Unterminated string literal",
                "Close the string with a double-quote (\")", sl, sc, s, pos);
        }
        tokens.add(new Token(TokenRepository.TokenType.STRING_LITERAL, sb.toString(), sl, sc, s, pos));
    }

    private void lexTextBlock() {
        int s = pos, sl = line, sc = column;
        StringBuilder sb = new StringBuilder();
        sb.append("\"\"\""); advance(); advance(); advance();
        while (pos < source.length() - 2 &&
               !(source.charAt(pos) == '"' && source.charAt(pos+1) == '"' && source.charAt(pos+2) == '"')) {
            if (source.charAt(pos) == '\n') { line++; column = 1; }
            sb.append(source.charAt(pos)); advance();
        }
        boolean closed = pos < source.length() - 2;
        if (closed) { sb.append("\"\"\""); advance(); advance(); advance(); }
        else {
            em.addSyntaxError("Unterminated text block",
                "Close the text block with a triple double-quote (\"\"\")", sl, sc, s, pos);
        }
        tokens.add(new Token(TokenRepository.TokenType.TEXT_BLOCK, sb.toString(), sl, sc, s, pos));
    }

    private void lexChar() {
        int s = pos, sl = line, sc = column;
        StringBuilder sb = new StringBuilder();
        sb.append('\''); advance();
        if (pos < source.length()) {
            if (source.charAt(pos) == '\\') {
                sb.append(source.charAt(pos)); advance();
                if (pos < source.length()) { sb.append(source.charAt(pos)); advance(); }
            } else if (source.charAt(pos) != '\'') { sb.append(source.charAt(pos)); advance(); }
        }
        while (pos < source.length() && source.charAt(pos) != '\'' && source.charAt(pos) != '\n') {
            sb.append(source.charAt(pos)); advance();
        }
        boolean closed = pos < source.length() && source.charAt(pos) == '\'';
        if (closed) { sb.append('\''); advance(); }
        String v = sb.toString();
        boolean badClose = !v.endsWith("'");
        boolean tooShort = v.length() < 3;
        boolean tooLong  = v.startsWith("'\\") ? v.length() > 4 : v.length() > 3;
        if (badClose || tooShort || tooLong) {
            em.addSyntaxError("Invalid character literal: " + v,
                "A char literal holds exactly one character, e.g. 'A' or '\\n'",
                sl, sc, s, pos);
        }
        tokens.add(new Token(TokenRepository.TokenType.CHAR_LITERAL, v, sl, sc, s, pos));
    }

    private void lexNumber() {
        int s = pos, sl = line, sc = column;
        StringBuilder sb = new StringBuilder();
        boolean isFloat = false;
        if (pos < source.length() && source.charAt(pos) == '0' && pos+1 < source.length()
                && (source.charAt(pos+1) == 'x' || source.charAt(pos+1) == 'X')) {
            sb.append(source.charAt(pos)); advance(); sb.append(source.charAt(pos)); advance();
            while (pos < source.length() && (Character.isDigit(source.charAt(pos)) || "abcdefABCDEF_".indexOf(source.charAt(pos)) >= 0)) {
                sb.append(source.charAt(pos)); advance();
            }
        } else {
            while (pos < source.length() && (Character.isDigit(source.charAt(pos)) || source.charAt(pos) == '.' || source.charAt(pos) == '_')) {
                if (source.charAt(pos) == '.') isFloat = true;
                sb.append(source.charAt(pos)); advance();
            }
        }
        if (pos < source.length()) {
            char sfx = source.charAt(pos);
            if (sfx=='f'||sfx=='F'||sfx=='d'||sfx=='D'||sfx=='l'||sfx=='L') {
                sb.append(sfx); advance();
                if (sfx=='f'||sfx=='F'||sfx=='d'||sfx=='D') isFloat = true;
            }
        }
        String v = sb.toString();
        TokenRepository.TokenType t =
            (v.endsWith("f")||v.endsWith("F")) ? TokenRepository.TokenType.FLOAT_LITERAL  :
            (v.endsWith("d")||v.endsWith("D")) ? TokenRepository.TokenType.DOUBLE_LITERAL :
            (v.endsWith("l")||v.endsWith("L")) ? TokenRepository.TokenType.LONG_LITERAL   :
            isFloat ? TokenRepository.TokenType.DOUBLE_LITERAL : TokenRepository.TokenType.INTEGER_LITERAL;
        tokens.add(new Token(t, v, sl, sc, s, pos));
    }

    private void lexIdentifier() {
        int s = pos, sl = line, sc = column;
        StringBuilder sb = new StringBuilder();
        while (pos < source.length() && Character.isJavaIdentifierPart(source.charAt(pos))) {
            sb.append(source.charAt(pos)); advance();
        }
        String word = sb.toString();
        tokens.add(new Token(TokenRepository.getKeywordType(word), word, sl, sc, s, pos));
    }

    private boolean lexOperatorOrSymbol() {
        int s = pos; char ch = source.charAt(pos);
        String two   = pos+1 < source.length() ? source.substring(pos, pos+2) : "";
        String three = pos+2 < source.length() ? source.substring(pos, pos+3) : "";
        String four  = pos+3 < source.length() ? source.substring(pos, pos+4) : "";

        TokenRepository.TokenType type = null; String val = null; int len = 0;

        if (">>>=".equals(four))  { type = TokenRepository.TokenType.URSHIFT_EQUAL; val = ">>>="; len = 4; }
        else if (">>>".equals(three)) { type = TokenRepository.TokenType.URSHIFT;       val = ">>>"; len = 3; }
        else if ("<<=".equals(three)) { type = TokenRepository.TokenType.LSHIFT_EQUAL;  val = "<<="; len = 3; }
        else if (">>=".equals(three)) { type = TokenRepository.TokenType.RSHIFT_EQUAL;  val = ">>="; len = 3; }
        else if ("...".equals(three)) { type = TokenRepository.TokenType.ELLIPSIS;      val = "..."; len = 3; }
        else {
            type = TokenRepository.getOperatorType(two);
            if (type != null) { val = two; len = 2; }
            else {
                type = TokenRepository.getSymbolType(ch);
                if (type == null) type = TokenRepository.getOperatorType(String.valueOf(ch));
                if (type != null) { val = String.valueOf(ch); len = 1; }
            }
        }
        if (type != null) {
            tokens.add(new Token(type, val, line, column, s, s + len));
            for (int i = 0; i < len; i++) advance();
            return true;
        }
        return false;
    }

    private void addToken(TokenRepository.TokenType t, String v) {
        tokens.add(new Token(t, v, line, column, pos, pos + v.length()));
    }

    private char peek()    { return pos+1 < source.length() ? source.charAt(pos+1) : '\0'; }
    private void advance() { if (pos < source.length()) { pos++; column++; } }
}