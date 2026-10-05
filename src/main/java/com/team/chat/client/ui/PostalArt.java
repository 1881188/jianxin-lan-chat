package com.team.chat.client.ui;

import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.Random;
import javax.imageio.ImageIO;
import javax.swing.*;

/** Reusable paper materials and artwork. All controls are native Swing components. */
final class PostalArt {
    static final Color NAVY=new Color(0x334263), RIM=new Color(0x788199), IVORY=new Color(0xF8F1E5);
    static final BufferedImage WORLD=load("world.png"), MAILBOX=load("mailbox.png");
    private static final TexturePaint GRAIN=grain();
    private PostalArt(){}
    private static BufferedImage load(String name){
        try(var in=PostalArt.class.getResourceAsStream("/com/team/chat/client/postal/"+name)){
            if(in==null)throw new IOException("Missing postal artwork: "+name);
            var image=ImageIO.read(in);if(image==null)throw new IOException("Invalid artwork: "+name);return image;
        }catch(IOException e){throw new ExceptionInInitializerError(e);}
    }
    static Graphics2D quality(Graphics graphics){
        Graphics2D g=(Graphics2D)graphics.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);return g;
    }
    private static TexturePaint grain(){
        BufferedImage texture=new BufferedImage(160,160,BufferedImage.TYPE_INT_ARGB);Random random=new Random(17);
        for(int y=0;y<160;y++)for(int x=0;x<160;x++){
            int alpha=random.nextInt(13);
            texture.setRGB(x,y,(alpha<<24)|(random.nextBoolean()?0xFFFFFF:0x6C5949));
        }
        return new TexturePaint(texture,new Rectangle(0,0,160,160));
    }
    static void texture(Graphics2D g,Shape shape){g.setPaint(GRAIN);g.fill(shape);}
    static Shape cut(double x,double y,double w,double h){
        Path2D p=new Path2D.Double();p.moveTo(x+12,y+1);
        p.curveTo(x+w*.35,y-1,x+w*.7,y+1,x+w-12,y);
        p.quadTo(x+w,y,x+w,y+12);p.lineTo(x+w-1,y+h*.38);p.lineTo(x+w,y+h*.63);
        p.lineTo(x+w-1,y+h-12);p.quadTo(x+w,y+h,x+w-12,y+h);
        p.lineTo(x+w*.63,y+h-1);p.lineTo(x+w*.3,y+h);p.lineTo(x+12,y+h-1);
        p.quadTo(x,y+h,x,y+h-12);p.lineTo(x+1.5,y+h*.78);p.lineTo(x-.4,y+h*.62);
        p.lineTo(x+1,y+h*.44);p.lineTo(x-.5,y+h*.26);p.lineTo(x,y+12);
        p.quadTo(x,y,x+12,y+1);p.closePath();return p;
    }
    static void paper(Graphics2D g,int w,int h,Color color){
        if(w<10||h<10)return;
        g.setColor(new Color(74,52,36,16));g.fill(cut(3,5,w-6,h-6));
        g.setColor(new Color(0xDDD0BE));g.fill(cut(2,3,w-6,h-6));
        Shape sheet=cut(1,1,w-6,h-7);
        g.setPaint(new GradientPaint(0,0,new Color(Math.min(255,color.getRed()+8),Math.min(255,color.getGreen()+8),Math.min(255,color.getBlue()+8)),0,h,color));g.fill(sheet);texture(g,sheet);
        g.setStroke(new BasicStroke(.8f));g.setColor(new Color(255,255,255,150));g.draw(sheet);
    }
    /** Small perforations on top/left/bottom only; the inner join is intentionally unperforated. */
    static Shape stampShape(int w,int h,boolean right){
        Area shape=new Area(new Rectangle2D.Double(2,2,w-4,h-4));
        double r=right?1.6:3.0,step=right?8:13;
        for(double x=7;x<w-4;x+=step){
            shape.subtract(new Area(new Ellipse2D.Double(x-r,2-r,r*2,r*2)));
            shape.subtract(new Area(new Ellipse2D.Double(x-r,h-2-r,r*2,r*2)));
        }
        for(double y=7;y<h-4;y+=step){
            shape.subtract(new Area(new Ellipse2D.Double(2-r,y-r,r*2,r*2)));
            if(right)shape.subtract(new Area(new Ellipse2D.Double(w-2-r,y-r,r*2,r*2)));
        }return shape;
    }
    static JPanel sidebar(LayoutManager layout){
        JPanel p=new JPanel(layout){
            protected void paintComponent(Graphics graphics){
                Graphics2D g=quality(graphics);Shape outer=stampShape(getWidth(),getHeight(),false);
                g.setColor(RIM);g.fill(outer);texture(g,outer);
                Shape inner=new Rectangle2D.Double(10,10,getWidth()-10,getHeight()-20);
                g.setPaint(new GradientPaint(0,0,new Color(0x3A496C),getWidth(),getHeight(),new Color(0x2E3B5B)));
                g.fill(inner);texture(g,inner);g.setColor(new Color(171,179,201,100));
                g.drawLine(16,16,getWidth()-1,16);g.drawLine(16,16,16,getHeight()-17);
                g.drawLine(16,getHeight()-17,getWidth()-1,getHeight()-17);
                postmark(g,getWidth()-112,getHeight()-128,85,.13f);g.dispose();
            }
        };p.setBackground(NAVY);p.setOpaque(false);return p;
    }
    static JPanel scene(LayoutManager layout,boolean heading){
        JPanel p=new JPanel(layout){
            protected void paintComponent(Graphics graphics){
                Graphics2D g=quality(graphics);g.drawImage(WORLD,0,0,getWidth(),getHeight(),null);
                if(heading){g.setColor(ChatTheme.TEXT);g.setFont(ChatTheme.titleFont(29));g.drawString("见信",112,52);
                    g.setFont(ChatTheme.hand(Font.PLAIN,16));g.drawString("纸城邮局",189,52);}
                g.dispose();
            }
        };p.setOpaque(false);return p;
    }
    static JPanel sheet(LayoutManager layout,boolean landscape){
        JPanel p=new JPanel(layout){
            protected void paintComponent(Graphics graphics){
                Graphics2D g=quality(graphics);paper(g,getWidth(),getHeight(),ChatTheme.SURFACE);
                if(landscape)landscape(g,getWidth(),getHeight());g.dispose();
            }
        };p.setOpaque(false);p.setBackground(ChatTheme.SURFACE);return p;
    }
    static void postmark(Graphics2D graphics,int x,int y,int size,float opacity){
        Graphics2D g=(Graphics2D)graphics.create();g.translate(x,y);g.rotate(-.15,size/2.,size/2.);
        g.setComposite(AlphaComposite.SrcOver.derive(opacity));g.setColor(ChatTheme.TEXT);g.setStroke(new BasicStroke(1.2f));
        g.drawOval(0,0,size,size);g.drawOval(5,5,size-10,size-10);
        g.drawRoundRect(size/4,size/3,size/2,size/3,2,2);g.drawLine(size/4,size/3,size/2,size/2);g.drawLine(size/2,size/2,size*3/4,size/3);
        for(int i=0;i<3;i++){Path2D wave=new Path2D.Double();wave.moveTo(size*.8,size*.42+i*10);
            wave.curveTo(size*1.15,size*.13+i*10,size*1.3,size*.67+i*10,size*1.7,size*.38+i*10);g.draw(wave);}
        g.dispose();
    }
    /** Static, faint silhouettes behind messages; no text or status is painted into the artwork. */
    static void landscape(Graphics2D graphics,int w,int h){
        Graphics2D g=(Graphics2D)graphics.create();g.translate(Math.max(0,w-760),Math.max(0,h-315));
        g.setColor(new Color(146,121,93,12));g.fillOval(525,5,80,80);
        Path2D hills=new Path2D.Double();hills.moveTo(0,130);hills.curveTo(170,-30,220,130,350,80);hills.curveTo(480,-15,500,60,760,10);
        hills.lineTo(760,280);hills.lineTo(0,280);hills.closePath();g.fill(hills);
        g.setColor(new Color(137,115,88,13));g.fillRoundRect(285,134,340,62,4,4);
        g.setComposite(AlphaComposite.SrcOver);
        for(int i=0;i<6;i++){g.setColor(ChatTheme.SURFACE);g.fillRoundRect(300+i*52,149,30,55,24,24);}
        g.setColor(new Color(131,111,88,18));
        for(int i=0;i<5;i++){int x=530+i*34,y=101-i%3*17;g.fillRect(x,y,32,47);g.fillPolygon(new int[]{x-2,x+16,x+34},new int[]{y,y-18,y},3);}
        for(int i=0;i<7;i++){int x=60+i*89,y=56+i%3*25;g.fillPolygon(new int[]{x-7,x,x+7},new int[]{y+100,y,y+100},3);}
        g.dispose();
    }
    static JComponent mailbox(int width,int height){
        JComponent art=new JComponent(){
            protected void paintComponent(Graphics graphics){
                Graphics2D g=quality(graphics);double scale=Math.min(getWidth()/(double)MAILBOX.getWidth(),getHeight()/(double)MAILBOX.getHeight());
                int w=(int)(MAILBOX.getWidth()*scale),h=(int)(MAILBOX.getHeight()*scale);
                g.drawImage(MAILBOX,(getWidth()-w)/2,(getHeight()-h)/2,w,h,null);g.dispose();
            }
        };art.setPreferredSize(new Dimension(width,height));art.setMaximumSize(new Dimension(Integer.MAX_VALUE,height));return art;
    }
    static void avatar(Graphics2D g,String key,int size){
        Shape stamp=stampShape(size,size,true);g.setColor(new Color(0xFFF9EC));g.fill(stamp);texture(g,stamp);
        Shape old=g.getClip();g.clip(new Rectangle(6,6,size-12,size-12));
        int kind=Math.floorMod(key.hashCode(),4);g.setColor(new Color(kind==0?0xDED6E6:kind==1?0x697A9A:kind==2?0xE6D3B2:0x6B7292));g.fillRect(6,6,size-12,size-12);
        if(kind==0){StickerAssets.icon(0,size-12).paintIcon(null,g,6,6);}
        else{
            double k=size/64.;g.scale(k,k);g.setColor(new Color(0xF0D7A0));g.fillOval(38,9,19,19);
            g.setColor(new Color(0x3F506C));g.fillPolygon(new int[]{0,22,41,64,64,0},new int[]{48,24,45,22,64,64},6);
            g.setColor(new Color(0x596787));g.fillPolygon(new int[]{0,30,47,64,64,0},new int[]{57,39,51,37,64,64},6);
            if(kind==2){g.setColor(new Color(0xF4E6CD));g.fillRect(26,31,18,25);g.setColor(new Color(0xAF623F));g.fillPolygon(new int[]{22,35,48},new int[]{33,21,33},3);}
            g.scale(1/k,1/k);
        }g.setClip(old);g.setColor(new Color(105,88,66,55));g.draw(stamp);
    }
}
