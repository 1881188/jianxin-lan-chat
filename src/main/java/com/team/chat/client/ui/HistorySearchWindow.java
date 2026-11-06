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
import static com.team.chat.client.ui.ChatTheme.*;

/** Search belongs to one conversation; choosing a hit asks the owning chat to load its context. */
final class HistorySearchWindow extends JDialog implements ClientEventListener {
    private final ChatGateway gateway;private final String self,peer;private final MessageType type;private final long group;
    private final PeopleDirectory people;private final Consumer<HistoryEntry> jump;
    private final JTextField keyword=input("");private final JComboBox<String> kind=new JComboBox<>(new String[]{"全部","文字","文件","表情"});
    private final JCheckBox dates=new JCheckBox("按日期");private final JSpinner from=new JSpinner(new SpinnerDateModel()),to=new JSpinner(new SpinnerDateModel());
    private final JButton query=button("查找",true),more=button("更早的结果",false),locate=button("定位到聊天",false);
    private final JLabel status=label("只查当前会话；点击结果可定位到聊天",12,MUTED);
    private final DefaultListModel<HistoryEntry> results=new DefaultListModel<>();private final JList<HistoryEntry> list=new JList<>(results);
    private HistoryRequestMessage pending;private HistoryFilter activeFilter;private HistoryCursor cursor;private boolean hasMore,closed;
    HistorySearchWindow(Window owner,ChatGateway gateway,String self,MessageType type,String peer,long group,PeopleDirectory people,Consumer<HistoryEntry> jump){
        super(owner,"查找聊天记录",ModalityType.MODELESS);this.gateway=gateway;this.self=self;this.type=type;this.peer=peer;this.group=group;this.people=people;this.jump=jump;
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);setSize(790,650);setMinimumSize(new Dimension(700,520));setLocationRelativeTo(owner);
        var root=PostalArt.sheet(new BorderLayout(12,12),false);root.setBorder(new EmptyBorder(20,22,18,22));
        var controls=clearColumn();controls.add(label(type==MessageType.PRIVATE_CHAT?"与 "+people.name(peer)+" 的聊天记录":"群 "+group+" 的聊天记录",20,TEXT));gap(controls,12);
        var searchRow=clear(new BorderLayout(10,0));searchRow.add(keyword);searchRow.add(kind,BorderLayout.WEST);searchRow.add(query,BorderLayout.EAST);controls.add(searchRow);gap(controls,10);
        from.setEditor(new JSpinner.DateEditor(from,"yyyy-MM-dd"));to.setEditor(new JSpinner.DateEditor(to,"yyyy-MM-dd"));from.setValue(Date.from(LocalDate.now().minusDays(30).atStartOfDay(ZoneId.systemDefault()).toInstant()));
        var range=clear(new FlowLayout(FlowLayout.LEFT,8,0));range.add(dates);range.add(from);range.add(label("至",12,MUTED));range.add(to);controls.add(range);root.add(controls,BorderLayout.NORTH);
        list.setBackground(SURFACE);list.setCellRenderer((items,entry,index,selected,focus)->{
            var cell=vertical(selected?PALE:SURFACE);cell.setBorder(new EmptyBorder(12,12,12,12));
            var title=label((self.equals(entry.sender())?"我":people.name(entry.sender()))+" · "+MessageDates.full(entry.timestamp()),12,MUTED);title.putClientProperty("html.disable",true);cell.add(title);gap(cell,7);
            String summary=AttachmentReference.parse(entry.content()).map(ref->"[文件] "+ref.name()).orElse(com.team.chat.client.sticker.StickerCatalog.summary(entry.content())).replace('\n',' ');
            if(summary.length()>85)summary=summary.substring(0,85)+"…";var body=label(summary,14,TEXT);body.putClientProperty("html.disable",true);cell.add(body);return cell;
        });root.add(scroll(list));var footer=clear(new BorderLayout());footer.add(status);var actions=clear(new FlowLayout(FlowLayout.RIGHT,8,0));actions.add(more);actions.add(locate);footer.add(actions,BorderLayout.SOUTH);root.add(footer,BorderLayout.SOUTH);setContentPane(root);
        query.addActionListener(e->search());keyword.addActionListener(e->search());more.addActionListener(e->load());locate.addActionListener(e->locate());
        list.addListSelectionListener(e->locate.setEnabled(list.getSelectedValue()!=null));
        list.addMouseListener(new MouseAdapter(){public void mouseClicked(MouseEvent e){int i=list.locationToIndex(e.getPoint());if(e.getClickCount()==1&&i>=0&&list.getCellBounds(i,i).contains(e.getPoint())){list.setSelectedIndex(i);locate();}}});
        list.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER,0),"locate");list.getActionMap().put("locate",new AbstractAction(){public void actionPerformed(ActionEvent e){locate();}});
        gateway.addListener(this);more.setEnabled(false);locate.setEnabled(false);
    }
    void open(){setVisible(true);toFront();search();}
    private void search(){
        try{
            from.commitEdit();to.commitEdit();long start=0,end=Long.MAX_VALUE;
            if(dates.isSelected()){
                var zone=ZoneId.systemDefault();start=((Date)from.getValue()).toInstant().atZone(zone).toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli();
                end=((Date)to.getValue()).toInstant().atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
            }
            activeFilter=new HistoryFilter(start,end,keyword.getText().strip(),HistoryFilter.Kind.values()[kind.getSelectedIndex()]);
            if(pending!=null)gateway.cancelHistory(pending.getMessageId());pending=null;cursor=null;hasMore=true;results.clear();load();
        }catch(Exception invalid){status.setText("请检查日期顺序或关键词长度（最多 100 字）");}
    }
    private void load(){
        if(closed||pending!=null||!hasMore||results.size()>=500)return;
        pending=new HistoryRequestMessage(self,type,peer,group,Math.min(30,500-results.size()),cursor,activeFilter,null);update();
        try{gateway.requestHistory(pending);}catch(RuntimeException unavailable){pending=null;status.setText("查询暂未完成，请重试");update();}
    }
    public void onHistoryResult(HistoryResultMessage result){
        if(closed||pending==null||!pending.getMessageId().equals(result.getRequestId()))return;pending=null;
        if(!result.isSuccess()){status.setText(result.getMessage());update();return;}
        var ids=new HashSet<String>();for(int i=0;i<results.size();i++)ids.add(results.get(i).messageId());
        var entries=new ArrayList<>(result.getEntries());Collections.reverse(entries);for(var entry:entries)if(ids.add(entry.messageId()))results.addElement(entry);
        people.ensure(result.getEntries().stream().map(HistoryEntry::sender).toList());hasMore=result.hasMore();cursor=result.getNextCursor();
        status.setText(results.isEmpty()?"没有找到匹配的记录":results.size()>=500?"已显示 500 条，请缩小日期或关键词范围":"找到 "+results.size()+" 条；点击结果定位到聊天");update();
    }
    private void update(){query.setEnabled(!closed);more.setEnabled(!closed&&pending==null&&hasMore&&results.size()<500);more.setText(pending==null?"更早的结果":"查询中…");}
    private void locate(){var entry=list.getSelectedValue();if(entry!=null){jump.accept(entry);setVisible(false);}}
    void peopleChanged(){list.repaint();}
    public void onDisconnected(Throwable cause){status.setText("连接已断开，请重新登录后查询");dispose();}
    public void dispose(){if(!closed){closed=true;if(pending!=null)gateway.cancelHistory(pending.getMessageId());gateway.removeListener(this);}super.dispose();}
    public void onRegisterResult(ResultMessage r){}public void onLoginResult(ResultMessage r){}public void onPrivateMessage(PrivateMessage m){}public void onGroupMessage(GroupMessage m){}
    public void onOnlineUsersChanged(List<UserSummary> users){}public void onFileRequest(FileMessage m){}public void onFileProgress(String id,long done,long total){}public void onError(ResultMessage r){}
}
