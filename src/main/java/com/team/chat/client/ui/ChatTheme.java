package com.team.chat.client.ui;

import java.awt.*;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

final class ChatTheme {
    static final Color BACKGROUND = new Color(0xEEE3D4), SURFACE = new Color(0xF8F1E7),
            PURPLE = new Color(0xB95535), PALE = new Color(0xDCD4E8), TEXT = new Color(0x303B59),
            MUTED = new Color(0x85808A), LINE = new Color(0xDDCEBB), RAIL = new Color(0x334263);
    static Font titleFont(int size){return new Font("SimSun",Font.BOLD,size);}
    static Font hand(int style,int size){return new Font("KaiTi",style,size);}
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
        UIManager.put("ComboBox.background", SURFACE);
        UIManager.put("ComboBox.selectionBackground", PALE);
        UIManager.put("ComboBox.selectionForeground", TEXT);
        UIManager.put("ProgressBar.selectionForeground", Color.WHITE);
        UIManager.put("ProgressBar.selectionBackground", TEXT);
        UIManager.put("SplitPane.background", BACKGROUND);
        UIManager.put("ScrollBar.thumb", new Color(0xD4CCBA));
        UIManager.put("ScrollBar.track", BACKGROUND);
        UIManager.put("MenuItem.font",hand(Font.PLAIN,18));
        UIManager.put("MenuItem.background",SURFACE);UIManager.put("MenuItem.selectionBackground",PALE);
        UIManager.put("MenuItem.selectionForeground",TEXT);UIManager.put("PopupMenu.background",SURFACE);
        UIManager.put("MenuItem.border",new EmptyBorder(8,12,8,12));
    }
    static JPanel paperColumn(){JPanel p=vertical(SURFACE);p.setOpaque(false);return p;}
    static JPanel clear(LayoutManager layout){JPanel p=new JPanel(layout);p.setOpaque(false);return p;}
    static JPanel clearColumn(){JPanel p=clear(null);p.setLayout(new BoxLayout(p,BoxLayout.Y_AXIS));return p;}
    static JPanel panel(LayoutManager layout, Color color) { JPanel p = new JPanel(layout); p.setBackground(color); return p; }
    static JLabel label(String text, int size, Color color) {
        JLabel l = new JLabel(text); l.setFont(size>=18?hand(Font.BOLD,size+3):font(Font.PLAIN,size)); l.setForeground(color);
        l.putClientProperty("html.disable", true); l.setAlignmentX(0);
        l.setMaximumSize(new Dimension(Integer.MAX_VALUE, l.getPreferredSize().height + 2)); return l;
    }
    static JTextField input(String initial) {
        JTextField f = new JTextField(initial); decorate(f); return f;
    }
    static void decorate(JTextField f) {
        f.setAlignmentX(0);
        f.setFont(font(Font.PLAIN, 14)); f.setForeground(TEXT); f.setBackground(SURFACE);
        f.setSelectionColor(new Color(0xE5DEC9));
        f.setBorder(new RoundBorder(LINE, 12, 11, 14));
        f.addFocusListener(new java.awt.event.FocusAdapter() {
            public void focusGained(java.awt.event.FocusEvent e) { f.setBorder(new RoundBorder(new Color(0x637A8A), 12, 11, 14)); }
            public void focusLost(java.awt.event.FocusEvent e) { f.setBorder(new RoundBorder(LINE, 12, 11, 14)); }
        });
        f.setPreferredSize(new Dimension(280, 46));
    }
    static JButton button(String text,boolean primary){
        JButton b=new JButton(text){
            protected void paintComponent(Graphics graphics){
                Graphics2D g=PostalArt.quality(graphics);
                Color fill=!isEnabled()?new Color(0xE5DFD6):primary?PURPLE:SURFACE;
                if(isEnabled()&&getModel().isRollover())fill=primary?new Color(0xC86B48):new Color(0xEDE5F0);
                int shift=getModel().isPressed()?2:0;g.translate(0,shift);
                PostalArt.paper(g,getWidth(),getHeight()-shift,fill);
                if(ButtonInteraction.showFocus(this)){g.setColor(new Color(0x7282A3));g.setStroke(new BasicStroke(1));g.drawRoundRect(4,4,getWidth()-13,getHeight()-14,13,13);}
                g.dispose();super.paintComponent(graphics);
            }
        };b.setContentAreaFilled(false);b.setBorderPainted(false);b.setFocusPainted(false);
        b.setForeground(primary?Color.WHITE:TEXT);b.setFont(hand(Font.BOLD,17));
        b.setIcon(LineIcon.forText(text));b.setIconTextGap(7);b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        b.setBorder(new EmptyBorder(10,14,13,17));ButtonInteraction.install(b);return b;
    }
    static JPanel card(LayoutManager layout,Color color){
        JPanel p=new JPanel(layout){
            protected void paintComponent(Graphics graphics){
                Graphics2D g=PostalArt.quality(graphics);PostalArt.paper(g,getWidth(),getHeight(),getBackground());g.dispose();
            }
        };p.setOpaque(false);p.setBackground(color);return p;
    }
    static JLabel badge(String text) {
        JLabel l = new JLabel(text) {
            protected void paintComponent(Graphics graphics) {
                Graphics2D g=(Graphics2D)graphics.create();g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(PALE);g.fillRoundRect(0,0,getWidth(),getHeight(),8,8);g.dispose();super.paintComponent(graphics);
            }
        };l.setFont(font(Font.PLAIN,11));l.setForeground(TEXT);l.putClientProperty("html.disable",true);l.setAlignmentX(0);
        l.setBorder(new EmptyBorder(6,10,6,10));
        Dimension size=new Dimension(l.getFontMetrics(l.getFont()).stringWidth(text)+32,28);
        l.setPreferredSize(size);l.setMinimumSize(size);l.setMaximumSize(size);return l;
    }
    static JProgressBar progressBar(){
        JProgressBar bar=new JProgressBar(0,100){
            protected void paintComponent(Graphics graphics){
                Graphics2D g=(Graphics2D)graphics.create();g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
                int w=getWidth(),h=getHeight();g.setColor(PALE);g.fillRoundRect(0,0,w,h,12,12);
                g.setColor(PURPLE);g.fillRoundRect(0,0,(int)(w*getPercentComplete()),h,12,12);
                if(isStringPainted()){g.setFont(font(Font.PLAIN,11));g.setColor(TEXT);FontMetrics f=g.getFontMetrics();g.drawString(getString(),(w-f.stringWidth(getString()))/2,(h-f.getHeight())/2+f.getAscent());}g.dispose();
            }
        };bar.setBorderPainted(false);return bar;
    }
    static class RoundBorder extends javax.swing.border.AbstractBorder {
        private final Color color; private final int radius, vertical, horizontal;
        RoundBorder(Color color,int radius,int vertical,int horizontal) { this.color=color;this.radius=radius;this.vertical=vertical;this.horizontal=horizontal; }
        public Insets getBorderInsets(Component c) { return new Insets(vertical,horizontal,vertical,horizontal); }
        public Insets getBorderInsets(Component c, Insets i) { i.set(vertical,horizontal,vertical,horizontal); return i; }
        public void paintBorder(Component c,Graphics graphics,int x,int y,int w,int h) {
            Graphics2D g=(Graphics2D)graphics.create();g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(color);g.setStroke(new BasicStroke(1f));g.drawRoundRect(x+1,y+1,w-3,h-3,radius,radius);g.dispose();
        }
    }
    static JPanel vertical(Color color) { JPanel p = panel(null, color); p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS)); return p; }
    static void gap(JPanel p, int height) { p.add(Box.createVerticalStrut(height)); }
    static JScrollPane scroll(Component c) {
        JScrollPane s = new JScrollPane(c); s.setBorder(null);s.setOpaque(false);s.getViewport().setOpaque(false);s.getViewport().setBackground(SURFACE);
        s.getVerticalScrollBar().setUnitIncrement(24);
        s.getVerticalScrollBar().setUI(new javax.swing.plaf.basic.BasicScrollBarUI(){
            protected JButton createDecreaseButton(int direction){JButton b=new JButton();b.setPreferredSize(new Dimension(0,0));return b;}
            protected JButton createIncreaseButton(int direction){return createDecreaseButton(direction);}
            protected void paintTrack(Graphics g,JComponent c,Rectangle r){}
            protected void paintThumb(Graphics graphics,JComponent c,Rectangle r){Graphics2D g=(Graphics2D)graphics.create();g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);g.setColor(new Color(0xC7C3B4));g.fillRoundRect(r.x+2,r.y+2,Math.max(3,r.width-4),Math.max(5,r.height-4),7,7);g.dispose();}
        });
        s.getVerticalScrollBar().setOpaque(false);
        s.getHorizontalScrollBar().setOpaque(false);
        return s;
    }
    static class Avatar extends JComponent {
        private String text; private final int size; private final Color color;
        Avatar(String text, int size, Color color) { this.text = text; this.size = size; this.color = color;setAlignmentX(0); setPreferredSize(new Dimension(size, size));setMaximumSize(new Dimension(size,size));setMinimumSize(new Dimension(size,size)); }
        void setKey(String key){text=key;repaint();}
        @Override protected void paintComponent(Graphics graphics){
            Graphics2D g=PostalArt.quality(graphics);PostalArt.avatar(g,text,size);g.dispose();
        }
    }
}
