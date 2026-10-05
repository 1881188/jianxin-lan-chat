package com.team.chat.client.ui;

import java.awt.*;
import java.awt.geom.*;

/** Deterministic pencil curves: restrained irregularity, stable while repainting/resizing. */
final class Sketch {
    static Graphics2D ink(Graphics graphics) {
        Graphics2D g=(Graphics2D)graphics.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setStroke(new BasicStroke(1.35f,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));return g;
    }
    static Shape sheet(double x,double y,double w,double h) {
        double r=Math.min(10,Math.min(w,h)/4);
        Path2D p=new Path2D.Double();p.moveTo(x+r,y+1);
        p.curveTo(x+w*.36,y-1,x+w*.68,y+2,x+w-r,y);
        p.quadTo(x+w,y,x+w-1,y+r);
        p.curveTo(x+w+1,y+h*.4,x+w-2,y+h*.7,x+w,y+h-r);
        p.quadTo(x+w,y+h,x+w-r,y+h-1);
        p.curveTo(x+w*.65,y+h+1,x+w*.3,y+h-2,x+r,y+h);
        p.quadTo(x,y+h,x+1,y+h-r);
        p.curveTo(x-1,y+h*.6,x+2,y+h*.35,x,y+r);
        p.quadTo(x,y,x+r,y+1);p.closePath();return p;
    }
    static void paper(Graphics2D g,int w,int h,Color fill,boolean shadow) {
        if(shadow){g.setColor(new Color(0xD3CBB8));g.fill(sheet(5,6,w-8,h-9));}
        g.setColor(fill);g.fill(sheet(2,2,w-8,h-9));
        g.setColor(new Color(0x777466));g.draw(sheet(2,2,w-8,h-9));
    }
    static void tape(Graphics2D g,int x,int y,int w,int h) {
        Polygon p=new Polygon(new int[]{x+3,x+w-3,x+w-6,x+w,x+w-4,x+1,x+4,x},
            new int[]{y+1,y,y+5,y+9,y+h,y+h-1,y+h-6,y+6},8);
        g.setColor(new Color(0xEDCF79));g.fillPolygon(p);
        g.setColor(new Color(0xCFB569));g.drawLine(x+9,y+3,x+w-11,y+2);
    }
    static void star(Graphics2D g,int x,int y,int size) {
        Path2D p=new Path2D.Double();p.moveTo(x,y-size);
        p.lineTo(x+size*.3,y-size*.3);p.lineTo(x+size,y);p.lineTo(x+size*.3,y+size*.3);
        p.lineTo(x,y+size);p.lineTo(x-size*.3,y+size*.3);p.lineTo(x-size,y);p.lineTo(x-size*.3,y-size*.3);p.closePath();
        g.setColor(new Color(0xF0CE68));g.fill(p);g.setColor(ChatTheme.TEXT);g.draw(p);
    }
}
