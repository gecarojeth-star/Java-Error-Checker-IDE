import errors.CodeError;
import errors.ErrorManager;
import java.awt.*;
import java.awt.event.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.regex.*;
import javax.swing.*;
import javax.swing.event.*;
import javax.swing.plaf.basic.BasicTabbedPaneUI;
import javax.swing.plaf.basic.BasicTreeUI;
import javax.swing.text.*;
import javax.swing.tree.*;
import javax.swing.undo.*;
import lexer.TokenRepository;
import semantics.JavaErrorChecker;
import utils.Theme;
import utils.VectorIcon;

// ============================================================================
// SYNTAX HIGHLIGHTER
// ============================================================================
class SyntaxHighlighter {
    private static final Set<String> keywords  = TokenRepository.getAllKeywords();
    private static final Set<String> typeNames = new HashSet<>(Arrays.asList(
        "byte","short","int","long","float","double","boolean","char","void",
        "String","Object","System","Integer","Double","Float","Long","Boolean",
        "Character","StringBuilder","Scanner","List","Map","Set","Arrays"
    ));
    private static final Pattern TOKEN_PATTERN = Pattern.compile(
        "/\\*(?:[^*]|\\*[^/])*\\*/|//[^\n]*|@[a-zA-Z_][a-zA-Z0-9_.]*"
        + "|\"\"\"(?:[^\"\\\\]|\\\\.)*\"\"\"|\"(?:[^\"\\\\]|\\\\.)*\"|'(?:[^'\\\\]|\\\\.)'"+
        "|\\b0[xX][0-9a-fA-F_]+[lL]?\\b|\\b\\d[\\d_]*\\.?[\\d_]*(?:[eE][+-]?[\\d_]+)?[fFdDlL]?\\b"+
        "|\\b[a-zA-Z_$][a-zA-Z0-9_$]*\\b"
    );

    private static Style defaultStyle, keywordStyle, typeStyle, stringStyle,
                         numberStyle, commentStyle, annotationStyle;

    public static void initStyles(JTextPane pane) {
        if (defaultStyle != null) return;
        defaultStyle    = pane.addStyle("def", null); StyleConstants.setForeground(defaultStyle,    Theme.TEXT_MAIN);
        keywordStyle    = pane.addStyle("kw",  null); StyleConstants.setForeground(keywordStyle,    Theme.KEYWORD_COLOR);
        typeStyle       = pane.addStyle("ty",  null); StyleConstants.setForeground(typeStyle,       Theme.TYPE_COLOR);
        stringStyle     = pane.addStyle("str", null); StyleConstants.setForeground(stringStyle,     Theme.STRING_COLOR);
        numberStyle     = pane.addStyle("num", null); StyleConstants.setForeground(numberStyle,     Theme.NUMBER_COLOR);
        commentStyle    = pane.addStyle("cmt", null); StyleConstants.setForeground(commentStyle,    Theme.COMMENT_COLOR);
        annotationStyle = pane.addStyle("ann", null); StyleConstants.setForeground(annotationStyle, Theme.ANNOTATION_COLOR);
    }

    public static void applyHighlighting(JTextPane pane) {
        initStyles(pane);
        StyledDocument doc = pane.getStyledDocument();
        String text;
        try { text = doc.getText(0, doc.getLength()); } catch (BadLocationException e) { return; }
        doc.setCharacterAttributes(0, text.length(), defaultStyle, false);
        Matcher m = TOKEN_PATTERN.matcher(text);
        while (m.find()) {
            String tok = m.group(); int s = m.start(), l = tok.length();
            Style style = null;
            if      (tok.startsWith("//") || tok.startsWith("/*")) style = commentStyle;
            else if (tok.startsWith("@"))                          style = annotationStyle;
            else if (tok.startsWith("\"") || tok.startsWith("'")) style = stringStyle;
            else if (Character.isDigit(tok.charAt(0)))             style = numberStyle;
            else if (keywords.contains(tok)) style = typeNames.contains(tok) ? typeStyle : keywordStyle;
            if (style != null) doc.setCharacterAttributes(s, l, style, false);
        }
    }
}

// ============================================================================
// CODE EDITOR  (with smart-Enter auto-indent)
// ============================================================================
class CodeEditor extends JPanel {
    public final JTextPane textPane;
    private final JTextPane   lineNumbers;
    private final UndoManager undoManager = new UndoManager();
    private List<CodeError>   currentErrors = new ArrayList<>();
    private final javax.swing.Timer highlightTimer;
    private int lastLineCount = -1;

    public CodeEditor() {
        setLayout(new BorderLayout());
        setBackground(Theme.APP_BG);

        textPane = new JTextPane() {
            @Override
            public boolean getScrollableTracksViewportWidth() {
                Component parent = getParent();
                return parent != null
                    ? (getUI().getPreferredSize(this).width <= parent.getSize().width)
                    : true;
            }
            @Override protected void paintComponent(Graphics g) {
                super.paintComponent(g);
                drawErrorUnderlines(g);
            }
        };
        textPane.setFont(Theme.CODE_FONT);
        textPane.setBackground(Theme.APP_BG);
        textPane.setForeground(Theme.TEXT_MAIN);
        textPane.setCaretColor(Theme.TEXT_MAIN);
        textPane.setSelectionColor(new Color(0x44475a));
        textPane.setSelectedTextColor(Theme.TEXT_MAIN);
        textPane.setBorder(BorderFactory.createEmptyBorder(4, 10, 4, 8));
        textPane.getDocument().addUndoableEditListener(e -> {
            if (!"style change".equals(e.getEdit().getPresentationName()))
                undoManager.addEdit(e.getEdit());
        });

        // Smart Enter — preserves indentation and adds one extra level after {
        InputMap im = textPane.getInputMap(JComponent.WHEN_FOCUSED);
        ActionMap am = textPane.getActionMap();
        im.put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "smart-enter");
        am.put("smart-enter", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) {
                try {
                    StyledDocument doc = textPane.getStyledDocument();
                    int caretPos = textPane.getCaretPosition();
                    Element root      = doc.getDefaultRootElement();
                    int     lineIdx   = root.getElementIndex(caretPos);
                    Element lineElem  = root.getElement(lineIdx);
                    int     lineStart = lineElem.getStartOffset();
                    int     lineEnd   = lineElem.getEndOffset() - 1;
                    String  lineText  = doc.getText(lineStart, lineEnd - lineStart);
                    StringBuilder indent = new StringBuilder();
                    for (char ch : lineText.toCharArray()) {
                        if (ch == ' ' || ch == '\t') indent.append(ch); else break;
                    }
                    String textBeforeCaret = doc.getText(lineStart, caretPos - lineStart).trim();
                    if (textBeforeCaret.endsWith("{")) indent.append("    ");
                    doc.insertString(caretPos, "\n" + indent, null);
                } catch (BadLocationException ex) {
                    try { textPane.getStyledDocument().insertString(textPane.getCaretPosition(), "\n", null); }
                    catch (BadLocationException ignored) {}
                }
            }
        });

        lineNumbers = new JTextPane();
        lineNumbers.setFont(Theme.CODE_FONT);
        lineNumbers.setBackground(Theme.SURFACE_COLOR);
        lineNumbers.setForeground(Theme.TEXT_MUTED);
        lineNumbers.setEditable(false);
        lineNumbers.setFocusable(false);
        lineNumbers.setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));
        FontMetrics fm = lineNumbers.getFontMetrics(Theme.CODE_FONT);
        int lnw = fm.stringWidth("9999") + 16;
        Dimension fixed = new Dimension(lnw, 0);
        lineNumbers.setPreferredSize(fixed);
        lineNumbers.setMinimumSize(fixed);
        lineNumbers.setMaximumSize(new Dimension(lnw, Integer.MAX_VALUE));
        updateLineNumbers();

        JScrollPane scroll = new JScrollPane(textPane);
        scroll.setRowHeaderView(lineNumbers);
        scroll.setBorder(null);
        scroll.getViewport().setBackground(Theme.APP_BG);
        add(scroll, BorderLayout.CENTER);

        highlightTimer = new javax.swing.Timer(500, e -> SwingUtilities.invokeLater(() -> {
            updateLineNumbers();
            SyntaxHighlighter.applyHighlighting(textPane);
        }));
        highlightTimer.setRepeats(false);

        textPane.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { onChange(); }
            @Override public void removeUpdate(DocumentEvent e) { onChange(); }
            @Override public void changedUpdate(DocumentEvent e) {}
        });
    }

    private void onChange() {
        if (highlightTimer.isRunning()) highlightTimer.restart(); else highlightTimer.start();
    }

    private void updateLineNumbers() {
        int lines = textPane.getDocument().getDefaultRootElement().getElementCount();
        if (lines == lastLineCount) return;
        lastLineCount = lines;
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i <= lines; i++) sb.append(i).append("\n");
        lineNumbers.setText(sb.toString());
    }

    private void drawErrorUnderlines(Graphics g) {
        if (currentErrors.isEmpty()) return;
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        int docLen = textPane.getDocument().getLength();
        for (CodeError err : currentErrors) {
            if (err.startOffset >= docLen) continue;
            try {
                int s = Math.min(err.startOffset, docLen - 1);
                int e = Math.min(err.endOffset > s ? err.endOffset : s + 1, docLen);
                Rectangle sr = textPane.modelToView(s);
                Rectangle er = textPane.modelToView(e);
                int x1 = sr.x, x2 = er.x > x1 ? er.x : x1 + 40;
                int y  = sr.y + sr.height;
                Color col = err.severity == CodeError.Severity.ERROR   ? Theme.DANGER_COLOR  :
                            err.severity == CodeError.Severity.WARNING  ? Theme.WARNING_COLOR :
                            err.severity == CodeError.Severity.INFO     ? Theme.TEXT_MUTED    : Theme.CYAN_COLOR;
                g2.setColor(col); g2.setStroke(new BasicStroke(1.5f));
                boolean up = true;
                for (int xp = x1; xp < Math.min(x2, textPane.getWidth()-4); xp += 4) {
                    g2.drawLine(xp, y+(up?-2:0), Math.min(xp+4,x2), y+(up?0:-2));
                    up = !up;
                }
            } catch (BadLocationException ignore) {}
        }
        g2.dispose();
    }

    public void setErrors(List<CodeError> errors) {
        this.currentErrors = errors != null ? errors : new ArrayList<>();
        textPane.repaint();
    }

    public void clearErrors() { setErrors(null); }
    public void undo()        { if (undoManager.canUndo()) undoManager.undo(); }
    public void redo()        { if (undoManager.canRedo()) undoManager.redo(); }

    public int getCurrentLine() {
        int pos = textPane.getCaretPosition();
        return textPane.getDocument().getDefaultRootElement().getElementIndex(pos) + 1;
    }

    public void goToLine(int line) {
        try {
            Element root = textPane.getDocument().getDefaultRootElement();
            if (line > 0 && line <= root.getElementCount()) {
                textPane.setCaretPosition(root.getElement(line-1).getStartOffset());
                textPane.requestFocus();
            }
        } catch (Exception ignore) {}
    }

    public void toggleLineComment() {
        try {
            int     line = getCurrentLine();
            Element elem = textPane.getDocument().getDefaultRootElement().getElement(line-1);
            int s = elem.getStartOffset(), e = elem.getEndOffset();
            String txt = textPane.getDocument().getText(s, e - s);
            if (txt.trim().startsWith("//")) textPane.getDocument().remove(s + txt.indexOf("//"), 2);
            else textPane.getDocument().insertString(s, "//", null);
        } catch (BadLocationException ignore) {}
    }
}

// ============================================================================
// FILE EXPLORER
// ============================================================================
class FileExplorer extends JPanel {
    private final JTree                     fileTree;
    private final DefaultMutableTreeNode    rootNode;
    private       DefaultTreeModel          treeModel;
    private final java.util.function.Consumer<File> openCb;
    private       File currentDir;

    public FileExplorer(java.util.function.Consumer<File> openCb) {
        this.openCb = openCb;
        setLayout(new BorderLayout());
        setBackground(Theme.SIDEBAR_COLOR);
        setPreferredSize(new Dimension(220, 0));

        JPanel hdr = new JPanel(new BorderLayout());
        hdr.setBackground(Theme.SURFACE_COLOR);
        hdr.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(0,0,1,0,Theme.BORDER_COLOR),
            BorderFactory.createEmptyBorder(8,12,6,8)));
        JLabel title = new JLabel("FILES");
        title.setFont(Theme.UI_FONT_BOLD);
        title.setForeground(Theme.TEXT_MUTED);
        JButton openBtn = new JButton("Open Folder");
        openBtn.setFont(Theme.UI_FONT_SMALL);
        openBtn.setForeground(Theme.PRIMARY_COLOR);
        openBtn.setBackground(Theme.SURFACE_COLOR);
        openBtn.setBorder(BorderFactory.createEmptyBorder(2,6,2,6));
        openBtn.setFocusPainted(false);
        openBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        openBtn.addActionListener(e -> chooseFolder());
        hdr.add(title, BorderLayout.WEST);
        hdr.add(openBtn, BorderLayout.EAST);

        rootNode  = new DefaultMutableTreeNode("Files");
        treeModel = new DefaultTreeModel(rootNode);
        fileTree  = new JTree(treeModel);
        fileTree.setRootVisible(false);
        fileTree.setShowsRootHandles(true);
        fileTree.setBackground(Theme.SIDEBAR_COLOR);
        fileTree.setForeground(Theme.TEXT_MAIN);
        fileTree.setFont(Theme.UI_FONT_SMALL);
        fileTree.setRowHeight(24);
        fileTree.setBorder(BorderFactory.createEmptyBorder(4,4,4,4));
        fileTree.setUI(new BasicTreeUI() {
            @Override public Icon getExpandedIcon()  { return new VectorIcon(VectorIcon.Type.ARROW_DOWN,  12, Theme.TEXT_MUTED); }
            @Override public Icon getCollapsedIcon() { return new VectorIcon(VectorIcon.Type.ARROW_RIGHT, 12, Theme.TEXT_MUTED); }
        });
        fileTree.setCellRenderer(new DefaultTreeCellRenderer() {
            @Override
            public Component getTreeCellRendererComponent(JTree tr, Object v, boolean sel,
                    boolean exp, boolean leaf, int row, boolean focus) {
                super.getTreeCellRendererComponent(tr, v, sel, exp, leaf, row, focus);
                setBackground(sel ? Theme.CURRENT_LINE : Theme.SIDEBAR_COLOR);
                setOpaque(true);
                setBorder(BorderFactory.createEmptyBorder(1,2,1,2));
                if (v instanceof DefaultMutableTreeNode) {
                    Object o = ((DefaultMutableTreeNode) v).getUserObject();
                    if (o instanceof File) {
                        File f = (File) o;
                        setText(f.getName());
                        boolean isDir = f.isDirectory();
                        setForeground(isDir ? Theme.CYAN_COLOR : f.getName().endsWith(".java") ? Theme.PRIMARY_COLOR : Theme.TEXT_MUTED);
                        setIcon(new VectorIcon(isDir ? VectorIcon.Type.FOLDER : VectorIcon.Type.FILE, 14,
                                isDir ? Theme.CYAN_COLOR : Theme.TEXT_MUTED));
                    }
                }
                return this;
            }
        });
        fileTree.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) {
                    DefaultMutableTreeNode node = (DefaultMutableTreeNode) fileTree.getLastSelectedPathComponent();
                    if (node != null && node.getUserObject() instanceof File) {
                        File f = (File) node.getUserObject();
                        if (f.isFile()) openCb.accept(f);
                    }
                }
            }
        });
        JScrollPane scroll = new JScrollPane(fileTree);
        scroll.setBorder(null);
        scroll.getViewport().setBackground(Theme.SIDEBAR_COLOR);
        add(hdr, BorderLayout.NORTH);
        add(scroll, BorderLayout.CENTER);
    }

    private void chooseFolder() {
        JFileChooser fc = new JFileChooser(currentDir);
        Theme.themeFileChooser(fc);
        fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        fc.setDialogTitle("Open Folder");
        if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) setDirectory(fc.getSelectedFile());
    }

    public void setDirectory(File dir) {
        this.currentDir = dir;
        rootNode.removeAllChildren();
        if (dir != null && dir.isDirectory()) populate(dir, rootNode);
        treeModel.reload();
        for (int i = 0; i < fileTree.getRowCount(); i++) fileTree.expandRow(i);
    }

    private void populate(File dir, DefaultMutableTreeNode parent) {
        File[] files = dir.listFiles();
        if (files == null) return;
        Arrays.sort(files, (a, b) -> {
            if (a.isDirectory() && !b.isDirectory()) return -1;
            if (!a.isDirectory() && b.isDirectory()) return 1;
            return a.getName().compareToIgnoreCase(b.getName());
        });
        for (File f : files) {
            if (!f.isHidden() && (f.isDirectory() || f.getName().endsWith(".java"))) {
                DefaultMutableTreeNode node = new DefaultMutableTreeNode(f);
                parent.add(node);
                if (f.isDirectory()) populate(f, node);
            }
        }
    }
}

// ============================================================================
// TERMINAL PANEL
// ============================================================================
class TerminalPanel extends JPanel {
    private final JTextPane area;
    private final JLabel    titleLabel;
    private CodeEditor currentEditor;

    public TerminalPanel() {
        setLayout(new BorderLayout());
        JPanel hdr = new JPanel(new BorderLayout());
        hdr.setBackground(Theme.SURFACE_COLOR);
        hdr.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(1,0,0,0,Theme.BORDER_COLOR),
            BorderFactory.createEmptyBorder(5,12,5,12)));
        titleLabel = new JLabel("ISSUES");
        titleLabel.setFont(Theme.UI_FONT_BOLD);
        titleLabel.setForeground(Theme.TEXT_MUTED);
        JButton clearBtn = new JButton("Clear");
        clearBtn.setFont(Theme.UI_FONT_SMALL);
        clearBtn.setForeground(Theme.TEXT_MUTED);
        clearBtn.setBackground(Theme.SURFACE_COLOR);
        clearBtn.setBorder(BorderFactory.createEmptyBorder(2,8,2,8));
        clearBtn.setFocusPainted(false);
        clearBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        clearBtn.addActionListener(e -> clear());
        hdr.add(titleLabel, BorderLayout.WEST);
        hdr.add(clearBtn, BorderLayout.EAST);

        area = new JTextPane();
        area.setEditable(false);
        area.setFont(Theme.TERMINAL_FONT);
        area.setBackground(new Color(0x1a1b23));
        area.setForeground(Theme.TEXT_MAIN);
        area.setBorder(BorderFactory.createEmptyBorder(10,14,10,14));
        area.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) { handleClick(e); }
        });
        area.addMouseMotionListener(new MouseMotionAdapter() {
            @Override public void mouseMoved(MouseEvent e) {
                area.setCursor(isOverLink(e)
                    ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
                    : Cursor.getDefaultCursor());
            }
        });
        JScrollPane scroll = new JScrollPane(area);
        scroll.setBorder(null);
        scroll.setPreferredSize(new Dimension(0, 195));
        add(hdr, BorderLayout.NORTH);
        add(scroll, BorderLayout.CENTER);
    }

    public void setCurrentEditor(CodeEditor ed) { this.currentEditor = ed; }

    public void displayErrors(ErrorManager em) {
        area.setText("");
        StyledDocument doc = area.getStyledDocument();
        Style plain = mkStyle("plain", Theme.TEXT_MAIN,          false, false);
        Style muted = mkStyle("muted", Theme.TEXT_MUTED,         false, true);
        Style errS  = mkStyle("err",   Theme.DANGER_COLOR,       true,  false);
        Style warnS = mkStyle("warn",  Theme.WARNING_COLOR,      true,  false);
        Style infoS = mkStyle("info",  new Color(0x8be9fd),      false, false);
        Style hintS = mkStyle("hint",  Theme.TEXT_MUTED,         false, true);
        Style okS   = mkStyle("ok",    Theme.SUCCESS_COLOR,      true,  false);
        Style headS = mkStyle("head",  Theme.PRIMARY_COLOR,      true,  false);
        List<CodeError> all = em.getErrors();
        try {
            if (all.isEmpty()) {
                ins(doc, "  \u2713  No issues found \u2014 your code looks good!\n\n", okS);
                ins(doc, "  Tip: Press Ctrl+Enter any time to re-check after editing.\n", muted);
                updateTitle(0, 0, 0); return;
            }
            int ec = em.getErrorCount(), wc = em.getWarningCount(), ic = em.getInfoCount();
            ins(doc, "  Java Check Results  \u2014  ", headS);
            if (ec > 0) ins(doc, ec + " error"   + (ec>1?"s":"") + "  ", errS);
            if (wc > 0) ins(doc, wc + " warning" + (wc>1?"s":"") + "  ", warnS);
            if (ic > 0) ins(doc, ic + " hint"    + (ic>1?"s":""),         infoS);
            ins(doc, "\n", plain);
            ins(doc, "  Click any line number to jump to it in the editor.\n", muted);
            ins(doc, "  \u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\n\n", muted);
            List<CodeError> errors   = filterBy(all, CodeError.Severity.ERROR);
            List<CodeError> warnings = filterBy(all, CodeError.Severity.WARNING);
            List<CodeError> infos    = filterBy(all, CodeError.Severity.INFO);
            List<CodeError> hints    = filterBy(all, CodeError.Severity.HINT);
            if (!errors.isEmpty())   { ins(doc,"  ERRORS\n",   errS);  for (CodeError e : errors)   printEntry(doc,"\u2717",e,errS, hintS,plain); ins(doc,"\n",plain); }
            if (!warnings.isEmpty()) { ins(doc,"  WARNINGS\n", warnS); for (CodeError e : warnings) printEntry(doc,"\u26a0",e,warnS,hintS,plain); ins(doc,"\n",plain); }
            if (!infos.isEmpty())    { ins(doc,"  INFO\n",     infoS); for (CodeError e : infos)    printEntry(doc,"\u2139",e,infoS,hintS,plain); ins(doc,"\n",plain); }
            if (!hints.isEmpty())    { ins(doc,"  HINTS\n",    hintS); for (CodeError e : hints)    printEntry(doc,"\u2192",e,hintS,hintS,plain); }
            updateTitle(ec, wc, ic);
        } catch (BadLocationException ex) { area.setText("Display error: " + ex.getMessage()); }
    }

    private void printEntry(StyledDocument doc, String icon, CodeError e,
                            Style primary, Style hintSty, Style plain) throws BadLocationException {
        ins(doc, "  " + icon + "  ", primary);
        ins(doc, String.format("Line %4d", e.line), primary);
        ins(doc, ":  " + e.message + "\n", plain);
        if (e.hint != null && !e.hint.isEmpty())
            ins(doc, "          Fix: " + e.hint + "\n", hintSty);
    }

    private List<CodeError> filterBy(List<CodeError> all, CodeError.Severity sev) {
        List<CodeError> out = new ArrayList<>();
        for (CodeError e : all) if (e.severity == sev) out.add(e);
        return out;
    }

    private void ins(StyledDocument doc, String text, Style style) throws BadLocationException {
        doc.insertString(doc.getLength(), text, style);
    }

    private Style mkStyle(String name, Color fg, boolean bold, boolean italic) {
        Style s = area.addStyle(name, null);
        StyleConstants.setForeground(s, fg);
        StyleConstants.setFontFamily(s, "Consolas");
        StyleConstants.setFontSize(s, 13);
        StyleConstants.setBold(s, bold);
        StyleConstants.setItalic(s, italic);
        return s;
    }

    private void updateTitle(int e, int w, int i) {
        titleLabel.setText(e==0&&w==0&&i==0 ? "ISSUES"
            : "ISSUES \u2014 "+e+" error"+(e!=1?"s":"")+", "+w+" warning"+(w!=1?"s":""));
    }

    private void handleClick(MouseEvent e) {
        if (currentEditor == null) return;
        int off = area.viewToModel(e.getPoint());
        try {
            Element root = area.getDocument().getDefaultRootElement();
            Element el   = root.getElement(root.getElementIndex(off));
            String txt   = area.getDocument().getText(el.getStartOffset(), el.getEndOffset() - el.getStartOffset());
            Matcher m = Pattern.compile("Line\\s+(\\d+)").matcher(txt);
            if (m.find()) currentEditor.goToLine(Integer.parseInt(m.group(1)));
        } catch (BadLocationException ignore) {}
    }

    private boolean isOverLink(MouseEvent e) {
        int off = area.viewToModel(e.getPoint());
        try {
            Element root = area.getDocument().getDefaultRootElement();
            Element el   = root.getElement(root.getElementIndex(off));
            String txt   = area.getDocument().getText(el.getStartOffset(), el.getEndOffset() - el.getStartOffset());
            return Pattern.compile("Line\\s+\\d+").matcher(txt).find();
        } catch (BadLocationException ignore) { return false; }
    }

    public void clear() { area.setText(""); titleLabel.setText("ISSUES"); }
}

// ============================================================================
// MAIN IDE FRAME
// ============================================================================
public class JavaErrorCheckerIDE extends JFrame {

    private CardLayout    cardLayout;
    private JPanel        rootPanel;
    private JTabbedPane   tabbedPane;
    private CodeEditor    currentEditor;
    private TerminalPanel terminalPanel;
    private JLabel        statusLabel, cursorLabel;
    private FileExplorer  fileExplorer;
    private JSplitPane    mainSplit;
    private boolean       sidebarVisible = true;
    private final Map<CodeEditor, File> editorFiles = new HashMap<>();
    private final JavaErrorChecker      checker     = new JavaErrorChecker();

    public JavaErrorCheckerIDE() {
        setTitle("Java Error Checker IDE");
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setSize(1400, 900);
        setLocationRelativeTo(null);
        setMinimumSize(new Dimension(800, 600));
        cardLayout = new CardLayout();
        rootPanel  = new JPanel(cardLayout);
        rootPanel.setBackground(Theme.APP_BG);
        rootPanel.add(buildWelcome(), "WELCOME");
        rootPanel.add(buildMain(),    "MAIN");
        setContentPane(rootPanel);
        setupKeys();
        cardLayout.show(rootPanel, "WELCOME");
    }

    // -----------------------------------------------------------------------
    // Welcome screen
    // -----------------------------------------------------------------------
    private JPanel buildWelcome() {
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setBackground(Theme.APP_BG);
        JPanel content = new JPanel();
        content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
        content.setBackground(Theme.APP_BG);

        JPanel logo = new JPanel() {
            @Override protected void paintComponent(Graphics g) {
                super.paintComponent(g);
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                int cx = getWidth()/2, cy = getHeight()/2;
                g2.setStroke(new BasicStroke(12f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g2.setColor(new Color(86,182,194));
                g2.drawPolyline(new int[]{cx-20,cx-60,cx-20}, new int[]{cy-40,cy,cy+40}, 3);
                g2.setColor(new Color(198,120,221));
                g2.drawLine(cx+15,cy-45,cx-15,cy+45);
                g2.setColor(new Color(97,175,239));
                g2.drawPolyline(new int[]{cx+20,cx+60,cx+20}, new int[]{cy-40,cy,cy+40}, 3);
                g2.dispose();
            }
        };
        logo.setPreferredSize(new Dimension(200,120));
        logo.setMaximumSize(new Dimension(200,120));
        logo.setOpaque(false);
        logo.setAlignmentX(Component.CENTER_ALIGNMENT);

        JLabel titleLbl = new JLabel("Java Error Checker");
        titleLbl.setFont(new Font("Segoe UI", Font.BOLD, 42));
        titleLbl.setForeground(Color.WHITE);
        titleLbl.setAlignmentX(Component.CENTER_ALIGNMENT);

        JLabel sub = new JLabel("A modern syntax and semantic analysis engine for source code");
        sub.setFont(new Font("Segoe UI", Font.PLAIN, 16));
        sub.setForeground(new Color(150,150,150));
        sub.setAlignmentX(Component.CENTER_ALIGNMENT);

        JButton enter = new JButton("Launch Workspace");
        enter.setBackground(Theme.PRIMARY_COLOR);
        enter.setForeground(Color.WHITE);
        enter.setFont(new Font("Segoe UI", Font.BOLD, 16));
        enter.setFocusPainted(false); enter.setOpaque(true); enter.setBorderPainted(false);
        enter.setBorder(BorderFactory.createEmptyBorder(12,40,12,40));
        enter.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        enter.setAlignmentX(Component.CENTER_ALIGNMENT);
        enter.addMouseListener(new MouseAdapter() {
            public void mouseEntered(MouseEvent e) { enter.setBackground(Theme.PRIMARY_HOVER); }
            public void mouseExited(MouseEvent e)  { enter.setBackground(Theme.PRIMARY_COLOR); }
        });
        enter.addActionListener(e -> { cardLayout.show(rootPanel,"MAIN"); newFile(); });

        content.add(logo); content.add(Box.createVerticalStrut(10));
        content.add(titleLbl); content.add(Box.createVerticalStrut(15));
        content.add(sub); content.add(Box.createVerticalStrut(40));
        content.add(enter);
        panel.add(content);
        return panel;
    }

    // -----------------------------------------------------------------------
    // Main workspace
    // -----------------------------------------------------------------------
    private JPanel buildMain() {
        JPanel main = new JPanel(new BorderLayout());
        main.setBackground(Theme.APP_BG);
        main.add(buildToolbar(), BorderLayout.NORTH);

        fileExplorer = new FileExplorer(this::openFromExplorer);

        tabbedPane = new JTabbedPane(JTabbedPane.TOP);
        tabbedPane.setFont(Theme.UI_FONT_SMALL);
        tabbedPane.setBackground(Theme.SURFACE_COLOR);
        tabbedPane.setBorder(null);
        tabbedPane.setUI(new BasicTabbedPaneUI() {
            @Override protected void paintTabBackground(Graphics g, int tp, int ti, int x, int y, int w, int h, boolean sel) {
                g.setColor(sel ? Theme.TAB_SELECTED_BG : Theme.TAB_UNSELECTED_BG); g.fillRect(x,y,w,h);
            }
            @Override protected void paintTabBorder(Graphics g, int tp, int ti, int x, int y, int w, int h, boolean sel) {
                g.setColor(sel ? Theme.TAB_SELECTED_BG : Theme.BORDER_COLOR); g.drawRect(x,y,w-1,h-1);
            }
            @Override protected void paintFocusIndicator(Graphics g, int tp, Rectangle[] rects, int ti, Rectangle ir, Rectangle tr, boolean sel) {}
            @Override protected int getTabRunOverlay(int tro) { return 0; }
            @Override protected Insets getTabInsets(int tp, int ti) { return new Insets(5,10,5,8); }
        });
        tabbedPane.addChangeListener(e -> {
            Component c = tabbedPane.getSelectedComponent();
            if (c instanceof CodeEditor) {
                currentEditor = (CodeEditor) c;
                terminalPanel.setCurrentEditor(currentEditor);
            }
            updateTabColors();
        });

        mainSplit = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, fileExplorer, tabbedPane);
        mainSplit.setBorder(null);
        mainSplit.setDividerSize(1);
        mainSplit.setDividerLocation(220);

        terminalPanel = new TerminalPanel();
        JSplitPane vSplit = new JSplitPane(JSplitPane.VERTICAL_SPLIT, mainSplit, terminalPanel);
        vSplit.setResizeWeight(0.75);
        vSplit.setBorder(null);
        vSplit.setDividerSize(1);
        main.add(vSplit, BorderLayout.CENTER);

        JPanel bar = new JPanel(new BorderLayout());
        bar.setBackground(new Color(0x1d3557));
        bar.setBorder(BorderFactory.createEmptyBorder(3,12,3,12));
        statusLabel = new JLabel("Ready");
        statusLabel.setForeground(new Color(0xa8c6e8));
        statusLabel.setFont(Theme.UI_FONT_SMALL);
        cursorLabel = new JLabel("Ln 1, Col 1");
        cursorLabel.setForeground(new Color(0xa8c6e8));
        cursorLabel.setFont(Theme.UI_FONT_SMALL);
        bar.add(statusLabel, BorderLayout.WEST);
        bar.add(cursorLabel, BorderLayout.EAST);
        main.add(bar, BorderLayout.SOUTH);
        return main;
    }

    private JPanel buildToolbar() {
        JPanel tb = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 6));
        tb.setBackground(Theme.SURFACE_COLOR);
        tb.setBorder(BorderFactory.createMatteBorder(0,0,1,0,Theme.BORDER_COLOR));
        tb.add(tbBtn("Sidebar", VectorIcon.Type.SIDEBAR,  this::toggleSidebar));
        tb.add(sep());
        tb.add(tbBtn("New",     VectorIcon.Type.PLUS,     this::newFile));
        tb.add(tbBtn("Open",    VectorIcon.Type.FOLDER,   this::openFile));
        tb.add(tbBtn("Save",    VectorIcon.Type.SAVE,     this::saveFile));
        tb.add(tbBtn("Save As", VectorIcon.Type.SAVE,     this::saveFileAs));
        tb.add(sep());
        tb.add(tbBtn("Undo",    VectorIcon.Type.UNDO,     () -> { if (currentEditor!=null) currentEditor.undo(); }));
        tb.add(tbBtn("Redo",    VectorIcon.Type.REDO,     () -> { if (currentEditor!=null) currentEditor.redo(); }));
        tb.add(tbBtn("Comment", VectorIcon.Type.COMMENT,  () -> { if (currentEditor!=null) currentEditor.toggleLineComment(); }));
        tb.add(tbBtn("Go To",   VectorIcon.Type.SEARCH,   this::showGoToLine));
        tb.add(sep());
        JButton check = new JButton("Check Code  (Ctrl+Enter)", new VectorIcon(VectorIcon.Type.PLAY,14,Color.WHITE));
        check.setBackground(new Color(0x2ea043)); check.setForeground(Color.WHITE);
        check.setFont(new Font("Segoe UI",Font.BOLD,13));
        check.setFocusPainted(false); check.setOpaque(true); check.setBorderPainted(false);
        check.setBorder(BorderFactory.createEmptyBorder(6,12,6,20));
        check.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        check.addMouseListener(new MouseAdapter() {
            public void mouseEntered(MouseEvent e) { check.setBackground(new Color(0x3cb551)); }
            public void mouseExited(MouseEvent e)  { check.setBackground(new Color(0x2ea043)); }
        });
        check.addActionListener(e -> checkCode());
        tb.add(check);
        return tb;
    }

    private JButton tbBtn(String label, VectorIcon.Type iconType, Runnable action) {
        JButton b = new JButton(label, new VectorIcon(iconType,14,Theme.TEXT_MAIN));
        b.setBackground(Theme.SURFACE_COLOR); b.setForeground(Theme.TEXT_MAIN);
        b.setFont(Theme.UI_FONT_SMALL); b.setFocusPainted(false); b.setOpaque(true);
        b.setBorderPainted(false); b.setBorder(BorderFactory.createEmptyBorder(6,10,6,10));
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        b.addActionListener(e -> action.run());
        b.addMouseListener(new MouseAdapter() {
            public void mouseEntered(MouseEvent e) { b.setBackground(Theme.CURRENT_LINE); }
            public void mouseExited(MouseEvent e)  { b.setBackground(Theme.SURFACE_COLOR); }
        });
        return b;
    }

    private JSeparator sep() {
        JSeparator s = new JSeparator(JSeparator.VERTICAL);
        s.setPreferredSize(new Dimension(1,20));
        s.setForeground(Theme.BORDER_COLOR);
        return s;
    }

    // -----------------------------------------------------------------------
    // Actions
    // -----------------------------------------------------------------------
    private void toggleSidebar() {
        sidebarVisible = !sidebarVisible;
        fileExplorer.setVisible(sidebarVisible);
        mainSplit.setDividerLocation(sidebarVisible ? 220 : 0);
        mainSplit.revalidate(); mainSplit.repaint();
    }

    private void updateTabColors() {
        int selected = tabbedPane.getSelectedIndex();
        for (int i = 0; i < tabbedPane.getTabCount(); i++) {
            Component tc = tabbedPane.getTabComponentAt(i);
            if (tc instanceof JPanel)
                for (Component c : ((JPanel) tc).getComponents())
                    if (c instanceof JLabel)
                        c.setForeground(i==selected ? Theme.TAB_SELECTED_FG : Theme.TAB_UNSELECTED_FG);
        }
        tabbedPane.repaint();
    }

    private void checkCode() {
        if (currentEditor == null) { status("No file open"); return; }
        String code = currentEditor.textPane.getText();
        if (code.trim().isEmpty()) { terminalPanel.clear(); status("Empty file — nothing to check"); return; }
        File   savedFile = editorFiles.get(currentEditor);
        String fileName  = savedFile != null ? savedFile.getName()
            : tabbedPane.getTitleAt(tabbedPane.indexOfComponent(currentEditor));
        status("Checking\u2026");
        new Thread(() -> {
            ErrorManager em = checker.checkCode(code, fileName);
            SwingUtilities.invokeLater(() -> {
                terminalPanel.displayErrors(em);
                currentEditor.setErrors(em.getErrors());
                if (em.hasErrors())
                    status("Found " + em.getErrorCount() + " error" + (em.getErrorCount()!=1?"s":"")
                        + ", " + em.getWarningCount() + " warning" + (em.getWarningCount()!=1?"s":""));
                else if (em.hasIssues())
                    status("No errors \u2014 " + em.getWarningCount() + " warning" + (em.getWarningCount()!=1?"s":""));
                else status("\u2713 No issues found");
            });
        }).start();
    }

    // -----------------------------------------------------------------------
    // File management — new file with VS Code-like template
    // -----------------------------------------------------------------------
    private void newFile() {
        CodeEditor ed   = new CodeEditor();
        String     name = "Untitled" + (tabbedPane.getTabCount()+1) + ".java";
        ed.textPane.setText(generateClassTemplate(name));
        ed.textPane.addCaretListener(e -> updateCursor());
        tabbedPane.addTab(name, ed);
        tabbedPane.setSelectedComponent(ed);
        currentEditor = ed;
        terminalPanel.setCurrentEditor(ed);
        addCloseTab(tabbedPane.getTabCount()-1, name);
        SwingUtilities.invokeLater(() -> {
            SyntaxHighlighter.applyHighlighting(ed.textPane);
            placeCursorInMainMethod(ed);
        });
        status("New file created with class template");
    }

    private String generateClassTemplate(String fileName) {
        String className;
        if (fileName.startsWith("Untitled")) {
            className = "Main";
        } else {
            className = fileName.endsWith(".java") ? fileName.substring(0, fileName.length()-5) : fileName;
            if (!className.isEmpty() && Character.isLowerCase(className.charAt(0)))
                className = Character.toUpperCase(className.charAt(0)) + className.substring(1);
            className = className.replaceAll("[^a-zA-Z0-9_$]", "_");
        }
        return "public class " + className + " {\n"
             + "    \n"
             + "    public static void main(String[] args) {\n"
             + "        \n"
             + "    }\n"
             + "}\n";
    }

    private void placeCursorInMainMethod(CodeEditor ed) {
        try {
            StyledDocument doc = ed.textPane.getStyledDocument();
            String text = doc.getText(0, doc.getLength());
            int mainPos = text.indexOf("public static void main(String[] args) {");
            if (mainPos != -1) {
                int bracePos = text.indexOf("{", mainPos);
                if (bracePos != -1) {
                    int newlinePos = text.indexOf("\n", bracePos);
                    if (newlinePos != -1) {
                        int cursorPos = newlinePos + 5;
                        ed.textPane.setCaretPosition(Math.min(cursorPos, text.length()));
                        ed.textPane.requestFocus();
                        updateCursor();
                        return;
                    }
                }
            }
        } catch (BadLocationException e) {}
        ed.textPane.setCaretPosition(0);
    }

    private void newFileWithName(String className) {
        if (className == null || className.trim().isEmpty()) return;
        CodeEditor ed       = new CodeEditor();
        String     fileName = className + ".java";
        ed.textPane.setText(generateClassTemplate(fileName));
        ed.textPane.addCaretListener(e -> updateCursor());
        tabbedPane.addTab(fileName, ed);
        tabbedPane.setSelectedComponent(ed);
        currentEditor = ed;
        terminalPanel.setCurrentEditor(ed);
        addCloseTab(tabbedPane.getTabCount()-1, fileName);
        SwingUtilities.invokeLater(() -> {
            SyntaxHighlighter.applyHighlighting(ed.textPane);
            placeCursorInMainMethod(ed);
        });
        status("Created " + fileName);
    }

    private void renameFileAndUpdateTemplate(int tabIndex, String oldTitle, String newTitle) {
        if (!newTitle.endsWith(".java")) newTitle += ".java";
        Component comp = tabbedPane.getComponentAt(tabIndex);
        if (!(comp instanceof CodeEditor)) return;
        CodeEditor ed = (CodeEditor) comp;
        String oldCN = oldTitle.endsWith(".java") ? oldTitle.substring(0, oldTitle.length()-5) : oldTitle;
        String newCN = newTitle.endsWith(".java") ? newTitle.substring(0, newTitle.length()-5) : newTitle;
        try {
            String code = ed.textPane.getText();
            String updated = code.replaceAll("\\b" + Pattern.quote(oldCN) + "\\b", newCN);
            if (!updated.equals(code)) {
                ed.textPane.setText(updated);
                SyntaxHighlighter.applyHighlighting(ed.textPane);
            }
        } catch (Exception ignored) {}
        File f = editorFiles.get(ed);
        if (f != null) {
            File nf = new File(f.getParentFile(), newTitle);
            if (f.renameTo(nf)) { editorFiles.put(ed, nf); status("Renamed to " + newTitle); }
            else status("Failed to rename file on disk.");
        }
    }

    private void openFile() {
        JFileChooser fc = new JFileChooser();
        Theme.themeFileChooser(fc);
        fc.setFileFilter(new javax.swing.filechooser.FileFilter() {
            public boolean accept(File f) { return f.isDirectory() || f.getName().endsWith(".java"); }
            public String getDescription() { return "Java Files (*.java)"; }
        });
        if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) openFromExplorer(fc.getSelectedFile());
    }

    private void openFromExplorer(File file) {
        for (Map.Entry<CodeEditor,File> en : editorFiles.entrySet())
            if (en.getValue().equals(file)) { tabbedPane.setSelectedComponent(en.getKey()); return; }
        try {
            String     content = new String(Files.readAllBytes(file.toPath()));
            CodeEditor ed      = new CodeEditor();
            ed.textPane.setText(content);
            ed.textPane.addCaretListener(e -> updateCursor());
            tabbedPane.addTab(file.getName(), ed);
            tabbedPane.setSelectedComponent(ed);
            currentEditor = ed;
            terminalPanel.setCurrentEditor(ed);
            editorFiles.put(ed, file);
            addCloseTab(tabbedPane.getTabCount()-1, file.getName());
            status("Opened: " + file.getName());
            SyntaxHighlighter.applyHighlighting(ed.textPane);
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(this, "Could not open: " + ex.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void saveFile() {
        if (currentEditor == null) return;
        File f = editorFiles.get(currentEditor);
        if (f == null) { saveFileAs(); return; }
        try { Files.write(f.toPath(), currentEditor.textPane.getText().getBytes()); status("Saved: " + f.getName()); }
        catch (IOException ex) { status("Save error: " + ex.getMessage()); }
    }

    private void saveFileAs() {
        if (currentEditor == null) return;
        JFileChooser fc = new JFileChooser();
        Theme.themeFileChooser(fc);
        fc.setFileFilter(new javax.swing.filechooser.FileFilter() {
            public boolean accept(File f) { return f.isDirectory() || f.getName().endsWith(".java"); }
            public String getDescription() { return "Java Files (*.java)"; }
        });
        if (fc.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
            File f = fc.getSelectedFile();
            if (!f.getName().endsWith(".java")) f = new File(f.getAbsolutePath()+".java");
            try {
                Files.write(f.toPath(), currentEditor.textPane.getText().getBytes());
                editorFiles.put(currentEditor, f);
                int idx = tabbedPane.indexOfComponent(currentEditor);
                if (idx >= 0) {
                    tabbedPane.setTitleAt(idx, f.getName());
                    Component tc = tabbedPane.getTabComponentAt(idx);
                    if (tc instanceof JPanel)
                        for (Component c : ((JPanel) tc).getComponents())
                            if (c instanceof JLabel) ((JLabel) c).setText(f.getName()+"  ");
                }
                status("Saved as: " + f.getName());
                fileExplorer.setDirectory(f.getParentFile());
            } catch (IOException ex) { status("Save error: " + ex.getMessage()); }
        }
    }

    private void showGoToLine() {
        if (currentEditor == null) return;
        String s = JOptionPane.showInputDialog(this, "Go to line:", "Go to Line", JOptionPane.PLAIN_MESSAGE);
        if (s != null && !s.trim().isEmpty()) {
            try { currentEditor.goToLine(Integer.parseInt(s.trim())); }
            catch (NumberFormatException ex) {
                JOptionPane.showMessageDialog(this, "Enter a valid number", "Bad Input", JOptionPane.WARNING_MESSAGE);
            }
        }
    }

    private void updateCursor() {
        if (currentEditor == null) return;
        int     line = currentEditor.getCurrentLine();
        int     pos  = currentEditor.textPane.getCaretPosition();
        Element root = currentEditor.textPane.getDocument().getDefaultRootElement();
        if (line > 0 && line <= root.getElementCount()) {
            int col = pos - root.getElement(line-1).getStartOffset() + 1;
            cursorLabel.setText("Ln " + line + ", Col " + col);
        }
    }

    private void status(String msg) { statusLabel.setText(msg); }

    // -----------------------------------------------------------------------
    // Tab management
    // -----------------------------------------------------------------------
    private void addCloseTab(int index, String title) {
        JPanel panel = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        panel.setOpaque(false);
        JLabel lbl = new JLabel(title + "  ");
        lbl.setFont(Theme.UI_FONT_SMALL);
        lbl.setForeground(Theme.TAB_UNSELECTED_FG);
        JButton x = new JButton("\u00D7");
        x.setFont(new Font("Segoe UI", Font.BOLD, 13));
        x.setForeground(Theme.TEXT_MUTED);
        x.setBorder(BorderFactory.createEmptyBorder());
        x.setContentAreaFilled(false); x.setFocusPainted(false);
        x.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        x.addMouseListener(new MouseAdapter() {
            public void mouseEntered(MouseEvent e) { x.setForeground(Theme.DANGER_COLOR); }
            public void mouseExited(MouseEvent e)  { x.setForeground(Theme.TEXT_MUTED); }
        });
        x.addActionListener(e -> {
            int idx = tabbedPane.indexOfTabComponent(panel);
            if (idx >= 0) {
                Component comp = tabbedPane.getComponentAt(idx);
                tabbedPane.remove(idx);
                if (comp instanceof CodeEditor) {
                    editorFiles.remove(comp);
                    if (comp == currentEditor) currentEditor = null;
                }
                updateTabColors();
            }
        });
        panel.addMouseListener(new MouseAdapter() {
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) {
                    int idx = tabbedPane.indexOfTabComponent(panel);
                    if (idx >= 0) {
                        String oldTitle  = lbl.getText().trim();
                        String newTitle  = (String) JOptionPane.showInputDialog(
                            JavaErrorCheckerIDE.this, "Rename file:", "Rename",
                            JOptionPane.PLAIN_MESSAGE, null, null, oldTitle);
                        if (newTitle != null && !newTitle.trim().isEmpty()) {
                            if (!newTitle.endsWith(".java")) newTitle += ".java";
                            lbl.setText(newTitle + "  ");
                            tabbedPane.setTitleAt(idx, newTitle);
                            renameFileAndUpdateTemplate(idx, oldTitle, newTitle);
                        }
                    }
                }
            }
        });
        panel.add(lbl); panel.add(x);
        tabbedPane.setTabComponentAt(index, panel);
        SwingUtilities.invokeLater(this::updateTabColors);
    }

    private void switchToNextTab() {
        int n = tabbedPane.getTabCount(); if (n <= 1) return;
        int next = (tabbedPane.getSelectedIndex() + 1) % n;
        tabbedPane.setSelectedIndex(next);
        Component c = tabbedPane.getComponentAt(next);
        if (c instanceof CodeEditor) { currentEditor = (CodeEditor) c; terminalPanel.setCurrentEditor(currentEditor); }
        status("Switched to: " + tabbedPane.getTitleAt(next));
    }

    private void switchToPreviousTab() {
        int n = tabbedPane.getTabCount(); if (n <= 1) return;
        int prev = (tabbedPane.getSelectedIndex() - 1 + n) % n;
        tabbedPane.setSelectedIndex(prev);
        Component c = tabbedPane.getComponentAt(prev);
        if (c instanceof CodeEditor) { currentEditor = (CodeEditor) c; terminalPanel.setCurrentEditor(currentEditor); }
        status("Switched to: " + tabbedPane.getTitleAt(prev));
    }

    private void switchToTab(int index) {
        if (index < 0 || index >= tabbedPane.getTabCount()) return;
        tabbedPane.setSelectedIndex(index);
        Component c = tabbedPane.getComponentAt(index);
        if (c instanceof CodeEditor) { currentEditor = (CodeEditor) c; terminalPanel.setCurrentEditor(currentEditor); }
        status("Switched to: " + tabbedPane.getTitleAt(index));
    }

    private void showNewTabDialog() {
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setBackground(Theme.APP_BG);
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(5,10,5,10);
        gbc.fill   = GridBagConstraints.HORIZONTAL;

        JLabel label = new JLabel("Enter class name:");
        label.setForeground(Theme.TEXT_MAIN); label.setFont(Theme.UI_FONT);

        String    defaultName = "NewClass" + (tabbedPane.getTabCount()+1);
        JTextField tf = new JTextField(defaultName, 20);
        tf.setBackground(Theme.SURFACE_COLOR); tf.setForeground(Theme.TEXT_MAIN);
        tf.setCaretColor(Theme.TEXT_MAIN);
        tf.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createLineBorder(Theme.BORDER_COLOR),
            BorderFactory.createEmptyBorder(5,8,5,8)));
        tf.setFont(Theme.CODE_FONT);

        JPanel suggPanel = new JPanel(new FlowLayout(FlowLayout.LEFT,5,5));
        suggPanel.setBackground(Theme.APP_BG);
        for (String sug : new String[]{"Main","Helper","Service","Controller","Model","Util",
                                        "Manager","Factory","Builder","Handler","Processor"}) {
            JButton sb = new JButton(sug);
            sb.setFont(Theme.UI_FONT_SMALL); sb.setBackground(Theme.SURFACE_COLOR);
            sb.setForeground(Theme.CYAN_COLOR); sb.setBorder(BorderFactory.createEmptyBorder(3,8,3,8));
            sb.setFocusPainted(false); sb.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            sb.addActionListener(e -> tf.setText(sug));
            sb.addMouseListener(new MouseAdapter() {
                public void mouseEntered(MouseEvent e) { sb.setBackground(Theme.CURRENT_LINE); }
                public void mouseExited(MouseEvent e)  { sb.setBackground(Theme.SURFACE_COLOR); }
            });
            suggPanel.add(sb);
        }

        gbc.gridx=0; gbc.gridy=0; panel.add(label,  gbc);
        gbc.gridy=1;              panel.add(tf,      gbc);
        gbc.gridy=2;              panel.add(suggPanel,gbc);
        tf.selectAll();

        int result = JOptionPane.showConfirmDialog(this, panel, "New Java Class",
            JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (result != JOptionPane.OK_OPTION) return;
        String className = tf.getText().trim();
        if (className.isEmpty()) return;
        if (!Character.isJavaIdentifierStart(className.charAt(0))) {
            JOptionPane.showMessageDialog(this,
                "Invalid class name. Must start with a letter, underscore, or dollar sign.",
                "Invalid Name", JOptionPane.ERROR_MESSAGE);
            return;
        }
        for (char c : className.toCharArray()) {
            if (!Character.isJavaIdentifierPart(c)) {
                JOptionPane.showMessageDialog(this,
                    "Invalid class name. Can only contain letters, digits, underscores, and dollar signs.",
                    "Invalid Name", JOptionPane.ERROR_MESSAGE);
                return;
            }
        }
        newFileWithName(className);
    }

    // -----------------------------------------------------------------------
    // Keyboard shortcuts
    // -----------------------------------------------------------------------
    private void setupKeys() {
        InputMap im = getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW);
        ActionMap am = getRootPane().getActionMap();
        int ctrl = Toolkit.getDefaultToolkit().getMenuShortcutKeyMask();

        bind(im, am, KeyEvent.VK_N,     ctrl,                              this::newFile);
        bind(im, am, KeyEvent.VK_O,     ctrl,                              this::openFile);
        bind(im, am, KeyEvent.VK_S,     ctrl,                              this::saveFile);
        bind(im, am, KeyEvent.VK_S,     ctrl|InputEvent.SHIFT_DOWN_MASK,   this::saveFileAs);
        bind(im, am, KeyEvent.VK_Z,     ctrl,                              () -> { if (currentEditor!=null) currentEditor.undo(); });
        bind(im, am, KeyEvent.VK_Y,     ctrl,                              () -> { if (currentEditor!=null) currentEditor.redo(); });
        bind(im, am, KeyEvent.VK_SLASH, ctrl,                              () -> { if (currentEditor!=null) currentEditor.toggleLineComment(); });
        bind(im, am, KeyEvent.VK_G,     ctrl,                              this::showGoToLine);
        bind(im, am, KeyEvent.VK_ENTER, ctrl,                              this::checkCode);
        bind(im, am, KeyEvent.VK_L,     ctrl,                              () -> terminalPanel.clear());
        bind(im, am, KeyEvent.VK_B,     ctrl,                              this::toggleSidebar);
        bind(im, am, KeyEvent.VK_T,     ctrl,                              this::showNewTabDialog);
        bind(im, am, KeyEvent.VK_TAB,   ctrl,                              this::switchToNextTab);
        bind(im, am, KeyEvent.VK_TAB,   ctrl|InputEvent.SHIFT_DOWN_MASK,   this::switchToPreviousTab);
        bind(im, am, KeyEvent.VK_W,     ctrl,                              () -> {
            int i = tabbedPane.getSelectedIndex();
            if (i >= 0) {
                Component c = tabbedPane.getComponentAt(i);
                tabbedPane.remove(i);
                if (c instanceof CodeEditor) { editorFiles.remove(c); if (c==currentEditor) currentEditor=null; }
                updateTabColors();
            }
        });
        for (int i = 0; i < 9; i++) {
            final int idx = i;
            bind(im, am, KeyEvent.VK_1+i, ctrl, () -> switchToTab(idx));
        }
        bind(im, am, KeyEvent.VK_0, ctrl, () -> { int last=tabbedPane.getTabCount()-1; if (last>=0) switchToTab(last); });
    }

    private void bind(InputMap im, ActionMap am, int key, int mod, Runnable r) {
        String name = "k_"+key+"_"+mod;
        im.put(KeyStroke.getKeyStroke(key, mod), name);
        am.put(name, new AbstractAction() { public void actionPerformed(ActionEvent e) { r.run(); } });
    }

    // -----------------------------------------------------------------------
    // Entry point
    // -----------------------------------------------------------------------
    public static void main(String[] args) {
        try {
            UIManager.setLookAndFeel(UIManager.getCrossPlatformLookAndFeelClassName());
            UIManager.put("Panel.background",              Theme.APP_BG);
            UIManager.put("OptionPane.background",         Theme.APP_BG);
            UIManager.put("OptionPane.foreground",         Theme.TEXT_MAIN);
            UIManager.put("OptionPane.messageForeground",  Theme.TEXT_MAIN);
            UIManager.put("OptionPane.buttonBackground",   Theme.SURFACE_COLOR);
            UIManager.put("OptionPane.buttonForeground",   Theme.TEXT_MAIN);
            UIManager.put("OptionPane.inputBackground",    Theme.SURFACE_COLOR);
            UIManager.put("OptionPane.inputForeground",    Theme.TEXT_MAIN);
            UIManager.put("TextField.background",          Theme.SURFACE_COLOR);
            UIManager.put("TextField.foreground",          Theme.TEXT_MAIN);
            UIManager.put("TextField.caretForeground",     Theme.TEXT_MAIN);
            UIManager.put("TextField.selectionBackground", Theme.CURRENT_LINE);
            UIManager.put("TextField.selectionForeground", Theme.TEXT_MAIN);
            UIManager.put("Button.font",                   Theme.UI_FONT);
            UIManager.put("TabbedPane.background",         Theme.SURFACE_COLOR);
            UIManager.put("TabbedPane.foreground",         Theme.TAB_UNSELECTED_FG);
            UIManager.put("TabbedPane.selected",           Theme.TAB_SELECTED_BG);
            UIManager.put("TabbedPane.selectedForeground", Theme.TAB_SELECTED_FG);
            UIManager.put("TabbedPane.contentAreaColor",   Theme.APP_BG);
            UIManager.put("FileChooser.background",        Theme.APP_BG);
            UIManager.put("FileChooser.foreground",        Theme.TEXT_MAIN);
            UIManager.put("FileChooser.viewBackground",    Theme.APP_BG);
            UIManager.put("FileChooser.controlBackground", Theme.SURFACE_COLOR);
        } catch (Exception ignore) {}
        SwingUtilities.invokeLater(() -> new JavaErrorCheckerIDE().setVisible(true));
    }
}