package utils;

import java.awt.*;
import javax.swing.*;
import javax.swing.text.JTextComponent;

public class Theme {
    public static final Color APP_BG           = new Color(0x282a36);
    public static final Color SURFACE_COLOR    = new Color(0x21222c);
    public static final Color SIDEBAR_COLOR    = new Color(0x21222c);
    public static final Color CURRENT_LINE     = new Color(0x44475a);
    public static final Color BORDER_COLOR     = new Color(0x44475a);
    public static final Color TEXT_MAIN        = new Color(0xf8f8f2);
    public static final Color TEXT_MUTED       = new Color(0x6272a4);
    public static final Color PRIMARY_COLOR    = new Color(0xbd93f9);
    public static final Color PRIMARY_HOVER    = new Color(0xd0b3ff);
    public static final Color SUCCESS_COLOR    = new Color(0x50fa7b);
    public static final Color DANGER_COLOR     = new Color(0xff5555);
    public static final Color CYAN_COLOR       = new Color(0x8be9fd);
    public static final Color ORANGE_COLOR     = new Color(0xffb86c);
    public static final Color PINK_COLOR       = new Color(0xff79c6);
    public static final Color YELLOW_COLOR     = new Color(0xf1fa8c);
    public static final Color WARNING_COLOR    = new Color(0xf1fa8c);
    public static final Color COMMENT_COLOR    = new Color(0x6272a4);
    public static final Color KEYWORD_COLOR    = new Color(0xff79c6);
    public static final Color STRING_COLOR     = new Color(0xf1fa8c);
    public static final Color NUMBER_COLOR     = new Color(0xbd93f9);
    public static final Color ANNOTATION_COLOR = new Color(0x8be9fd);
    public static final Color TYPE_COLOR       = new Color(0x8be9fd);

    public static final Color TAB_SELECTED_BG   = new Color(0xbd93f9);
    public static final Color TAB_SELECTED_FG   = Color.WHITE;
    public static final Color TAB_UNSELECTED_BG = new Color(0x21222c);
    public static final Color TAB_UNSELECTED_FG = new Color(0xc9a0f5);

    public static final Font CODE_FONT     = new Font("Consolas", Font.PLAIN, 14);
    public static final Font UI_FONT       = new Font("Segoe UI", Font.PLAIN, 13);
    public static final Font UI_FONT_SMALL = new Font("Segoe UI", Font.PLAIN, 12);
    public static final Font UI_FONT_BOLD  = new Font("Segoe UI", Font.BOLD,  12);
    public static final Font TERMINAL_FONT = new Font("Consolas", Font.PLAIN, 13);

    public static void themeFileChooser(JFileChooser fc) {
        fc.setBackground(APP_BG);
        fc.setForeground(TEXT_MAIN);
        for (Component c : fc.getComponents()) themeComponent(c);
        if (fc.getAccessory() != null) themeComponent(fc.getAccessory());
    }

    private static void themeComponent(Component c) {
        if (c == null) return;
        c.setBackground(APP_BG);
        c.setForeground(TEXT_MAIN);
        if (c instanceof AbstractButton) {
            ((AbstractButton) c).setBackground(SURFACE_COLOR);
            ((AbstractButton) c).setForeground(TEXT_MAIN);
            ((AbstractButton) c).setFocusPainted(false);
        } else if (c instanceof JTextComponent) {
            c.setBackground(APP_BG);
            c.setForeground(TEXT_MAIN);
            ((JTextComponent) c).setCaretColor(TEXT_MAIN);
        } else if (c instanceof JComboBox) {
            c.setBackground(SURFACE_COLOR);
            c.setForeground(TEXT_MAIN);
        } else if (c instanceof JList) {
            c.setBackground(APP_BG);
            c.setForeground(TEXT_MAIN);
        } else if (c instanceof JTree) {
            c.setBackground(APP_BG);
            c.setForeground(TEXT_MAIN);
        }
        if (c instanceof Container)
            for (Component child : ((Container) c).getComponents()) themeComponent(child);
    }
}