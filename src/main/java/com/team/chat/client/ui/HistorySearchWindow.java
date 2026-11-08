package com.team.chat.client.ui;

import com.team.chat.client.network.*;
import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.*;
import java.time.*;
import java.util.*;
import java.util.List;
import java.util.function.Consumer;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.*;
import static com.team.chat.client.ui.ChatTheme.*;

/** A paper search desk. Filters and date activity always belong to the current conversation. */
final class HistorySearchWindow extends JDialog implements ClientEventListener {
    private enum DateMode {ALL,DAY,RANGE}
    private final ChatGateway gateway;
    private final String self,peer;
    private final MessageType type;
    private final long group;
    private final ZoneId zone=ZoneId.systemDefault();
    private final PeopleDirectory people;
    private final Consumer<HistoryEntry> jump;
    private final JTextField keyword=input("");
    private final JSpinner from=new JSpinner(new SpinnerDateModel()),to=new JSpinner(new SpinnerDateModel());
    private final JButton fromCalendar=paperAction("",false),toCalendar=paperAction("",false);
    private final JButton query=paperAction("查找",true),more=paperAction("更早的结果",false),locate=paperAction("定位到聊天",true);
    private final JLabel status=label("只查当前会话；点击结果可定位到聊天",14,MUTED),conditions=label("",16,MUTED);
    private final JLabel until=label("至",16,MUTED),empty=label("来信都在这里，试着查找一段回忆",18,MUTED);
    private final DefaultListModel<HistoryEntry> results=new DefaultListModel<>();
    private final JList<HistoryEntry> list=new JList<>(results);
    private final JPanel calendarHost=clear(new BorderLayout()),resultsHost=clear(new BorderLayout());
    private final JPanel root=paperPanel(new BorderLayout(0,12),true),header=clear(new BorderLayout(20,0));
    private final JPanel searchRow=clear(new BorderLayout(12,0)),dateFields=clear(new FlowLayout(FlowLayout.LEFT,5,0));
    private final EnumMap<DateMode,JToggleButton> dateChoices=new EnumMap<>(DateMode.class);
    private final Map<Component,Font> originalFonts=new IdentityHashMap<>();
    private final javax.swing.Timer calendarDelay=new javax.swing.Timer(300,e->refreshCalendar());
    private HistoryFilter.Kind kind=HistoryFilter.Kind.ALL;
    private DateMode dateMode=DateMode.ALL;
    private HistoryRequestMessage pending;
    private HistoryDaysRequestMessage daysPending;
    private HistoryFilter activeFilter;
    private HistoryCursor cursor;
    private HistoryCalendarPanel calendar;
    private JSpinner calendarField;
    private boolean hasMore,closed;
    private double scale=1;

    HistorySearchWindow(Window owner,ChatGateway gateway,String self,MessageType type,String peer,long group,PeopleDirectory people,Consumer<HistoryEntry> jump){
        super(owner,"查找聊天记录",ModalityType.MODELESS);
        this.gateway=gateway;this.self=self;this.type=type;this.peer=peer;this.group=group;this.people=people;this.jump=jump;
        setUndecorated(true);setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        if(getGraphicsConfiguration().getDevice().isWindowTranslucencySupported(GraphicsDevice.WindowTranslucency.PERPIXEL_TRANSLUCENT))setBackground(new Color(0,0,0,0));
        root.setBorder(new EmptyBorder(22,34,22,34));
        header.setBorder(new EmptyBorder(4,4,15,3));
        var portrait=new JLabel(type==MessageType.PRIVATE_CHAT?people.avatar(peer,80,false):ReferenceSkin.avatar(1,80,false));
        header.add(portrait,BorderLayout.WEST);
        var titles=clearColumn();var title=label("查找记录",31,TEXT);title.setFont(hand(Font.BOLD,36));titles.add(title);gap(titles,8);
        var subtitle=label(type==MessageType.PRIVATE_CHAT?"与 "+people.name(peer)+" 的聊天记录":"群 "+group+" 的聊天记录",19,TEXT);subtitle.setFont(hand(Font.PLAIN,22));titles.add(subtitle);header.add(titles);
        var close=paperAction("×",false);close.setFont(font(Font.PLAIN,27));close.setPreferredSize(new Dimension(49,49));close.setToolTipText("关闭查找记录（Esc）");close.addActionListener(e->dispose());
        var corner=clear(new FlowLayout(FlowLayout.RIGHT,0,0));corner.add(close);header.add(corner,BorderLayout.EAST);
        final Point[] drag={null};header.addMouseListener(new MouseAdapter(){public void mousePressed(MouseEvent e){drag[0]=e.getPoint();}});
        header.addMouseMotionListener(new MouseMotionAdapter(){public void mouseDragged(MouseEvent e){if(drag[0]!=null){var p=e.getLocationOnScreen();setLocation(p.x-drag[0].x-34,p.y-drag[0].y-22);}}});
        var top=clearColumn();top.add(header);gap(top,12);
        keyword.setFont(hand(Font.PLAIN,24));keyword.setOpaque(false);keyword.setBorder(new EmptyBorder(8,18,10,12));keyword.setToolTipText("搜索文字内容或文件名，最多 100 字");
        var searchPaper=paperPanel(new BorderLayout(10,0),false);searchPaper.setBorder(new EmptyBorder(5,18,9,9));
        searchPaper.add(new JLabel(searchIcon()),BorderLayout.WEST);searchPaper.add(keyword);searchRow.add(searchPaper);searchRow.add(query,BorderLayout.EAST);query.setPreferredSize(new Dimension(153,57));
        top.add(searchRow);gap(top,13);
        var typeRow=clear(new FlowLayout(FlowLayout.LEFT,12,0));var typeGroup=new ButtonGroup();String[] names={"全部","文字","文件","表情"};int index=0;
        for(var value:HistoryFilter.Kind.values()){var choice=pill(names[index++]);typeGroup.add(choice);typeRow.add(choice);choice.setSelected(value==kind);choice.addActionListener(e->{kind=value;search();});}
        top.add(typeRow);gap(top,12);
        for(var spinner:List.of(from,to)){
            spinner.setEditor(new JSpinner.DateEditor(spinner,"yyyy-MM-dd"));spinner.setPreferredSize(new Dimension(145,39));spinner.setBorder(new EmptyBorder(0,0,0,0));spinner.setOpaque(false);
            var editor=(JSpinner.DateEditor)spinner.getEditor();editor.getFormat().setLenient(false);editor.getTextField().setFont(hand(Font.PLAIN,19));editor.getTextField().setBackground(new Color(0xFCF0E5));editor.getTextField().setForeground(TEXT);editor.getTextField().setBorder(new EmptyBorder(4,6,4,3));
            spinner.setValue(Date.from(LocalDate.now(zone).atStartOfDay(zone).toInstant()));
        }
        fromCalendar.setIcon(calendarIcon());toCalendar.setIcon(calendarIcon());fromCalendar.setPreferredSize(new Dimension(41,39));toCalendar.setPreferredSize(new Dimension(41,39));fromCalendar.setToolTipText("选择开始日期");toCalendar.setToolTipText("选择结束日期");
        var dateRow=clear(new BorderLayout(10,0));var dateTabs=clear(new FlowLayout(FlowLayout.LEFT,12,0));var dateGroup=new ButtonGroup();index=0;
        for(var value:DateMode.values()){
            var choice=pill(new String[]{"不限日期","某一天","日期范围"}[index++]);dateChoices.put(value,choice);dateGroup.add(choice);dateTabs.add(choice);choice.setSelected(value==dateMode);
            choice.addActionListener(e->{dateMode=value;updateDateControls();search();if(value!=DateMode.ALL)openCalendar(from,fromCalendar);});
        }
        dateFields.add(from);dateFields.add(fromCalendar);dateFields.add(until);dateFields.add(to);dateFields.add(toCalendar);
        dateRow.add(dateTabs,BorderLayout.WEST);dateRow.add(dateFields);top.add(dateRow);gap(top,13);conditions.setFont(hand(Font.PLAIN,19));top.add(conditions);gap(top,3);
        for(var component:top.getComponents())if(component instanceof JComponent child){child.setAlignmentX(0);child.setMaximumSize(new Dimension(Integer.MAX_VALUE,child.getPreferredSize().height));}
        root.add(top,BorderLayout.NORTH);
        var body=clear(new BorderLayout(18,0));calendarHost.setPreferredSize(new Dimension(366,390));body.add(calendarHost,BorderLayout.WEST);
        list.setOpaque(false);list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);list.setFixedCellHeight(106);list.setCellRenderer((items,entry,row,selected,focus)->new ResultCell(entry,selected));
        var resultScroll=scroll(list);resultScroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);resultsHost.add(resultScroll);
        empty.setFont(hand(Font.PLAIN,19));empty.setHorizontalAlignment(SwingConstants.CENTER);empty.setBorder(new EmptyBorder(20,10,16,10));resultsHost.add(empty,BorderLayout.NORTH);body.add(resultsHost);root.add(body);
        var footer=clear(new BorderLayout(10,0));footer.setBorder(new EmptyBorder(12,0,0,0));status.setFont(hand(Font.PLAIN,17));footer.add(status);
        var actions=clear(new FlowLayout(FlowLayout.RIGHT,12,0));actions.add(more);actions.add(locate);footer.add(actions,BorderLayout.EAST);root.add(footer,BorderLayout.SOUTH);setContentPane(root);
        query.addActionListener(e->search());keyword.addActionListener(e->search());more.addActionListener(e->load());locate.addActionListener(e->locate());
        fromCalendar.addActionListener(e->openCalendar(from,fromCalendar));toCalendar.addActionListener(e->openCalendar(to,toCalendar));
        calendarDelay.setRepeats(false);keyword.getDocument().addDocumentListener(new DocumentListener(){private void changed(){if(calendar!=null)calendarDelay.restart();}public void insertUpdate(DocumentEvent e){changed();}public void removeUpdate(DocumentEvent e){changed();}public void changedUpdate(DocumentEvent e){changed();}});
        list.addListSelectionListener(e->locate.setEnabled(list.getSelectedValue()!=null));
        list.addMouseListener(new MouseAdapter(){public void mouseClicked(MouseEvent e){int row=list.locationToIndex(e.getPoint());if(e.getClickCount()==1&&row>=0&&list.getCellBounds(row,row).contains(e.getPoint())){list.setSelectedIndex(row);locate();}}});
        list.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER,0),"locate");list.getActionMap().put("locate",new AbstractAction(){public void actionPerformed(ActionEvent e){locate();}});
        PaperDialogSupport.install(this);gateway.addListener(this);more.setEnabled(false);locate.setEnabled(false);updateDateControls();
        var usable=getGraphicsConfiguration().getBounds();var screenInsets=Toolkit.getDefaultToolkit().getScreenInsets(getGraphicsConfiguration());
        int availableW=usable.width-screenInsets.left-screenInsets.right-30,availableH=usable.height-screenInsets.top-screenInsets.bottom-40;
        int width=Math.min(1120,availableW),height=Math.min(880,availableH);if(owner!=null){width=Math.min(width,Math.max(820,owner.getWidth()-100));height=Math.min(height,Math.max(650,owner.getHeight()-65));}
        setMinimumSize(new Dimension(Math.min(820,availableW),Math.min(650,availableH)));setSize(width,height);setLocationRelativeTo(owner);addComponentListener(new ComponentAdapter(){public void componentResized(ComponentEvent e){rescale();}});rescale();
    }
    static JPanel paperPanel(LayoutManager layout,boolean outer){
        var panel=new JPanel(layout){protected void paintComponent(Graphics graphics){var g=ReferenceSkin.quality(graphics);int w=getWidth(),h=getHeight();var shape=new RoundRectangle2D.Double(outer?3:1,outer?2:1,w-(outer?9:7),h-(outer?9:7),outer?38:22,outer?38:22);
            g.setColor(new Color(77,45,30,29));g.translate(1,4);g.fill(shape);g.translate(-1,-4);
            // Keep Swing's dirty-region clip. Replacing it repaints the whole paper on
            // hover, while Swing only repaints children inside the original dirty region.
            Shape dirty=g.getClip();g.clip(shape);ReferenceSkin.paperTexture(g,w,h);g.setClip(dirty);
            g.setColor(new Color(255,255,255,175));g.draw(shape);
            if(outer){g.setColor(new Color(117,95,139,28));g.setStroke(new BasicStroke(2));for(int i=0;i<4;i++){var p=new Path2D.Double();p.moveTo(w-238,52+i*13);p.curveTo(w-196,21+i*13,w-166,74+i*13,w-126,39+i*13);g.draw(p);}}
            g.dispose();super.paintComponent(graphics);}};panel.setOpaque(false);return panel;
    }
    private static JButton paperAction(String text,boolean primary){
        var button=new JButton(text){protected void paintComponent(Graphics graphics){var g=ReferenceSkin.quality(graphics);ReferenceSkin.surface(g,primary?3:0,getWidth(),getHeight());if(!isEnabled()){g.setColor(new Color(245,240,233,150));g.fillRoundRect(2,2,getWidth()-4,getHeight()-5,16,16);}else if(getModel().isRollover()){g.setColor(new Color(255,255,255,28));g.fillRoundRect(2,2,getWidth()-4,getHeight()-5,16,16);}if(ButtonInteraction.showFocus(this)){g.setColor(new Color(0x687AA0));g.drawRoundRect(5,5,getWidth()-12,getHeight()-13,12,12);}g.dispose();super.paintComponent(graphics);}};
        button.setOpaque(false);button.setContentAreaFilled(false);button.setBorderPainted(false);button.setFocusPainted(false);button.setFont(hand(Font.PLAIN,22));button.setForeground(primary?Color.WHITE:TEXT);button.setBorder(new EmptyBorder(12,19,16,22));button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));ButtonInteraction.install(button);return button;
    }
    private static JToggleButton pill(String text){
        var choice=new JToggleButton(text){protected void paintComponent(Graphics graphics){var g=ReferenceSkin.quality(graphics);ReferenceSkin.surface(g,isSelected()?1:0,getWidth(),getHeight());if(ButtonInteraction.showFocus(this)){g.setColor(new Color(0x687AA0));g.drawRoundRect(5,5,getWidth()-12,getHeight()-13,10,10);}g.dispose();super.paintComponent(graphics);}};
        choice.setOpaque(false);choice.setContentAreaFilled(false);choice.setBorderPainted(false);choice.setFocusPainted(false);choice.setFont(hand(Font.PLAIN,22));choice.setForeground(TEXT);choice.setBorder(new EmptyBorder(8,25,12,28));choice.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));ButtonInteraction.install(choice);return choice;
    }
    private static Icon searchIcon(){return new Icon(){public int getIconWidth(){return 25;}public int getIconHeight(){return 25;}public void paintIcon(Component c,Graphics graphics,int x,int y){var g=ReferenceSkin.quality(graphics);g.setColor(TEXT);g.setStroke(new BasicStroke(1.7f));g.drawOval(x+2,y+1,16,16);g.drawLine(x+16,y+16,x+24,y+24);g.dispose();}};}
    private static Icon calendarIcon(){return new Icon(){public int getIconWidth(){return 22;}public int getIconHeight(){return 22;}public void paintIcon(Component c,Graphics graphics,int x,int y){var g=ReferenceSkin.quality(graphics);g.setColor(c.isEnabled()?TEXT:MUTED);g.setStroke(new BasicStroke(1.5f));g.drawRoundRect(x+2,y+4,18,16,2,2);g.drawLine(x+2,y+9,x+20,y+9);g.drawLine(x+7,y+1,x+7,y+6);g.drawLine(x+15,y+1,x+15,y+6);g.dispose();}};}
    private void rescale(){
        double next=Math.min(1,Math.min(getWidth()/1120.,getHeight()/880.));scale=Math.max(.72,next);scaleFonts(root);root.setBorder(new EmptyBorder((int)(22*scale),(int)(34*scale),(int)(22*scale),(int)(34*scale)));
        header.setPreferredSize(new Dimension(800,(int)(99*scale)));searchRow.setPreferredSize(new Dimension(800,(int)(58*scale)));query.setPreferredSize(new Dimension((int)(153*scale),(int)(57*scale)));calendarHost.setPreferredSize(new Dimension((int)(366*scale),330));list.setFixedCellHeight((int)(106*scale));
        for(var spinner:List.of(from,to))spinner.setPreferredSize(new Dimension((int)(145*scale),(int)(39*scale)));for(var button:List.of(fromCalendar,toCalendar))button.setPreferredSize(new Dimension((int)(41*scale),(int)(39*scale)));if(calendar!=null)calendar.setScale(scale);root.revalidate();root.repaint();
    }
    private void scaleFonts(Component component){var current=component.getFont();if(current!=null){var base=originalFonts.computeIfAbsent(component,k->current);component.setFont(base.deriveFont(Math.max(11f,(float)(base.getSize2D()*scale))));}if(component instanceof Container container)for(var child:container.getComponents())scaleFonts(child);}
    private void updateDateControls(){from.setEnabled(dateMode!=DateMode.ALL);fromCalendar.setEnabled(dateMode!=DateMode.ALL);to.setVisible(dateMode==DateMode.RANGE);toCalendar.setVisible(dateMode==DateMode.RANGE);until.setVisible(dateMode==DateMode.RANGE);to.setEnabled(dateMode==DateMode.RANGE);toCalendar.setEnabled(dateMode==DateMode.RANGE);dateChoices.get(dateMode).setSelected(true);dateFields.revalidate();}
    void open(){setVisible(true);toFront();openCalendar(from,fromCalendar);search();}
    private LocalDate date(JSpinner spinner)throws java.text.ParseException {spinner.commitEdit();return ((Date)spinner.getValue()).toInstant().atZone(zone).toLocalDate();}
    private void openCalendar(JSpinner field,JButton anchor){
        cancelDays();LocalDate selected;try{selected=date(field);if(selected.getYear()<1970||selected.getYear()>9999)throw new IllegalArgumentException();}catch(Exception invalid){status.setText("请输入有效日期（1970–9999 年）");return;}
        calendarField=field;calendar=new HistoryCalendarPanel(selected,LocalDate.now(zone),ignored->refreshCalendar(),chosen->{
            calendarField.setValue(Date.from(chosen.atStartOfDay(zone).toInstant()));if(dateMode==DateMode.ALL){dateMode=DateMode.DAY;updateDateControls();}
            if(dateMode==DateMode.RANGE)try{if(date(from).isAfter(date(to))){var other=calendarField==from?to:from;other.setValue(calendarField.getValue());}}catch(java.text.ParseException ignored){}
            search();
        });calendarHost.removeAll();calendarHost.add(calendar);scaleFonts(calendar);calendar.setScale(scale);calendarHost.revalidate();calendarHost.repaint();calendar.refresh();
    }
    private void refreshCalendar(){
        cancelDays();if(closed||calendar==null)return;calendar.loading();
        try{daysPending=new HistoryDaysRequestMessage(self,type,peer,group,calendar.month().toString(),zone.getId(),keyword.getText().strip(),kind);gateway.requestHistoryDays(daysPending);}catch(RuntimeException unavailable){daysPending=null;calendar.failed("日期记录暂未加载，请重试");}
    }
    public void onHistoryDaysResult(HistoryDaysResultMessage result){if(closed||daysPending==null||!daysPending.getMessageId().equals(result.getRequestId()))return;daysPending=null;if(result.isSuccess())calendar.loaded(YearMonth.parse(result.getMonth()),result.getDayCounts());else calendar.failed(result.getMessage());}
    private void cancelDays(){calendarDelay.stop();if(daysPending!=null){gateway.cancelHistoryDays(daysPending.getMessageId());daysPending=null;}}
    private void closeCalendar(){cancelDays();calendar=null;calendarHost.removeAll();}
    private void search(){
        if(closed)return;try{
            long start=0,end=Long.MAX_VALUE;String dates="不限日期";
            if(dateMode!=DateMode.ALL){LocalDate first=date(from),last=dateMode==DateMode.DAY?first:date(to);if(first.getYear()<1970||last.getYear()>9999||last.isBefore(first))throw new IllegalArgumentException();start=Math.max(0,first.atStartOfDay(zone).toInstant().toEpochMilli());end=last.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();dates=first.equals(last)?first.toString():first+" 至 "+last;}
            activeFilter=new HistoryFilter(start,end,keyword.getText().strip(),kind);if(pending!=null)gateway.cancelHistory(pending.getMessageId());pending=null;cursor=null;hasMore=true;results.clear();
            String[] types={"全部","文字","文件","表情"};conditions.setText(types[kind.ordinal()]+" · "+dates+(activeFilter.keyword().isEmpty()?"":" · 关键词： "+activeFilter.keyword()));status.setText("正在查找…");empty.setText("正在查找这段来信…");empty.setVisible(true);load();refreshCalendar();
        }catch(Exception invalid){status.setText("请检查日期、日期顺序或关键词长度（最多 100 字）");}
    }
    private void load(){if(closed||pending!=null||!hasMore||results.size()>=500)return;pending=new HistoryRequestMessage(self,type,peer,group,Math.min(30,500-results.size()),cursor,activeFilter,null);update();try{gateway.requestHistory(pending);}catch(RuntimeException unavailable){pending=null;status.setText("查询暂未完成，请重试");empty.setText("暂未读取到记录，请重试");update();}}
    public void onHistoryResult(HistoryResultMessage result){
        if(closed||pending==null||!pending.getMessageId().equals(result.getRequestId()))return;pending=null;if(!result.isSuccess()){status.setText(result.getMessage());empty.setText(result.getMessage());hasMore=false;update();return;}
        var ids=new HashSet<String>();for(int row=0;row<results.size();row++)ids.add(results.get(row).messageId());var entries=new ArrayList<>(result.getEntries());Collections.reverse(entries);for(var entry:entries)if(ids.add(entry.messageId()))results.addElement(entry);
        people.ensure(result.getEntries().stream().map(HistoryEntry::sender).toList());hasMore=result.hasMore();cursor=result.getNextCursor();empty.setVisible(results.isEmpty());empty.setText("没有找到匹配的记录，换个条件试试");status.setText(results.isEmpty()?"没有找到匹配的记录":results.size()>=500?"已显示 500 条，请缩小范围":"找到 "+results.size()+" 条匹配记录 · 点击结果返回聊天");update();
    }
    private void update(){query.setEnabled(!closed);more.setEnabled(!closed&&pending==null&&hasMore&&results.size()<500);more.setText(pending==null?"更早的结果":"查询中…");}
    private void locate(){var entry=list.getSelectedValue();if(entry!=null){closeCalendar();jump.accept(entry);setVisible(false);}}
    void peopleChanged(){list.repaint();}
    public void onDisconnected(Throwable cause){status.setText("连接已断开，请重新登录后查询");dispose();}
    public void dispose(){if(!closed){closed=true;closeCalendar();if(pending!=null)gateway.cancelHistory(pending.getMessageId());gateway.removeListener(this);}super.dispose();}
    private final class ResultCell extends JPanel {
        private final HistoryEntry entry;private final boolean selected;
        ResultCell(HistoryEntry entry,boolean selected){this.entry=entry;this.selected=selected;setOpaque(false);getAccessibleContext().setAccessibleName(people.name(entry.sender())+" "+MessageDates.full(entry.timestamp())+" "+summary(entry));setToolTipText(summary(entry));}
        protected void paintComponent(Graphics graphics){var g=ReferenceSkin.quality(graphics);int w=getWidth(),h=getHeight();g.translate(0,5);ReferenceSkin.surface(g,self.equals(entry.sender())?1:0,w,h-10);if(selected){g.setColor(new Color(125,116,172,95));g.setStroke(new BasicStroke(1.2f));g.drawRoundRect(3,3,w-10,h-21,18,18);}int avatar=Math.max(42,(int)(68*scale)),x=(int)(14*scale),y=(h-10-avatar)/2;people.avatar(entry.sender(),avatar,self.equals(entry.sender())).paintIcon(this,g,x,y);int left=x+avatar+(int)(12*scale),top=(int)(30*scale);
            g.setFont(hand(Font.BOLD,Math.max(15,(int)(21*scale))));g.setColor(TEXT);String sender=self.equals(entry.sender())?"我":people.name(entry.sender());sender=fit(sender,g.getFontMetrics(),Math.max(40,(w-left)/3));g.drawString(sender,left,top);int nameWidth=g.getFontMetrics().stringWidth(sender);g.setFont(font(Font.PLAIN,Math.max(11,(int)(15*scale))));g.setColor(new Color(0x817594));g.drawString(fit(" · "+MessageDates.full(entry.timestamp()),g.getFontMetrics(),w-left-nameWidth-17),left+nameWidth,top);
            g.setFont(hand(Font.PLAIN,Math.max(16,(int)(22*scale))));var metrics=g.getFontMetrics();String text=fit(summary(entry),metrics,w-left-20);String needle=activeFilter==null?"":activeFilter.keyword();int baseline=(int)(64*scale);if(!needle.isEmpty()){int position=findMatch(text,needle,0);while(position>=0){int px=left+metrics.stringWidth(text.substring(0,position)),span=metrics.stringWidth(text.substring(position,Math.min(text.length(),position+needle.length())));g.setColor(new Color(0xC6BFEA));g.fillRoundRect(px-1,baseline-metrics.getAscent(),span+2,metrics.getHeight(),5,5);position=findMatch(text,needle,position+needle.length());}}
            g.setColor(TEXT);g.drawString(text,left,baseline);g.dispose();}
    }
    private static int findMatch(String text,String needle,int start){for(int i=start;i<=text.length()-needle.length();i++)if(text.regionMatches(true,i,needle,0,needle.length()))return i;return -1;}
    private static String summary(HistoryEntry entry){return AttachmentReference.parse(entry.content()).map(ref->"[文件] "+ref.name()).orElse(com.team.chat.client.sticker.StickerCatalog.summary(entry.content())).replace('\n',' ');}
    private static String fit(String text,FontMetrics metrics,int width){if(metrics.stringWidth(text)<=width)return text;int end=text.length();while(end>0&&metrics.stringWidth(text.substring(0,end)+"…")>width)end--;return end==0?"":text.substring(0,end)+"…";}
    public void onRegisterResult(ResultMessage r){}public void onLoginResult(ResultMessage r){}public void onPrivateMessage(PrivateMessage m){}public void onGroupMessage(GroupMessage m){}
    public void onOnlineUsersChanged(List<UserSummary> users){}public void onFileRequest(FileMessage m){}public void onFileProgress(String id,long done,long total){}public void onError(ResultMessage r){}
}
