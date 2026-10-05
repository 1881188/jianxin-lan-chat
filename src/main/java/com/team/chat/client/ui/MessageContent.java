package com.team.chat.client.ui;

import com.team.chat.client.sticker.StickerCatalog;
import java.awt.*;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import static com.team.chat.client.ui.ChatTheme.*;

/** Known tokens render local resources; everything else remains selectable plain text. */
final class MessageContent {
    static JComponent view(String content, boolean own, int available) {
        return view(content,own,available,.75);
    }
    static JComponent view(String content,boolean own,int available,double scale){
        var sticker = StickerCatalog.parse(content);
        if (sticker.isPresent()) return StickerAssets.view(sticker.get(), (int)Math.round(180*scale));
        JTextArea text = new JTextArea(content) {
            protected void paintComponent(Graphics graphics) {
                Graphics2D g=PostalArt.quality(graphics);
                ReferenceSkin.surface(g,own?1:0,getWidth(),getHeight());
                g.dispose();super.paintComponent(graphics);
            }
        };
        text.setOpaque(false);text.setEditable(false);text.setLineWrap(true);text.setWrapStyleWord(true);
        text.setFont(new Font("SimSun",Font.BOLD,Math.max(14,(int)Math.round(24*scale))));text.setForeground(new Color(0x202E64));text.setBackground(own?PALE:SURFACE);
        int vertical=(int)Math.round(23*scale),horizontal=(int)Math.round(35*scale);
        text.setBorder(new EmptyBorder(vertical,horizontal,vertical,horizontal));text.setAlignmentX(0);
        int measured=0;
        for(String line:content.split("\\n",-1))measured=Math.max(measured,text.getFontMetrics(text.getFont()).stringWidth(line));
        int width=Math.min(Math.max((int)(160*scale),available),Math.max((int)(100*scale),measured+horizontal*2+(int)Math.ceil(10*scale)));
        text.setSize(width,Integer.MAX_VALUE);
        Dimension size=new Dimension(width,Math.max((int)(77*scale),text.getPreferredSize().height));
        text.setPreferredSize(size);text.setMaximumSize(size);text.setMinimumSize(size);return text;
    }
}
