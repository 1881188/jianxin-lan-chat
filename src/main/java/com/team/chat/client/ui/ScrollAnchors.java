package com.team.chat.client.ui;

import java.awt.*;
import javax.swing.*;

/** Keep the first visible message at the same offset when prepending an older page. */
final class ScrollAnchors {
    record Mark(String id,int offset){}
    private ScrollAnchors(){}
    static Mark capture(JPanel rows,JScrollPane scroll){
        int y=scroll.getViewport().getViewPosition().y;
        for(Component component:rows.getComponents())if(component instanceof JComponent row&&row.getClientProperty("messageId") instanceof String id&&row.getY()+row.getHeight()>y)return new Mark(id,y-row.getY());
        return null;
    }
    static boolean restore(JPanel rows,JScrollPane scroll,Mark mark){
        if(mark==null)return false;
        for(Component component:rows.getComponents())if(component instanceof JComponent row&&mark.id().equals(row.getClientProperty("messageId"))){scroll.getVerticalScrollBar().setValue(Math.max(0,row.getY()+mark.offset()));return true;}
        return false;
    }
    static void jump(JPanel rows,JScrollPane scroll,String id){
        for(Component component:rows.getComponents())if(component instanceof JComponent row&&id.equals(row.getClientProperty("messageId"))){
            scroll.getVerticalScrollBar().setValue(Math.max(0,row.getY()-Math.max(0,(scroll.getViewport().getHeight()-row.getHeight())/2)));return;
        }
    }
}
