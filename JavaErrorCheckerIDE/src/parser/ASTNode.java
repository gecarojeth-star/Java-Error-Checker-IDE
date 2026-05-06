package parser;

import java.util.*;

public class ASTNode {

    public enum NodeType {
        COMPILATION_UNIT, PACKAGE_DECLARATION, IMPORT_DECLARATION,
        CLASS_DECLARATION, INTERFACE_DECLARATION, ENUM_DECLARATION,
        METHOD_DECLARATION, CONSTRUCTOR_DECLARATION, FIELD_DECLARATION, VARIABLE_DECLARATION,
        BLOCK, IF_STATEMENT, FOR_STATEMENT, WHILE_STATEMENT, DO_WHILE_STATEMENT,
        SWITCH_STATEMENT, TRY_STATEMENT, RETURN_STATEMENT, EXPRESSION_STATEMENT
    }

    public final NodeType nodeType;
    public final String   name;
    public final int      line, startOffset, endOffset;
    public final List<ASTNode>         children   = new ArrayList<>();
    public final Map<String, Object>   properties = new HashMap<>();

    public ASTNode(NodeType nodeType, String name, int line, int start, int end) {
        this.nodeType = nodeType; this.name = name;
        this.line = line; this.startOffset = start; this.endOffset = end;
    }

    public void addChild(ASTNode child)        { if (child != null) children.add(child); }
    public void setProperty(String k, Object v){ properties.put(k, v); }
    public Object getProperty(String k)        { return properties.get(k); }
}