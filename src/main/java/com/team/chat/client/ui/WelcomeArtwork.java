package com.team.chat.client.ui;
import java.awt.*;
import javax.swing.*;
import static com.team.chat.client.ui.ChatTheme.*;

/** Actual cut-paper assets decorate the working login form. */
final class WelcomeArtwork extends JPanel {
    WelcomeArtwork(){setOpaque(false);}
    protected void paintComponent(Graphics graphics){
        Graphics2D g=PostalArt.quality(graphics);
        int w=getWidth(),h=getHeight();g.setColor(PostalArt.RIM);g.fill(PostalArt.stampShape(w,h,false));
        g.setPaint(new GradientPaint(0,0,new Color(0x3A496C),w,h,PostalArt.NAVY));
        Shape face=PostalArt.cut(12,12,w-25,h-26);g.fill(face);PostalArt.texture(g,face);
        double k=Math.min(w/570.0,h/690.0);g.translate((w-570*k)/2,(h-690*k)/2);g.scale(k,k);
        g.setColor(new Color(0xFFF4E4));g.setFont(titleFont(54));g.drawString("见信",52,104);
        g.setFont(hand(Font.PLAIN,22));g.drawString("一封小小的信，连接你和我。",54,158);
        PostalArt.postmark(g,400,79,72,.20f);
        g.drawImage(PostalArt.MAILBOX,18,245,534,356,null);
        g.dispose();
    }
}
