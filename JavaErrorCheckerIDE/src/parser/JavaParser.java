package parser;

import errors.ErrorManager;
import java.util.List;
import lexer.Token;
import lexer.TokenRepository;

public class JavaParser {
    private final List<Token> tokens;
    private int pos;
    private final ErrorManager em;

    public JavaParser(List<Token> tokens, ErrorManager em) {
        this.tokens = tokens; this.pos = 0; this.em = em;
    }

    public ASTNode parse() {
        ASTNode root = new ASTNode(ASTNode.NodeType.COMPILATION_UNIT, "root", 1, 0, 0);
        skipComments();
        if (check(TokenRepository.TokenType.PACKAGE)) { advance(); root.addChild(parsePackageDecl()); }
        skipComments();
        while (check(TokenRepository.TokenType.IMPORT)) { advance(); root.addChild(parseImportDecl()); skipComments(); }
        while (!isEOF()) {
            skipComments();
            if (isEOF()) break;
            if (isTypeDeclarationStart()) root.addChild(parseTypeDecl());
            else advance();
        }
        return root;
    }

    private ASTNode parsePackageDecl() {
        int ln = current().line;
        StringBuilder name = new StringBuilder();
        while (!check(TokenRepository.TokenType.SEMICOLON) && !isEOF()) { name.append(current().value); advance(); }
        if (check(TokenRepository.TokenType.SEMICOLON)) advance();
        return new ASTNode(ASTNode.NodeType.PACKAGE_DECLARATION, name.toString().trim(), ln, 0, 0);
    }

    private ASTNode parseImportDecl() {
        int ln = current().line;
        StringBuilder name = new StringBuilder();
        while (!check(TokenRepository.TokenType.SEMICOLON) && !isEOF()) { name.append(current().value); advance(); }
        if (check(TokenRepository.TokenType.SEMICOLON)) advance();
        return new ASTNode(ASTNode.NodeType.IMPORT_DECLARATION, name.toString().trim(), ln, 0, 0);
    }

    private ASTNode parseTypeDecl() {
        while (current().isModifier()) advance();
        ASTNode.NodeType kind = ASTNode.NodeType.CLASS_DECLARATION;
        if (check(TokenRepository.TokenType.INTERFACE))      { advance(); kind = ASTNode.NodeType.INTERFACE_DECLARATION; }
        else if (check(TokenRepository.TokenType.ENUM))      { advance(); kind = ASTNode.NodeType.ENUM_DECLARATION; }
        else if (check(TokenRepository.TokenType.CLASS))     { advance(); }
        else { advance(); return null; }

        Token nameToken = null;
        if (check(TokenRepository.TokenType.IDENTIFIER) || current().isType()) nameToken = advance();
        String cname = nameToken != null ? nameToken.value : "Unknown";
        int    cline = nameToken != null ? nameToken.line  : 0;
        ASTNode node = new ASTNode(kind, cname, cline, 0, 0);

        while (!check(TokenRepository.TokenType.LBRACE) && !isEOF()) advance();
        if (check(TokenRepository.TokenType.LBRACE)) {
            advance(); int depth = 1;
            while (depth > 0 && !isEOF()) {
                if      (check(TokenRepository.TokenType.LBRACE)) { depth++; advance(); }
                else if (check(TokenRepository.TokenType.RBRACE)) { depth--; advance(); }
                else advance();
            }
        } else {
            em.addSyntaxError("Expected '{' for type body", "Add opening brace '{'",
                current().line, current().column, current().startOffset, current().endOffset);
        }
        return node;
    }

    private boolean isTypeDeclarationStart() {
        TokenRepository.TokenType t = current().type;
        return t == TokenRepository.TokenType.CLASS
            || t == TokenRepository.TokenType.INTERFACE
            || t == TokenRepository.TokenType.ENUM
            || current().isModifier()
            || t == TokenRepository.TokenType.AT;
    }

    private Token   current() { return pos < tokens.size() ? tokens.get(pos) : new Token(TokenRepository.TokenType.EOF, "", 0, 0, 0, 0); }
    private Token   advance() { Token t = current(); if (pos < tokens.size()) pos++; skipComments(); return t; }
    private boolean check(TokenRepository.TokenType t) { return current().type == t; }
    private boolean isEOF()   { return current().type == TokenRepository.TokenType.EOF; }
    private void    skipComments() { while (!isEOF() && current().isComment()) pos++; }
}