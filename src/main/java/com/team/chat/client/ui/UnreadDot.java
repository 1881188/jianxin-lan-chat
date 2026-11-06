package com.team.chat.client.ui;

import java.awt.*;
import javax.swing.Icon;

/** Cream outline keeps the warm red dot visible on both selected and ordinary postal rows. */
final class UnreadDot implements Icon {
    private final int size;
    UnreadDot(int size){this.size=Math.max(10,size);}
    public int getIconWidth(){return size;}public int getIconHeight(){return size;}
    public void paintIcon(Component c,Graphics graphics,int x,int y){
        Graphics2D g=(Graphics2D)graphics.create();g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(new Color(0xFFF3DF));g.fillOval(x,y,size,size);
        g.setColor(new Color(0xA63832));g.fillOval(x+2,y+2,size-4,size-4);g.dispose();
    }
}
