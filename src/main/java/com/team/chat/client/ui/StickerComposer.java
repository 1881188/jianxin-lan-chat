package com.team.chat.client.ui;

import com.team.chat.client.sticker.StickerCatalog;
import java.awt.*;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import static com.team.chat.client.ui.ChatTheme.*;

/** Sticker selection is a draft, never an immediate send. Text drafts survive selection/removal. */
final class StickerComposer extends JPanel {
    private final JTextArea text;
    private final CardLayout cards = new CardLayout();
    private final JPanel preview = clear(new BorderLayout(12,0));
    private StickerCatalog.Sticker selected;
    private double compactScale;
    void setCompactScale(double scale){compactScale=scale;if(selected!=null)select(selected);}
    StickerComposer(JTextArea text) {
        super();this.text=text;setLayout(cards);setOpaque(false);add(scroll(text),"text");add(preview,"sticker");
        setPreferredSize(new Dimension(300,64));
    }
    String content(){return selected==null?text.getText():selected.token();}
    void clearSticker(){selected=null;setPreferredSize(new Dimension(300,64));cards.show(this,"text");revalidate();repaint();}
    void acknowledge(String content){
        if(selected!=null&&selected.token().equals(content))clearSticker();
        else if(selected==null&&text.getText().equals(content))text.setText("");
    }
    void select(StickerCatalog.Sticker sticker){
        selected=sticker;setPreferredSize(new Dimension(300,84));preview.removeAll();
        int previewSize=compactScale>0?Math.max(30,(int)(56*compactScale)):84;
        preview.add(StickerAssets.view(sticker,previewSize),BorderLayout.WEST);
        JPanel copy=clearColumn();copy.add(label(sticker.label(),15,TEXT));
        if(compactScale==0){gap(copy,8);copy.add(label("已选好，点击发送送给对方",12,MUTED));}
        preview.add(copy);JButton remove=button("移除",false);remove.addActionListener(e->clearSticker());
        JPanel actions=clear(new GridBagLayout());actions.add(remove);preview.add(actions,BorderLayout.EAST);
        cards.show(this,"sticker");revalidate();repaint();
    }
    JPopupMenu createPicker(){
        JPopupMenu menu=new JPopupMenu();menu.setBorder(new RoundBorder(LINE,16,12,12));menu.setBackground(SURFACE);
        JPanel contents=vertical(SURFACE);contents.add(label("狐狸的来信",18,TEXT));gap(contents,5);
        contents.add(label("选一张，再点发送。",11,MUTED));gap(contents,14);
        JPanel grid=panel(new GridLayout(0,3,8,8),SURFACE);grid.setAlignmentX(0);
        for(var sticker:StickerCatalog.AVAILABLE){
            JButton b=button(sticker.label(),false);b.setIcon(StickerAssets.view(sticker,84).getIcon());
            b.setHorizontalTextPosition(SwingConstants.CENTER);b.setVerticalTextPosition(SwingConstants.BOTTOM);
            b.setBorder(new EmptyBorder(5,6,8,6));b.setPreferredSize(new Dimension(104,114));b.setToolTipText(sticker.label());
            b.addActionListener(e->{select(sticker);menu.setVisible(false);});grid.add(b);
        }
        contents.add(grid);menu.add(contents);return menu;
    }
    void showPicker(Component anchor){JPopupMenu menu=createPicker();menu.show(anchor,0,-menu.getPreferredSize().height-8);}
}
