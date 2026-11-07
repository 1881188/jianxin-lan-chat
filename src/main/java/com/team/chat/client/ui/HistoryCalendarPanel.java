package com.team.chat.client.ui;

import java.awt.*;
import java.time.*;
import java.util.function.Consumer;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import static com.team.chat.client.ui.ChatTheme.*;

/** A month paper card. Activity is supplied by the server, independently of loaded message pages. */
final class HistoryCalendarPanel extends JPanel {
    private static final YearMonth FIRST=YearMonth.of(1970,1),LAST=YearMonth.of(9999,12);
    private final Consumer<YearMonth> requestMonth;
    private final Consumer<LocalDate> choose;
    private final LocalDate today;
    private final JLabel heading=label("",18,TEXT),hint=label("",11,MUTED);
    private final JButton previous=button("‹",false),next=button("›",false),retry=button("重试",false);
    private final JPanel grid=clear(new GridLayout(7,7,3,3));
    private YearMonth month;
    private LocalDate selected;
    private long[] counts;
    private double uiScale=1;
    HistoryCalendarPanel(LocalDate selected,LocalDate today,Consumer<YearMonth> requestMonth,Consumer<LocalDate> choose){
        super(new BorderLayout(0,12));this.selected=selected;this.today=today;this.requestMonth=requestMonth;this.choose=choose;
        month=YearMonth.from(selected);setOpaque(false);setBackground(SURFACE);setBorder(new EmptyBorder(16,17,17,22));setPreferredSize(new Dimension(366,390));setMinimumSize(new Dimension(285,290));
        var header=clear(new BorderLayout(7,0));var navigation=clear(new BorderLayout(2,0));heading.setHorizontalAlignment(SwingConstants.CENTER);heading.setFont(hand(Font.BOLD,22));navigation.add(heading);
        previous.setPreferredSize(new Dimension(26,32));next.setPreferredSize(new Dimension(26,32));previous.setToolTipText("上个月（滚轮也可翻月）");next.setToolTipText("下个月");
        previous.setText("");next.setText("");previous.setBorder(new EmptyBorder(4,3,7,3));next.setBorder(new EmptyBorder(4,3,7,3));previous.setIcon(arrow(-1));next.setIcon(arrow(1));
        navigation.add(previous,BorderLayout.WEST);navigation.add(next,BorderLayout.EAST);header.add(navigation);
        var current=button("回到本月",false);current.setFont(hand(Font.PLAIN,14));current.setBorder(new EmptyBorder(6,8,9,10));current.setPreferredSize(new Dimension(76,34));current.addActionListener(e->showMonth(YearMonth.from(today)));header.add(current,BorderLayout.EAST);
        add(header,BorderLayout.NORTH);add(grid);
        var footer=clearColumn();var legend=label("● 圆点表示有匹配记录",14,MUTED);legend.setFont(hand(Font.PLAIN,17));footer.add(legend);gap(footer,6);
        var status=clear(new BorderLayout(5,0));hint.setMaximumSize(new Dimension(Integer.MAX_VALUE,28));status.add(hint);retry.setFont(hand(Font.PLAIN,13));retry.setBorder(new EmptyBorder(3,7,6,9));status.add(retry,BorderLayout.EAST);footer.add(status);add(footer,BorderLayout.SOUTH);
        previous.addActionListener(e->move(-1));next.addActionListener(e->move(1));retry.addActionListener(e->refresh());retry.setVisible(false);
        addMouseWheelListener(e->{if(e.getWheelRotation()!=0){move(e.getWheelRotation()>0?1:-1);e.consume();}});render();
    }
    @Override protected void paintComponent(Graphics graphics){var g=ReferenceSkin.quality(graphics);PostalArt.paper(g,getWidth(),getHeight(),new Color(0xFBEBDD));g.dispose();super.paintComponent(graphics);}
    void setScale(double value){uiScale=value;render();}
    YearMonth month(){return month;}
    private static Icon arrow(int direction){return new Icon(){
        public int getIconWidth(){return 14;}public int getIconHeight(){return 14;}
        public void paintIcon(Component component,Graphics graphics,int x,int y){var g=(Graphics2D)graphics.create();g.setColor(TEXT);g.setStroke(new BasicStroke(1.7f,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));
            int edge=direction<0?4:10,other=direction<0?10:4;g.drawLine(x+other,y+2,x+edge,y+7);g.drawLine(x+edge,y+7,x+other,y+12);g.dispose();}
    };}
    void loading(){counts=null;hint.setText("正在读取本月记录…");hint.setToolTipText(null);retry.setVisible(false);render();}
    void refresh(){loading();requestMonth.accept(month);}
    void showMonth(YearMonth value){if(value.isBefore(FIRST)||value.isAfter(LAST))return;month=value;refresh();}
    private void move(int direction){if(direction<0&&month.equals(FIRST)||direction>0&&month.equals(LAST))return;showMonth(month.plusMonths(direction));}
    void loaded(YearMonth requested,long[] values){
        if(!month.equals(requested))return;if(values.length!=month.lengthOfMonth())throw new IllegalArgumentException("Wrong month length");
        counts=values.clone();hint.setText("按类型与关键词标记，点击日期查找");hint.setToolTipText(null);retry.setVisible(false);render();
    }
    void failed(String text){counts=null;hint.setText(text);hint.setToolTipText(text);retry.setVisible(true);render();}
    private void render(){
        heading.setText(month.getYear()+" 年 "+month.getMonthValue()+" 月");previous.setEnabled(!month.equals(FIRST));next.setEnabled(!month.equals(LAST));grid.removeAll();
        for(String weekday:new String[]{"一","二","三","四","五","六","日"}){var label=label(weekday,16,TEXT);label.setFont(hand(Font.PLAIN,Math.max(14,(int)(19*uiScale))));label.setHorizontalAlignment(SwingConstants.CENTER);grid.add(label);}
        int leading=month.atDay(1).getDayOfWeek().getValue()-1;
        for(int cell=0;cell<42;cell++){
            int day=cell-leading+1;if(day<1||day>month.lengthOfMonth()){grid.add(new JLabel());continue;}
            LocalDate date=month.atDay(day);long count=counts==null?-1:counts[day-1];boolean chosen=date.equals(selected),active=count>0;
            var button=new JButton(String.valueOf(day)){
                protected void paintComponent(Graphics graphics){
                    var g=ReferenceSkin.quality(graphics);
                    if(chosen||getModel().isRollover()){g.setColor(chosen?new Color(0x263F70):new Color(0xEFE1D5));g.fillRoundRect(1,1,getWidth()-2,getHeight()-2,10,10);}
                    if(!chosen&&date.equals(today)||ButtonInteraction.showFocus(this)){g.setColor(new Color(0xAD7858));g.drawRoundRect(1,1,getWidth()-3,getHeight()-3,10,10);}
                    g.setFont(hand(active||chosen?Font.BOLD:Font.PLAIN,Math.max(14,(int)(19*uiScale))));g.setColor(chosen?Color.WHITE:count==0?new Color(0x9B92A2):TEXT);
                    var metrics=g.getFontMetrics();String text=String.valueOf(day);g.drawString(text,(getWidth()-metrics.stringWidth(text))/2,(getHeight()+metrics.getAscent()-metrics.getDescent())/2-2);
                    if(active){g.setColor(chosen?new Color(0xFFF8E8):new Color(0xCB5634));g.fillOval(getWidth()/2-2,getHeight()-7,5,5);}g.dispose();
                }
            };
            button.setName("day-"+date);button.setOpaque(false);button.setContentAreaFilled(false);button.setBorderPainted(false);button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));ButtonInteraction.install(button);
            String description=date+" · "+(count<0?"日期记录尚未加载":count>0?count+" 条匹配记录":"暂无匹配记录")+(chosen?" · 已选中":"");
            button.setToolTipText(description);button.getAccessibleContext().setAccessibleName(description);
            button.addActionListener(e->{selected=date;render();choose.accept(date);});grid.add(button);
        }
        grid.revalidate();grid.repaint();
    }
}
