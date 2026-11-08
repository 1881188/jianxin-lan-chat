package com.team.chat.client.ui;

import java.awt.*;
import java.awt.geom.*;
import javax.swing.*;

/** Real focusable controls placed over the reference's blank paper slots. */
final class ReferenceControls {
    private static final Color INK=new Color(0x202E64);
    private ReferenceControls() { }
    /** A separate index tab tucked under the left edge of the blue paper sheet. */
    static JButton edgeTab(String name, String title, boolean people) {
        JButton tab = new JButton(title) {
            @Override protected void paintComponent(Graphics graphics) {
                Graphics2D g = ReferenceSkin.quality(graphics);
                double scale = Math.min(getWidth()/52.,getHeight()/(people?170.:96.));
                g.scale(scale, scale);
                double w=getWidth()/scale,h=getHeight()/scale;
                Path2D shape=new Path2D.Double();
                shape.moveTo(w,2);shape.lineTo(23,2);shape.quadTo(2,2,2,24);
                shape.lineTo(2,h-24);shape.quadTo(2,h-5,23,h-5);shape.lineTo(w,h-5);shape.closePath();
                g.translate(2,4);g.setColor(new Color(0,0,0,70));g.fill(shape);g.translate(-2,-4);
                g.setPaint(new GradientPaint(0,0,new Color(0xFFF5E7),0,(float)h,new Color(0xF4D8BB)));g.fill(shape);
                PostalArt.texture(g,shape);g.setColor(new Color(0xCBA486));g.setStroke(new BasicStroke(.8f));g.draw(shape);
                g.setColor(new Color(0x162945));
                if(people){
                    g.fillOval(23,15,7,7);g.fillRoundRect(21,23,11,9,4,4);
                    g.fillOval(14,19,5,5);g.fillRoundRect(12,25,7,7,3,3);
                    g.fillOval(34,19,5,5);g.fillRoundRect(33,25,7,7,3,3);
                }
                g.setFont(new Font("SimSun",Font.BOLD,23));FontMetrics fm=g.getFontMetrics();
                int baseline=people?58:36;
                for(int i=0;i<title.length();i++){String c=title.substring(i,i+1);g.drawString(c,(float)((w-fm.stringWidth(c))/2),baseline+i*27);}
                // Edge tabs paint their own lettering, so preserve the group's unread badge explicitly.
                if(getIcon()!=null){
                    Graphics2D badge=(Graphics2D)graphics.create();
                    getIcon().paintIcon(this,badge,getWidth()-getIcon().getIconWidth()-2,3);
                    badge.dispose();
                }
                // The darker fold makes the right edge appear beneath the sidebar.
                g.setPaint(new GradientPaint((float)w-7,0,new Color(16,35,65,0),(float)w,0,new Color(16,35,65,100)));
                g.fill(new Rectangle2D.Double(w-7,3,7,h-9));
                if(getModel().isRollover()){g.setColor(new Color(255,255,255,25));g.fill(shape);}
                if(ButtonInteraction.showFocus(this)){g.setColor(new Color(0x7884A6));g.drawRoundRect(6,6,(int)w-13,(int)h-17,14,14);}
                g.dispose();
            }
        };
        tab.setName(name);tab.setOpaque(false);tab.setContentAreaFilled(false);tab.setBorderPainted(false);
        tab.setFocusPainted(false);tab.setBorder(BorderFactory.createEmptyBorder());tab.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        tab.getAccessibleContext().setAccessibleName(title);ButtonInteraction.install(tab);return tab;
    }

    static JButton paperButton(String name,String text) {
        JButton button=new JButton(text){
            @Override protected void paintComponent(Graphics graphics){
                Graphics2D g=ReferenceSkin.quality(graphics);
                PostalArt.paper(g,getWidth(),getHeight(),getModel().isRollover()?new Color(0xF0E8F4):new Color(0xFFF0DF));
                if(ButtonInteraction.showFocus(this)){g.setColor(new Color(0x8B82A7));g.drawRoundRect(4,4,getWidth()-12,getHeight()-13,16,16);}
                g.dispose();super.paintComponent(graphics);
            }
        };
        button.setName(name);button.setOpaque(false);button.setContentAreaFilled(false);button.setBorderPainted(false);button.setFocusPainted(false);
        button.setBorder(BorderFactory.createEmptyBorder(4,9,8,9));button.setForeground(INK);button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        ButtonInteraction.install(button);return button;
    }
    static JButton button(String name,String text) {
        JButton button=new JButton(text){
            @Override protected void paintComponent(Graphics graphics){
                Graphics2D g=PostalArt.quality(graphics);
                if(getModel().isRollover()&&isEnabled()){
                    g.setColor(new Color(255,250,240,50));g.fillRoundRect(2,2,getWidth()-4,getHeight()-4,14,14);
                }
                if(getModel().isPressed()){
                    g.setColor(new Color(43,37,65,25));g.fillRoundRect(2,2,getWidth()-4,getHeight()-4,14,14);
                }
                if(ButtonInteraction.showFocus(this)){
                    g.setColor(new Color(105,100,132,160));g.setStroke(new BasicStroke(1.2f));
                    g.drawRoundRect(3,3,getWidth()-7,getHeight()-7,12,12);
                }
                g.dispose();super.paintComponent(graphics);
            }
        };
        button.setName(name);button.setOpaque(false);button.setContentAreaFilled(false);button.setBorderPainted(false);
        button.setFocusPainted(false);button.setBorder(BorderFactory.createEmptyBorder());
        button.setForeground(INK);button.setFont(ChatTheme.titleFont(25));
        button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        button.getAccessibleContext().setAccessibleName(text.isBlank()?name:text);ButtonInteraction.install(button);return button;
    }
    static JTextField searchField(){
        return new JTextField(){
            @Override protected void paintComponent(Graphics graphics){
                super.paintComponent(graphics);
                if(getText().isEmpty()){
                    Graphics2D g=PostalArt.quality(graphics);g.setFont(getFont());g.setColor(new Color(0xDDDBE6));
                    FontMetrics fm=g.getFontMetrics();g.drawString("搜索联系人…",getInsets().left,(getHeight()-fm.getHeight())/2+fm.getAscent());g.dispose();
                }
            }
        };
    }
    static JTextArea composer(){
        return new JTextArea(1,20){
            @Override protected void paintComponent(Graphics graphics){
                super.paintComponent(graphics);
                if(getText().isEmpty()){
                    Graphics2D g=PostalArt.quality(graphics);g.setFont(getFont());g.setColor(new Color(0x91859F));
                    g.drawString("写下想说的话…",getInsets().left,getInsets().top+g.getFontMetrics().getAscent());g.dispose();
                }
            }
        };
    }
    static Icon icon(String kind,int size){
        return new Icon(){
            public int getIconWidth(){return size;}public int getIconHeight(){return size;}
            public void paintIcon(Component component,Graphics graphics,int x,int y){
                Graphics2D g=PostalArt.quality(graphics);g.translate(x,y);g.scale(size/48.,size/48.);
                if(component!=null&&!component.isEnabled())g.setComposite(AlphaComposite.SrcOver.derive(.35f));
                g.setColor(kind.equals("search")?new Color(0xF0E6ED):INK);
                g.setStroke(new BasicStroke(2.7f,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));
                switch(kind){
                    case "more"->{g.fillOval(6,21,7,7);g.fillOval(21,21,7,7);g.fillOval(36,21,7,7);}
                    case "search"->{g.drawOval(7,5,25,25);g.drawLine(28,27,40,40);}
                    case "smile"->{g.drawOval(5,5,37,37);g.fillOval(15,16,4,5);g.fillOval(29,16,4,5);g.drawArc(15,22,18,12,195,150);}
                    case "attach"->{
                        g.rotate(.48,24,24);
                        Path2D clip=new Path2D.Double();
                        clip.moveTo(15,15);clip.lineTo(15,35);clip.curveTo(15,47,35,47,35,35);
                        clip.lineTo(35,12);clip.curveTo(35,1,21,1,21,12);clip.lineTo(21,34);
                        clip.curveTo(21,39,29,39,29,34);clip.lineTo(29,15);g.draw(clip);
                    }
                    case "send"->{
                        g.setColor(new Color(66,27,14,70));g.fillPolygon(new int[]{6,46,29,20},new int[]{22,4,45,33},4);
                        g.setPaint(new GradientPaint(6,15,new Color(0xFFF8E9),38,36,new Color(0xE2C9B4)));
                        g.fillPolygon(new int[]{3,45,26,21,15},new int[]{18,3,43,28,24},5);
                        g.setColor(new Color(0xC3967C));g.fillPolygon(new int[]{15,45,21},new int[]{24,3,28},3);
                        g.setColor(new Color(0xFFFFFF));g.drawLine(3,18,45,3);
                    }
                    default->{
                        g.setColor(new Color(0xD7C4B1));g.fillRoundRect(4,14,41,29,5,5);
                        g.setColor(new Color(0x374568));g.setStroke(new BasicStroke(3));g.drawRoundRect(16,5,17,10,4,4);
                        g.setPaint(new GradientPaint(0,11,new Color(0x556481),0,40,new Color(0x253653)));
                        g.fillRoundRect(3,12,42,29,5,5);g.setColor(new Color(0xA5B0C2));g.drawLine(5,14,43,14);
                        g.setColor(new Color(0xE5DECD));g.fillPolygon(new int[]{8,24,40,24},new int[]{16,26,16,29},4);g.fillRoundRect(22,21,5,9,2,2);
                    }
                }
                g.dispose();
            }
        };
    }
}
