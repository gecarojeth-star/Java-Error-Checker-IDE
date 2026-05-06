package semantics;

import errors.CodeError;
import errors.ErrorManager;
import java.util.List;
import lexer.JavaLexer;
import lexer.Token;
import parser.ASTNode;
import parser.JavaParser;

public class JavaErrorChecker {
    private final ErrorManager em = new ErrorManager();

    /** @param fileName  The tab/file name (e.g. "Main.java") — used to verify
     *                   that the public class name matches. Pass null to skip. */
    public ErrorManager checkCode(String src, String fileName) {
        em.clear();
        if (src == null || src.trim().isEmpty()) {
            em.addInfo("No code to check", "Open or create a Java file to begin", 1, 1, 0, 0);
            return em;
        }
        try {
            JavaLexer   lexer  = new JavaLexer(src, em);   // lexer now reports its own errors
            List<Token> tokens = lexer.tokenize();
            JavaParser  parser = new JavaParser(tokens, em);
            ASTNode     ast    = parser.parse();
            SemanticAnalyzer sa = new SemanticAnalyzer(src, tokens, ast, em);
            sa.setFileName(fileName);
            sa.analyze();
        } catch (Exception ex) {
            em.addError("Internal analysis error: " + ex.getMessage(),
                "Please report this issue", 0, 0, 0, 0, CodeError.Severity.ERROR);
        }
        return em;
    }
}