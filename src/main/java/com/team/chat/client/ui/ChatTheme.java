package com.team.chat.client.ui;

import java.awt.*;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

final class ChatTheme {
    static final Color BACKGROUND = new Color(0xF5F3FB), SURFACE = Color.WHITE,
            PURPLE = new Color(0x8970C9), PALE = new Color(0xEEE8FC), TEXT = new Color(0x312D43),
            MUTED = new Color(0x807A92), LINE = new Color(0xE8E4F0), RAIL = new Color(0x51436C);
    static Font font(int style, int size) { return new Font("Microsoft YaHei UI", style, size); }
    static void install() {
        try { UIManager.setLookAndFeel(UIManager.getCrossPlatformLookAndFeelClassName()); }
        catch (Exception ignored) { }
        for (var key : java.util.Collections.list(UIManager.getDefaults().keys()))
            if (key.toString().endsWith(".font")) UIManager.put(key, font(Font.PLAIN, 14));
        UIManager.put("TextField.caretForeground", TEXT);
        UIManager.put("TextArea.caretForeground", TEXT);
        UIManager.put("ScrollBar.width", 8);
        UIManager.put("OptionPane.background", SURFACE);
        UIManager.put("Panel.background", SURFACE);
    }
    static JPanel panel(LayoutManager layout, Color color) { JPanel p = new JPanel(layout); p.setBackground(color); return p; }
    static JLabel label(String text, int size, Color color) {
        JLabel l = new JLabel(text); l.setFont(font(Font.PLAIN, size)); l.setForeground(color);
        l.setMaximumSize(new Dimension(Integer.MAX_VALUE, l.getPreferredSize().height + 2)); return l;
    }
    static JTextField input(String initial) {
        JTextField f = new JTextField(initial); decorate(f); return f;
    }
    static void decorate(JTextField f) {
        f.setFont(font(Font.PLAIN, 15)); f.setForeground(TEXT); f.setBackground(new Color(0xFAF9FD));
        f.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(LINE), new EmptyBorder(11, 12, 11, 12)));
        f.setPreferredSize(new Dimension(280, 46));
    }
    static JButton button(String text, boolean primary) {
        JButton b = new JButton(text) {
            @Override protected void paintComponent(Graphics graphics) {
                Graphics2D g = (Graphics2D) graphics.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                Color base = primary ? PURPLE : PALE;
                if (!isEnabled()) base = new Color(0xE8E4EF);
                else if (getModel().isRollover()) base = primary ? new Color(0x7860B9) : new Color(0xE2D9F7);
                g.setColor(base); g.fillRoundRect(0, 0, getWidth(), getHeight(), 16, 16); g.dispose();
                super.paintComponent(graphics);
            }
        };
        b.setContentAreaFilled(false); b.setBorderPainted(false); b.setFocusPainted(false);
        b.setForeground(primary ? Color.WHITE : new Color(0x6B549F));
        b.setFont(font(Font.BOLD, 14)); b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        b.setBorder(new EmptyBorder(10, 18, 10, 18)); return b;
    }
    static JPanel vertical(Color color) { JPanel p = panel(null, color); p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS)); return p; }
    static void gap(JPanel p, int height) { p.add(Box.createVerticalStrut(height)); }
    static JScrollPane scroll(Component c) {
        JScrollPane s = new JScrollPane(c); s.setBorder(null); s.getViewport().setBackground(BACKGROUND);
        s.getVerticalScrollBar().setUnitIncrement(24); return s;
    }
    static class Avatar extends JComponent {
        private final String text; private final int size; private final Color color;
        Avatar(String text, int size, Color color) { this.text = text; this.size = size; this.color = color; setPreferredSize(new Dimension(size, size)); }
        @Override protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create(); g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(color); g.fillRoundRect(0, 0, size, size, size / 3, size / 3);
            g.setColor(new Color(0x705598)); g.setFont(font(Font.BOLD, size / 3));
            FontMetrics fm = g.getFontMetrics(); g.drawString(text, (size - fm.stringWidth(text)) / 2, (size - fm.getHeight()) / 2 + fm.getAscent()); g.dispose();
        }
    }
}
