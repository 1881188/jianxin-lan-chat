package com.team.chat.client.ui;

import com.team.chat.client.network.*;
import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import java.awt.*;
import java.awt.event.*;
import java.time.*;
import java.util.*;
import java.util.List;
import java.util.function.Consumer;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.*;
import static com.team.chat.client.ui.ChatTheme.*;

/** Visible combined filters. Both calendar and results belong to one conversation. */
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
    private final JButton fromCalendar=button("日历",false),toCalendar=button("日历",false);
    private final JButton query=button("查找",true),more=button("更早的结果",false),locate=button("定位到聊天",false);
    private final JLabel status=label("只查当前会话；点击结果可定位到聊天",12,MUTED),conditions=label("",12,MUTED);
    private final DefaultListModel<HistoryEntry> results=new DefaultListModel<>();
    private final JList<HistoryEntry> list=new JList<>(results);
    private final javax.swing.Timer calendarDelay=new javax.swing.Timer(300,e->refreshCalendar());
    private HistoryFilter.Kind kind=HistoryFilter.Kind.ALL;
    private DateMode dateMode=DateMode.ALL;
    private HistoryRequestMessage pending;
    private HistoryDaysRequestMessage daysPending;
    private HistoryFilter activeFilter;
    private HistoryCursor cursor;
    private JPopupMenu calendarPopup;
    private HistoryCalendarPanel calendar;
    private boolean hasMore,closed;

    HistorySearchWindow(Window owner,ChatGateway gateway,String self,MessageType type,String peer,long group,PeopleDirectory people,Consumer<HistoryEntry> jump){
        super(owner,"查找聊天记录",ModalityType.MODELESS);
        this.gateway=gateway;this.self=self;this.type=type;this.peer=peer;this.group=group;this.people=people;this.jump=jump;
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);setSize(880,730);setMinimumSize(new Dimension(790,650));setLocationRelativeTo(owner);
        var root=PostalArt.sheet(new BorderLayout(12,16),false);root.setBorder(new EmptyBorder(22,24,20,24));
        var controls=clearColumn();controls.add(label(type==MessageType.PRIVATE_CHAT?"与 "+people.name(peer)+" 的聊天记录":"群 "+group+" 的聊天记录",22,TEXT));gap(controls,14);
        var searchRow=clear(new BorderLayout(12,0));searchRow.add(keyword);searchRow.add(query,BorderLayout.EAST);keyword.setToolTipText("搜索文字内容或文件名，最多 100 字");controls.add(searchRow);gap(controls,12);
        var typeRow=clear(new FlowLayout(FlowLayout.LEFT,8,0));typeRow.add(label("类型",13,MUTED));var typeChoices=new ButtonGroup();
        String[] names={"全部","文字","文件","表情"};int index=0;
        for(var value:HistoryFilter.Kind.values()){
            var choice=pill(names[index++]);typeChoices.add(choice);typeRow.add(choice);choice.setSelected(value==kind);
            choice.addActionListener(e->{kind=value;search();});
        }
        controls.add(typeRow);gap(controls,12);
        var dateRow=clear(new FlowLayout(FlowLayout.LEFT,8,0));dateRow.add(label("日期",13,MUTED));var dateChoices=new ButtonGroup();index=0;
        for(var value:DateMode.values()){
            var choice=pill(new String[]{"不限日期","某一天","日期范围"}[index++]);dateChoices.add(choice);dateRow.add(choice);choice.setSelected(value==dateMode);
            choice.addActionListener(e->{dateMode=value;updateDateControls();search();if(value!=DateMode.ALL)openCalendar(from,fromCalendar);});
        }
        controls.add(dateRow);gap(controls,10);
        for(var spinner:List.of(from,to)){
            spinner.setEditor(new JSpinner.DateEditor(spinner,"yyyy-MM-dd"));spinner.setPreferredSize(new Dimension(126,34));
            ((JSpinner.DateEditor)spinner.getEditor()).getFormat().setLenient(false);
            spinner.setValue(Date.from(LocalDate.now(zone).atStartOfDay(zone).toInstant()));
        }
        var range=clear(new FlowLayout(FlowLayout.LEFT,8,0));range.add(label("从",13,MUTED));range.add(from);range.add(fromCalendar);range.add(label("至",13,MUTED));range.add(to);range.add(toCalendar);controls.add(range);gap(controls,12);
        controls.add(label("类型、日期与关键词可组合；选中日期后自动查找，手输日期后点“查找”。",11,MUTED));gap(controls,8);controls.add(conditions);root.add(controls,BorderLayout.NORTH);
        for(var component:controls.getComponents())if(component instanceof JComponent child)child.setAlignmentX(0);
        list.setBackground(SURFACE);list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setCellRenderer((items,entry,row,selected,focus)->{
            var cell=vertical(selected?PALE:SURFACE);cell.setBorder(new EmptyBorder(14,14,14,14));
            cell.add(label((self.equals(entry.sender())?"我":people.name(entry.sender()))+" · "+MessageDates.full(entry.timestamp()),12,MUTED));gap(cell,7);
            String summary=AttachmentReference.parse(entry.content()).map(ref->"[文件] "+ref.name()).orElse(com.team.chat.client.sticker.StickerCatalog.summary(entry.content())).replace('\n',' ');
            if(summary.length()>85)summary=summary.substring(0,85)+"…";cell.add(label(summary,14,TEXT));return cell;
        });root.add(scroll(list));
        var footer=clear(new BorderLayout(8,8));footer.add(status);var actions=clear(new FlowLayout(FlowLayout.RIGHT,8,0));actions.add(more);actions.add(locate);footer.add(actions,BorderLayout.SOUTH);root.add(footer,BorderLayout.SOUTH);setContentPane(root);
        query.addActionListener(e->search());keyword.addActionListener(e->search());more.addActionListener(e->load());locate.addActionListener(e->locate());
        fromCalendar.addActionListener(e->openCalendar(from,fromCalendar));toCalendar.addActionListener(e->openCalendar(to,toCalendar));
        calendarDelay.setRepeats(false);keyword.getDocument().addDocumentListener(new DocumentListener(){
            private void changed(){if(calendarPopup!=null&&calendarPopup.isVisible())calendarDelay.restart();}
            public void insertUpdate(DocumentEvent e){changed();}public void removeUpdate(DocumentEvent e){changed();}public void changedUpdate(DocumentEvent e){changed();}
        });
        list.addListSelectionListener(e->locate.setEnabled(list.getSelectedValue()!=null));
        list.addMouseListener(new MouseAdapter(){public void mouseClicked(MouseEvent e){int row=list.locationToIndex(e.getPoint());if(e.getClickCount()==1&&row>=0&&list.getCellBounds(row,row).contains(e.getPoint())){list.setSelectedIndex(row);locate();}}});
        list.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER,0),"locate");list.getActionMap().put("locate",new AbstractAction(){public void actionPerformed(ActionEvent e){locate();}});
        getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE,0),"close-search");
        getRootPane().getActionMap().put("close-search",new AbstractAction(){public void actionPerformed(ActionEvent e){if(calendarPopup!=null&&calendarPopup.isVisible())closeCalendar();else dispose();}});
        gateway.addListener(this);more.setEnabled(false);locate.setEnabled(false);updateDateControls();
    }
    private static JToggleButton pill(String text){
        var choice=new JToggleButton(text){protected void paintComponent(Graphics graphics){
            var g=PostalArt.quality(graphics);g.setColor(isSelected()?new Color(0x344764):getModel().isRollover()?new Color(0xEDE5DC):SURFACE);
            g.fillRoundRect(0,0,getWidth(),getHeight(),12,12);g.setColor(ButtonInteraction.showFocus(this)?new Color(0xA78059):LINE);g.drawRoundRect(1,1,getWidth()-3,getHeight()-3,12,12);g.dispose();super.paintComponent(graphics);
        }};
        choice.setContentAreaFilled(false);choice.setBorderPainted(false);
        choice.setFont(font(Font.PLAIN,13));choice.setMargin(new Insets(7,14,7,14));ButtonInteraction.install(choice);
        choice.addItemListener(e->{choice.setBackground(choice.isSelected()?new Color(0x344764):SURFACE);choice.setForeground(choice.isSelected()?Color.WHITE:TEXT);});
        choice.setBackground(SURFACE);choice.setForeground(TEXT);return choice;
    }
    private void updateDateControls(){from.setEnabled(dateMode!=DateMode.ALL);fromCalendar.setEnabled(dateMode!=DateMode.ALL);to.setEnabled(dateMode==DateMode.RANGE);toCalendar.setEnabled(dateMode==DateMode.RANGE);}
    void open(){setVisible(true);toFront();search();}
    private LocalDate date(JSpinner spinner)throws java.text.ParseException {spinner.commitEdit();return ((Date)spinner.getValue()).toInstant().atZone(zone).toLocalDate();}
    private void openCalendar(JSpinner field,JButton anchor){
        closeCalendar();LocalDate selected;
        try{selected=date(field);if(selected.getYear()<1970||selected.getYear()>9999)throw new IllegalArgumentException();}
        catch(Exception invalid){status.setText("请先输入有效日期（1970–9999 年）");return;}
        calendarPopup=new JPopupMenu();calendarPopup.setLayout(new BorderLayout());
        calendar=new HistoryCalendarPanel(selected,LocalDate.now(zone),ignored->refreshCalendar(),chosen->{
            field.setValue(Date.from(chosen.atStartOfDay(zone).toInstant()));
            if(dateMode==DateMode.RANGE)try{if(date(from).isAfter(date(to))){var other=field==from?to:from;other.setValue(field.getValue());}}catch(java.text.ParseException ignored){}
            closeCalendar();search();
        });calendarPopup.add(calendar);
        calendarPopup.addPopupMenuListener(new PopupMenuListener(){
            public void popupMenuWillBecomeInvisible(PopupMenuEvent e){cancelDays();}public void popupMenuCanceled(PopupMenuEvent e){cancelDays();}public void popupMenuWillBecomeVisible(PopupMenuEvent e){}
        });calendarPopup.show(anchor,0,anchor.getHeight()+4);calendar.refresh();
    }
    private void refreshCalendar(){
        cancelDays();if(closed||calendar==null||calendarPopup==null||!calendarPopup.isVisible())return;
        try{daysPending=new HistoryDaysRequestMessage(self,type,peer,group,calendar.month().toString(),zone.getId(),keyword.getText().strip(),kind);gateway.requestHistoryDays(daysPending);}
        catch(RuntimeException unavailable){daysPending=null;calendar.failed("日期记录暂未加载，请重试或检查关键词长度");}
    }
    public void onHistoryDaysResult(HistoryDaysResultMessage result){
        if(closed||daysPending==null||!daysPending.getMessageId().equals(result.getRequestId()))return;daysPending=null;
        if(result.isSuccess())calendar.loaded(YearMonth.parse(result.getMonth()),result.getDayCounts());else calendar.failed(result.getMessage());
    }
    private void cancelDays(){calendarDelay.stop();if(daysPending!=null){gateway.cancelHistoryDays(daysPending.getMessageId());daysPending=null;}}
    private void closeCalendar(){cancelDays();if(calendarPopup!=null)calendarPopup.setVisible(false);calendarPopup=null;calendar=null;}
    private void search(){
        if(closed)return;
        try{
            long start=0,end=Long.MAX_VALUE;String dates="不限日期";
            if(dateMode!=DateMode.ALL){
                LocalDate first=date(from),last=dateMode==DateMode.DAY?first:date(to);
                if(first.getYear()<1970||last.getYear()>9999||last.isBefore(first))throw new IllegalArgumentException();
                start=Math.max(0,first.atStartOfDay(zone).toInstant().toEpochMilli());end=last.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();dates=first.equals(last)?first.toString():first+" 至 "+last;
            }
            activeFilter=new HistoryFilter(start,end,keyword.getText().strip(),kind);
            if(pending!=null)gateway.cancelHistory(pending.getMessageId());pending=null;cursor=null;hasMore=true;results.clear();
            String[] types={"全部","文字","文件","表情"};conditions.setText("当前结果条件："+types[kind.ordinal()]+" · "+dates+(activeFilter.keyword().isEmpty()?"":" · 关键词："+activeFilter.keyword()));
            status.setText("正在查找…");load();
        }catch(Exception invalid){status.setText("请检查日期顺序、日期格式或关键词长度（最多 100 字）");}
    }
    private void load(){
        if(closed||pending!=null||!hasMore||results.size()>=500)return;
        pending=new HistoryRequestMessage(self,type,peer,group,Math.min(30,500-results.size()),cursor,activeFilter,null);update();
        try{gateway.requestHistory(pending);}catch(RuntimeException unavailable){pending=null;status.setText("查询暂未完成，请重试");update();}
    }
    public void onHistoryResult(HistoryResultMessage result){
        if(closed||pending==null||!pending.getMessageId().equals(result.getRequestId()))return;pending=null;
        if(!result.isSuccess()){status.setText(result.getMessage());hasMore=false;update();return;}
        var ids=new HashSet<String>();for(int row=0;row<results.size();row++)ids.add(results.get(row).messageId());
        var entries=new ArrayList<>(result.getEntries());Collections.reverse(entries);for(var entry:entries)if(ids.add(entry.messageId()))results.addElement(entry);
        people.ensure(result.getEntries().stream().map(HistoryEntry::sender).toList());hasMore=result.hasMore();cursor=result.getNextCursor();
        status.setText(results.isEmpty()?"没有找到匹配的记录":results.size()>=500?"已显示 500 条，请缩小日期或关键词范围":"找到 "+results.size()+" 条；点击结果定位到聊天");update();
    }
    private void update(){query.setEnabled(!closed);more.setEnabled(!closed&&pending==null&&hasMore&&results.size()<500);more.setText(pending==null?"更早的结果":"查询中…");}
    private void locate(){var entry=list.getSelectedValue();if(entry!=null){closeCalendar();jump.accept(entry);setVisible(false);}}
    void peopleChanged(){list.repaint();}
    public void onDisconnected(Throwable cause){status.setText("连接已断开，请重新登录后查询");dispose();}
    public void dispose(){if(!closed){closed=true;closeCalendar();if(pending!=null)gateway.cancelHistory(pending.getMessageId());gateway.removeListener(this);}super.dispose();}
    public void onRegisterResult(ResultMessage r){}public void onLoginResult(ResultMessage r){}public void onPrivateMessage(PrivateMessage m){}public void onGroupMessage(GroupMessage m){}
    public void onOnlineUsersChanged(List<UserSummary> users){}public void onFileRequest(FileMessage m){}public void onFileProgress(String id,long done,long total){}public void onError(ResultMessage r){}
}
