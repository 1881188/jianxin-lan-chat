package com.team.chat.client.ui;

import java.awt.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

final class MessageDates {
    private MessageDates(){}
    static String day(long timestamp){return format(timestamp,"yyyy-MM-dd");}
    static String full(long timestamp){return format(timestamp,"yyyy-MM-dd HH:mm:ss");}
    /** A full-width row keeps its centred label from changing BoxLayout's shared X alignment. */
    static JComponent separator(long timestamp,double scale){
        JPanel row=ChatTheme.clear(new FlowLayout(FlowLayout.CENTER,0,0));row.setAlignmentX(0);
        JLabel date=ChatTheme.label(day(timestamp),12,new Color(0x776A85));
        date.setFont(ChatTheme.font(Font.PLAIN,Math.max(12,(int)Math.round(17*scale))));
        row.setBorder(new EmptyBorder((int)Math.round(10*scale),0,(int)Math.round(12*scale),0));row.add(date);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE,row.getPreferredSize().height));
        return row;
    }
    private static String format(long timestamp,String pattern){return DateTimeFormatter.ofPattern(pattern).format(Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault()));}
}
