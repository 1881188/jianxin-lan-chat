package com.team.chat.client.ui;

import com.team.chat.client.sticker.StickerCatalog;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import javax.imageio.ImageIO;
import javax.swing.*;

/** Keeps the original RGBA atlas untouched; tiles are drawn directly from the bundled image. */
final class StickerAssets {
    private static final BufferedImage ATLAS = load("fox-v1.png"), LEGACY = load("penguin-v1.png");
    private static BufferedImage load(String name) {
        try (var in = StickerAssets.class.getResourceAsStream("/com/team/chat/client/stickers/"+name)) {
            if (in == null) throw new IOException("Missing sticker atlas");
            BufferedImage image = ImageIO.read(in);
            if (image == null || image.getWidth()%3!=0 || image.getHeight()%2!=0) throw new IOException("Invalid atlas");
            return image;
        } catch (IOException e) { throw new ExceptionInInitializerError(e); }
    }
    static Icon icon(int cell,int size){return icon(ATLAS,cell,size);}
    private static Icon icon(BufferedImage atlas,int cell,int size) {
        if(cell<0 || cell>=6 || size<1)throw new IllegalArgumentException();
        return new Icon(){
            public int getIconWidth(){return size;}public int getIconHeight(){return size;}
            public void paintIcon(Component c,Graphics graphics,int x,int y){
                Graphics2D g=(Graphics2D)graphics.create();g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                int w=atlas.getWidth()/3,h=atlas.getHeight()/2,sx=(cell%3)*w,sy=(cell/3)*h;
                g.drawImage(atlas,x,y,x+size,y+size,sx,sy,sx+w,sy+h,null);g.dispose();
            }
        };
    }
    static JLabel view(StickerCatalog.Sticker sticker,int size){
        JLabel label=new JLabel("纸城1".equals(sticker.pack())?ReferenceSkin.greeting(size):icon("小企鹅1".equals(sticker.pack())?LEGACY:ATLAS,sticker.cell(),size));label.setAlignmentX(0);
        label.setPreferredSize(new Dimension(size,size));label.setMaximumSize(new Dimension(size,size));
        label.setToolTipText(("小企鹅1".equals(sticker.pack())?"小企鹅 · ":"小狐狸 · ")+sticker.label());label.getAccessibleContext().setAccessibleName("表情包："+sticker.label());return label;
    }
    static JLabel mascot(int cell,int size){return view(StickerCatalog.ALL.get(cell),size);}
}
