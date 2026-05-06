package lexer;

public class Token {
    public final TokenRepository.TokenType type;
    public final String value;
    public final int line, column, startOffset, endOffset;

    public Token(TokenRepository.TokenType type, String value,
                 int line, int column, int startOffset, int endOffset) {
        this.type = type; this.value = value;
        this.line = line; this.column = column;
        this.startOffset = startOffset; this.endOffset = endOffset;
    }

    public boolean isType()     { return type.isType(); }
    public boolean isModifier() { return type.isModifier(); }
    public boolean isLiteral()  { return type.isLiteral(); }
    public boolean isOperator() { return type.isOperator(); }
    public boolean isComment()  { return type.isComment(); }

    @Override
    public String toString() {
        return String.format("[%s] '%s' @%d:%d", type.name(), value, line, column);
    }
}