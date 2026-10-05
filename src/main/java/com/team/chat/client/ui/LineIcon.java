package com.team.chat.client.ui;

import java.awt.*;
import javax.swing.*;

/** Small monochrome vector icons, no platform emoji-font dependency. */
final class LineIcon implements Icon {
    private final String kind;
    LineIcon(String kind) { this.kind=kind; }
    public int getIconWidth(){return 18;}
    public int getIconHeight(){return 18;}
    public void paintIcon(Component c,Graphics graphics,int x,int y){
        Graphics2D g=(Graphics2D)graphics.create();g.translate(x,y);g.rotate(-.035,9,9);g.setColor(c.isEnabled()?c.getForeground():new Color(0xA0A5B4));
        g.setStroke(new BasicStroke(1.65f,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
        switch(kind){
            case "group" -> {g.drawOval(5,2,6,6);g.drawArc(2,10,13,11,0,180);g.drawArc(11,4,5,6,-90,180);g.drawArc(12,11,5,6,0,90);}
            case "file" -> {g.drawRoundRect(4,2,11,14,2,2);g.drawLine(7,7,12,7);g.drawLine(7,10,12,10);g.drawLine(7,13,10,13);}
            case "history" -> {g.drawOval(2,2,14,14);g.drawLine(9,5,9,9);g.drawLine(9,9,12,11);}
            case "send" -> {g.drawPolygon(new int[]{2,16,11,8,2},new int[]{3,2,16,10,3},5);g.drawLine(8,10,16,2);}
            case "help" -> {g.drawOval(2,2,14,14);g.drawArc(6,5,6,5,0,190);g.drawLine(9,9,9,10);g.fillOval(8,12,2,2);}
            default -> {g.drawRoundRect(2,3,14,10,4,4);g.drawLine(5,13,5,16);g.drawLine(5,16,9,13);g.fillOval(5,7,2,2);g.fillOval(11,7,2,2);}
        }g.dispose();
    }
    static Icon forText(String text){
        if(text.contains("群"))return new LineIcon("group");
        if(text.contains("文件"))return new LineIcon("file");
        if(text.contains("历史")||text.contains("更早"))return new LineIcon("history");
        if(text.contains("发送"))return new LineIcon("send");
        if(text.contains("帮助"))return new LineIcon("help");
        if(text.contains("表情"))return new LineIcon("chat");
        if(text.equals("工具箱"))return new LineIcon("file");
        if(text.equals("消息"))return new LineIcon("chat");return null;
    }
}
