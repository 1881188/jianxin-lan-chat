package com.team.chat.client.ui;

import java.awt.*;
import java.awt.image.BufferedImage;
import javax.swing.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.*;

/** Hover/selection repaints must not erase untouched text outside Swing's dirty region. */
class HistoryPaperRepaintTest {
    @ParameterizedTest @ValueSource(booleans={true,false})
    void partialRepaintPreservesOtherControls(boolean outer)throws Exception {
        SwingUtilities.invokeAndWait(()->{
            JPanel panel=HistorySearchWindow.paperPanel(null,outer);panel.setSize(440,240);
            JLabel heading=new JLabel("聊天记录 2026-11-07");heading.setFont(new Font("Dialog",Font.BOLD,22));heading.setForeground(Color.BLUE);heading.setBounds(30,25,370,45);panel.add(heading);
            JButton button=ReferenceControls.paperButton("query","查找");button.setBounds(285,150,120,55);panel.add(button);
            BufferedImage picture=new BufferedImage(440,240,BufferedImage.TYPE_INT_ARGB);
            Graphics2D initial=picture.createGraphics();panel.paint(initial);initial.dispose();
            int[] before=picture.getRGB(0,0,440,240,null,0,440);
            Rectangle dirty=button.getBounds();
            for(boolean hover:new boolean[]{true,false,true}){
                button.getModel().setRollover(hover);
                Graphics2D update=picture.createGraphics();update.setClip(dirty);panel.paint(update);update.dispose();
                for(int y=0;y<240;y++)for(int x=0;x<440;x++)if(!dirty.contains(x,y))
                    assertEquals(before[y*440+x],picture.getRGB(x,y),"Unrelated content changed at "+x+","+y);
            }
        });
    }
}
