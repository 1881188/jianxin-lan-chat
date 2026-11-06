package com.team.chat.client.ui;

import com.team.chat.client.network.*;
import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import java.awt.*;
import java.awt.event.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.List;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import static com.team.chat.client.ui.ChatTheme.*;

/** Modeless group workspace sharing its owner's authenticated gateway. All access is on EDT. */
final class GroupChatWindow extends JDialog implements ClientEventListener {
    private final ChatGateway gateway;
    private final String self;
    private final boolean demo;
    private final com.team.chat.client.file.ClientAttachments attachments;
    private final GroupConversationStore store = new GroupConversationStore();
    private final DefaultListModel<GroupConversationStore.Conversation> model = new DefaultListModel<>();
    private final JList<GroupConversationStore.Conversation> groups = new JList<>(model);
    private final JLabel title = label("选择群聊，汇聚想法", 23, TEXT);
    private final JLabel subtitle = label("左侧打开一个群会话", 12, MUTED);
    private final JLabel notice = label(" ", 12, MUTED);
    private final JPanel messages = paperColumn();
    private final JScrollPane messageScroll = scroll(messages);
    private final JTextArea composer = new JTextArea(2, 25);
    private final StickerComposer stickerComposer = new StickerComposer(composer);
    private final JButton send = button("发送到群聊  ↗", true);
    private GroupConversationStore.Conversation selected;
    private final java.util.Map<Long, String> pending = new java.util.HashMap<>();
    private final java.util.Map<Long, Timer> timeouts = new java.util.HashMap<>();
    private boolean authenticated = true, released;
    private HistoryWindow historyWindow;
    private java.util.function.Consumer<Boolean> unreadListener=ignored->{};
    private HistoryRequestMessage recentHistory;
    private long recentThrough;
    private final java.util.Map<Long,Long> readableThrough=new java.util.HashMap<>();
    private final java.util.Set<Long> historyLoaded=new java.util.HashSet<>();
    private final java.util.Map<String,GroupRequestMessage> readRequests=new java.util.HashMap<>();
    private final java.util.Map<Long,GroupSummary> memberships = new java.util.TreeMap<>();
    private GroupRequestMessage managementPending;
    private final java.util.Set<Long> revoked = new java.util.HashSet<>();
    private final JButton create = button("＋ 创建群",false), join = button("按群号加入",false),
            refresh = button("刷新我的群",false), members = button("查看成员",false),
            leave = button("退出群聊",false), disband = button("解散群聊",false);

    GroupChatWindow(JFrame owner, ChatGateway gateway, String self, boolean demo) {
        this(owner,gateway,self,demo,null);
    }
    GroupChatWindow(JFrame owner,ChatGateway gateway,String self,boolean demo,com.team.chat.client.file.ClientAttachments attachments){
        super(owner, "见信 · 群聊空间", false);
        this.gateway = gateway; this.self = self; this.demo = demo;this.attachments=attachments;
        setDefaultCloseOperation(HIDE_ON_CLOSE);
        setSize(1080, 740); setMinimumSize(new Dimension(900, 640)); setLocationRelativeTo(owner);
        JPanel root = PostalArt.scene(new BorderLayout(0,0),false); root.setBorder(new EmptyBorder(54,18,18,18));
        JPanel side = PostalArt.sidebar(new BorderLayout(0, 20));
        side.setPreferredSize(new Dimension(250, 0)); side.setBorder(new EmptyBorder(28, 22, 22, 22));
        JPanel heading = clearColumn();
        heading.add(badge("一起聊点什么")); gap(heading, 18);
        heading.add(label("群聊空间", 25, Color.WHITE)); gap(heading, 10);
        heading.add(label(demo ? "演示群 · 模拟消息" : "我的群会话", 12, new Color(0xCDD2E0))); gap(heading, 24);
        create.addActionListener(e -> createGroup());
        join.addActionListener(e -> joinGroup());
        refresh.addActionListener(e -> refreshMemberships());
        for(JButton action:List.of(create,join,refresh)) { action.setAlignmentX(0);heading.add(action);gap(heading,8); }
        side.add(heading, BorderLayout.NORTH);
        groups.setBackground(PostalArt.NAVY);groups.setOpaque(false); groups.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        groups.setFixedCellHeight(80);
        groups.setCellRenderer((list, value, index, chosen, focused) -> {
            JPanel row = chosen?card(new BorderLayout(12,0),PALE):clear(new BorderLayout(12,0));
            row.setBorder(new EmptyBorder(14, 10, 14, 8)); row.add(new Avatar("群", 42, PALE), BorderLayout.WEST);
            JPanel text = clearColumn(); text.add(label(value.title, 14, chosen?TEXT:Color.WHITE)); gap(text, 6);
            text.add(label(unread(value.id)?"有未读消息":"群号 " + value.id,11,chosen?MUTED:new Color(0xCDD2E0)));
            row.add(text);
            if(unread(value.id)){JLabel dot=new JLabel(new UnreadDot(14));dot.setToolTipText("群里有未读消息，打开这个群后清除");row.add(dot,BorderLayout.EAST);}
            row.getAccessibleContext().setAccessibleName(value.title+(unread(value.id)?"，有未读消息":""));return row;
        });
        groups.addListSelectionListener(e -> { if (!e.getValueIsAdjusting()) select(groups.getSelectedValue()); });
        side.add(scroll(groups)); side.add(label("群列表以服务器确认为准", 11, new Color(0xCDD2E0)), BorderLayout.SOUTH);
        root.add(side, BorderLayout.WEST);
        JPanel main = PostalArt.sheet(new BorderLayout(0,8),true);main.setBorder(new EmptyBorder(8,10,10,12));
        JPanel top = clearColumn(); top.setOpaque(false);top.setBorder(new EmptyBorder(25, 28, 22, 28));
        top.add(title); gap(top, 8); top.add(subtitle);
        JPanel header = clear(new BorderLayout()); header.add(top);
        JButton history = button("查看历史", false);
        history.addActionListener(e -> {
            if (!authenticated || selected == null) { notice.setText("请先登录并选择群会话"); return; }
            if (historyWindow != null) historyWindow.dispose();
            historyWindow = new HistoryWindow(this, gateway, self, com.team.chat.common.protocol.MessageType.GROUP_CHAT, null, selected.id, demo,attachments);
            historyWindow.showHistory();
        });
        JPanel headerActions = clear(new FlowLayout(FlowLayout.LEFT, 6, 4));
        members.addActionListener(e -> requestSelected(GroupAction.MEMBERS));
        leave.addActionListener(e -> confirmRemoval(false));
        disband.addActionListener(e -> confirmRemoval(true));
        for(JButton action:List.of(history,members,leave,disband))headerActions.add(action);
        header.add(headerActions, BorderLayout.SOUTH); main.add(header, BorderLayout.NORTH);
        messages.setBorder(new EmptyBorder(20, 22, 16, 18)); main.add(messageScroll);
        JPanel bottom = card(new BorderLayout(0, 12), SURFACE); bottom.setBorder(new EmptyBorder(15, 22, 18, 22));
        notice.setToolTipText("通用错误无法关联某条消息；请勿把服务器回显理解为全体成员已读。"); bottom.add(notice, BorderLayout.NORTH);
        composer.setFont(font(Font.PLAIN, 15)); composer.setLineWrap(true); composer.setWrapStyleWord(true);
        composer.setForeground(TEXT); composer.setBackground(SURFACE);composer.setOpaque(false); composer.setBorder(new EmptyBorder(8, 8, 8, 8)); bottom.add(stickerComposer);
        JPanel actions = clear(new BorderLayout());
        JButton stickers=button("表情包",false);stickers.addActionListener(e->stickerComposer.showPicker(stickers));
        JButton attach=button("发送附件",false);attach.addActionListener(e->{if(selected==null)notice.setText("请先选择群聊");
            else AttachmentCards.chooseUpload(this,attachments,new AttachmentTarget(MessageType.GROUP_CHAT,null,selected.id));});
        JPanel left=clear(new FlowLayout(FlowLayout.LEFT,8,0));left.add(stickers);left.add(attach);actions.add(left,BorderLayout.WEST);actions.add(send, BorderLayout.EAST);
        bottom.add(actions, BorderLayout.SOUTH); main.add(bottom, BorderLayout.SOUTH); root.add(main); setContentPane(root);
        send.addActionListener(e -> sendMessage());
        composer.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "send-group");
        composer.getActionMap().put("send-group", new AbstractAction() { public void actionPerformed(ActionEvent e) { sendMessage(); } });
        composer.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, InputEvent.SHIFT_DOWN_MASK), "insert-break");
        addComponentListener(new ComponentAdapter() { public void componentShown(ComponentEvent e) { refreshMemberships(); } });
        addWindowFocusListener(new WindowAdapter(){public void windowGainedFocus(WindowEvent e){if(selected!=null)loadRecent(selected.id);}});
        groups.addMouseListener(new MouseAdapter(){public void mouseClicked(MouseEvent e){
            int index=groups.locationToIndex(e.getPoint());
            if(index>=0&&groups.getCellBounds(index,index).contains(e.getPoint())&&selected==model.get(index))loadRecent(selected.id);
        }});
        gateway.addListener(this);
        refreshGroups(); if (!model.isEmpty()) groups.setSelectedIndex(0); else render();
        notice.setText(demo ? "模拟群管理：仅本次登录有效；可加入群号 3" : "打开窗口后自动获取我的群，可创建或按群号加入");
        updateSend();
    }
    void setUnreadListener(java.util.function.Consumer<Boolean> listener){unreadListener=listener;notifyUnread();}
    private boolean unread(long id){return demo?store.unread(id):store.unreadFromSequence(id);}
    private void notifyUnread(){groups.repaint();unreadListener.accept(demo?store.hasUnread():store.hasUnreadFromSequence());}
    void showWorkspace(){groups.clearSelection();select(null);setVisible(true);toFront();}
    private void loadRecent(long id){
        if(demo){markRead();return;}
        if(released||!authenticated||!isActive()||!memberships.containsKey(id))return;
        if(recentHistory!=null){if(recentHistory.getGroupId()==id)return;gateway.cancelHistory(recentHistory.getMessageId());}
        recentHistory=new HistoryRequestMessage(self,MessageType.GROUP_CHAT,null,id,30,null);
        recentThrough=store.open(id,null).latestSequence;
        try{gateway.requestHistory(recentHistory);}catch(RuntimeException unavailable){recentHistory=null;notice.setText("最近群消息暂未加载，未读提示已保留");}
    }
    public void onHistoryResult(HistoryResultMessage result){
        if(recentHistory==null||!recentHistory.getMessageId().equals(result.getRequestId()))return;
        long id=recentHistory.getGroupId();recentHistory=null;
        if(!result.isSuccess()){notice.setText(result.getMessage());return;}
        if(!memberships.containsKey(id))return;
        store.restore(id,result.getEntries());historyLoaded.add(id);
        readableThrough.merge(id,recentThrough,Math::max);
        if(selected!=null&&selected.id==id){render();markRead();}
    }
    private void createGroup() {
        String name=JOptionPane.showInputDialog(this,"给大家的群起个名字（1–40 个字符）","创建群",JOptionPane.PLAIN_MESSAGE);
        if(name==null)return;
        if(name.strip().isEmpty()||name.strip().length()>40){notice.setText("群名需为 1–40 个字符");return;}
        requestManagement(GroupAction.CREATE,0,name.strip());
    }
    private void joinGroup() {
        String value=JOptionPane.showInputDialog(this,"请输入群号"+(demo?"（演示可加入 3）":""),"加入群",JOptionPane.PLAIN_MESSAGE);
        if(value==null)return;
        try {
            long id=Long.parseLong(value.strip());if(id<=0)throw new NumberFormatException();
            requestManagement(GroupAction.JOIN,id,null);
        } catch(NumberFormatException bad){notice.setText("请输入有效的正整数群号");}
    }
    private void requestSelected(GroupAction action) {
        if(selected!=null)requestManagement(action,selected.id,null);
    }
    private void confirmRemoval(boolean dissolve) {
        if(selected==null)return;
        String message=dissolve?"解散后，服务器将删除该群、全部成员关系及该群历史消息。此操作不可撤销。":
                "退出后将无法发送群消息或查询该群历史，其他成员的记录不受影响。";
        if(JOptionPane.showConfirmDialog(this,message,dissolve?"确认解散群":"确认退出群",
                JOptionPane.OK_CANCEL_OPTION,JOptionPane.WARNING_MESSAGE)==JOptionPane.OK_OPTION)
            requestSelected(dissolve?GroupAction.DISBAND:GroupAction.LEAVE);
    }
    private void refreshMemberships() {
        if(authenticated&&!released&&managementPending==null)requestManagement(GroupAction.LIST_MINE,0,null);
    }
    private void requestManagement(GroupAction action,long id,String name) {
        if(!authenticated||released||managementPending!=null)return;
        var request=new GroupRequestMessage(self,action,id,name);
        managementPending=request;updateSend();notice.setText("正在等待服务器确认…");
        try {gateway.requestGroup(request);}
        catch(UnsupportedOperationException unavailable) {
            managementPending=null;updateSend();notice.setText("当前服务端或网关尚未开放群管理，请更新整合版");
        } catch(RuntimeException failure) {
            gateway.cancelGroup(request.getMessageId());managementPending=null;updateSend();
            notice.setText("请求未完成，请刷新列表确认结果");
        }
    }
    private void cancelManagement() {
        if(managementPending!=null)gateway.cancelGroup(managementPending.getMessageId());
        managementPending=null;
    }
    private void forgetGroup(long id) {
        if(historyWindow!=null){historyWindow.dispose();historyWindow=null;}
        if(selected!=null&&selected.id==id){groups.clearSelection();select(null);}
        revoked.add(id);memberships.remove(id);store.remove(id);pending.remove(id);
        historyLoaded.remove(id);
        readableThrough.remove(id);
        if(recentHistory!=null&&recentHistory.getGroupId()==id){gateway.cancelHistory(recentHistory.getMessageId());recentHistory=null;}
        for(var request:List.copyOf(readRequests.values()))if(request.getGroupId()==id){gateway.cancelGroup(request.getMessageId());readRequests.remove(request.getMessageId());}
        notifyUnread();
        Timer timeout=timeouts.remove(id);if(timeout!=null)timeout.stop();
    }
    private void remember(GroupSummary summary) {
        revoked.remove(summary.groupId());memberships.put(summary.groupId(),summary);
        store.open(summary.groupId(),summary.name()).title=summary.name();
        store.updateState(summary);
    }
    void applyDeliveryGroups(List<GroupSummary> summaries) {
        if(released)return;
        var ids=summaries.stream().map(GroupSummary::groupId).collect(java.util.stream.Collectors.toSet());
        for(var conversation:store.all())if(!ids.contains(conversation.id))forgetGroup(conversation.id);
        summaries.forEach(this::remember);refreshGroups();
        if(demo&&selected==null&&!model.isEmpty())groups.setSelectedIndex(0);
        updateSend();notifyUnread();
    }
    boolean permitsDelivery(long id) { return !released&&authenticated&&memberships.containsKey(id)&&!revoked.contains(id); }
    boolean acceptDelivery(GroupMessage message) {
        if(!permitsDelivery(message.getGroupId()))return false;
        onGroupMessage(message);
        return store.open(message.getGroupId(),null).messages.containsKey(message.getMessageId());
    }
    boolean acceptDelivery(DeliveryItem item){
        if(!(item.message() instanceof GroupMessage message)||!acceptDelivery(message))return false;
        store.observe(message.getGroupId(),item.sequence());notifyUnread();
        readableThrough.merge(message.getGroupId(),item.sequence(),Math::max);
        if(selected!=null&&selected.id==message.getGroupId())markRead();return true;
    }
    @Override public void onGroupResult(GroupResultMessage result) {
        var read=readRequests.remove(result.getRequestId());
        if(read!=null){
            if(!released&&result.isSuccess()&&memberships.containsKey(read.getGroupId())){
                result.getGroups().forEach(store::updateState);store.viewed(read.getGroupId());notifyUnread();markRead();
            }else if(!released){notice.setText(result.getMessage());}
            return;
        }
        if(released||managementPending==null||!managementPending.getMessageId().equals(result.getRequestId())
                ||managementPending.getAction()!=result.getAction()||managementPending.getGroupId()!=result.getGroupId())return;
        managementPending=null;
        if(!result.isSuccess()) {
            if(result.getCode()==ErrorCode.GROUP_PERMISSION_DENIED&&result.getAction()==GroupAction.MEMBERS) {
                forgetGroup(result.getGroupId());refreshGroups();
            }
            notice.setText(result.getCode()==ErrorCode.UNSUPPORTED_MESSAGE?
                    "服务器尚未开放动态群管理，请等待 A 完成正式接线":result.getMessage());
            notice.setToolTipText(notice.getText());updateSend();return;
        }
        switch(result.getAction()) {
            case LIST_MINE -> {
                var ids=result.getGroups().stream().map(GroupSummary::groupId).collect(java.util.stream.Collectors.toSet());
                for(var conversation:List.copyOf(store.all()))if(!ids.contains(conversation.id))forgetGroup(conversation.id);
                result.getGroups().forEach(this::remember);
            }
            case CREATE,JOIN,MEMBERS,MARK_READ -> remember(result.getGroups().get(0));
            case LEAVE,DISBAND -> forgetGroup(result.getGroupId());
        }
        refreshGroups();
        if(result.getAction()==GroupAction.CREATE||result.getAction()==GroupAction.JOIN)
            groups.setSelectedValue(store.open(result.getGroups().get(0).groupId(),null),true);
        else if(demo&&selected==null&&!model.isEmpty())groups.setSelectedIndex(0);
        if(selected!=null) {
            title.setText(selected.title);
            subtitle.setText("群号 "+selected.id+"  · 群主 "+memberships.get(selected.id).ownerUsername()+(demo?" · 演示":""));
        }
        notice.setText((demo?"演示 · ":"")+result.getMessage());updateSend();notifyUnread();
        if(result.getAction()==GroupAction.MEMBERS&&isVisible()) {
            var summary=result.getGroups().get(0);
            DefaultListModel<String> names=new DefaultListModel<>();
            for(String user:result.getMembers())names.addElement(user+(user.equals(summary.ownerUsername())?"  · 群主":""));
            JList<String> list=new JList<>(names);list.setFont(font(Font.PLAIN,15));list.setBackground(SURFACE);
            list.setFixedCellHeight(32);
            JScrollPane pane=scroll(list);pane.setPreferredSize(new Dimension(340,280));
            JOptionPane.showMessageDialog(this,pane,"群成员 · "+result.getMembers().size()+" 人",JOptionPane.PLAIN_MESSAGE);
        }
    }
    private void refreshGroups() {
        var keep = selected;
        // Do not rebuild for each echo: selection changes must not reset drafts or read state.
        for(int i=model.size()-1;i>=0;i--)if(!memberships.containsKey(model.get(i).id))model.remove(i);
        for (var conversation : store.all()) if (memberships.containsKey(conversation.id) && !model.contains(conversation)) model.addElement(conversation);
        if (keep != null) groups.setSelectedValue(keep, true);
        groups.repaint();
    }
    private void select(GroupConversationStore.Conversation next) {
        if (selected == next) return;
        stickerComposer.clearSticker();
        if (selected != null) selected.draft = composer.getText();
        selected = next; composer.setText(next == null ? "" : next.draft);
        title.setText(next == null ? "选择群聊，汇聚想法" : next.title);
        subtitle.setText(next == null ? "创建一个群，或输入群号加入" : "群号 " + next.id + "  · 群主 " + memberships.get(next.id).ownerUsername() + (demo?" · 演示":""));
        updateSend();render();if(next!=null)loadRecent(next.id);
    }
    private void markRead(){
        if(selected==null||!isVisible()||!isActive()||released)return;
        if(demo){store.viewed(selected.id);notifyUnread();return;}
        long through=readableThrough.getOrDefault(selected.id,0L);
        if(!authenticated||!historyLoaded.contains(selected.id)||through<=selected.readSequence||readRequests.size()>=6
                ||recentHistory!=null&&recentHistory.getGroupId()==selected.id)return;
        for(var request:readRequests.values())if(request.getGroupId()==selected.id)return;
        var request=new GroupRequestMessage(self,GroupAction.MARK_READ,selected.id,null,through);
        readRequests.put(request.getMessageId(),request);
        try{gateway.requestGroup(request);}catch(RuntimeException unavailable){readRequests.remove(request.getMessageId());notice.setText("群阅读位置暂未保存，未读提示已保留");}
    }
    private void sendMessage() {
        if (!authenticated || selected == null || !memberships.containsKey(selected.id) || managementPending!=null) { notice.setText("请等待群列表确认并选择群会话"); return; }
        if (pending.containsKey(selected.id)) return;
        String text = stickerComposer.content();
        if (text.isBlank() || text.length() > 4000) { notice.setText("消息需为 1–4000 个字符"); return; }
        long id = selected.id; pending.put(id, text); updateSend();
        Timer timeout = new Timer(10000, e -> {
            pending.remove(id); timeouts.remove(id); updateSend();
            notice.setText("群 " + id + " 暂未收到回显，草稿已保留；结果未知，请勿直接重复发送");
        });
        timeout.setRepeats(false); timeouts.put(id, timeout); timeout.start();
        gateway.sendGroup(id, text);
        notice.setText("正在等待服务器回显…");
    }
    private void updateSend() {
        boolean idle=authenticated&&!released&&managementPending==null;
        boolean known=selected!=null&&memberships.containsKey(selected.id);
        boolean owner=known&&self.equals(memberships.get(selected.id).ownerUsername());
        send.setEnabled(idle&&known&&!pending.containsKey(selected.id));
        create.setEnabled(idle);join.setEnabled(idle);refresh.setEnabled(idle);
        members.setEnabled(idle&&known);leave.setEnabled(idle&&known&&!owner);disband.setEnabled(idle&&owner);
        leave.setToolTipText(owner?"群主不能直接退出，可选择解散": "退出后将无法查询该群历史");
    }
    private void clearPending() {
        timeouts.values().forEach(Timer::stop); timeouts.clear(); pending.clear(); updateSend();
    }
    private void render(){render(true);}
    private void render(boolean scrollToEnd) {
        int scroll=messageScroll.getVerticalScrollBar().getValue();
        messages.removeAll();
        if (selected == null || selected.messages.isEmpty()) {
            JPanel empty = vertical(SURFACE); empty.setOpaque(false); empty.setBorder(new EmptyBorder(70, 20, 40, 20));
            empty.add(StickerAssets.mascot(0,120)); gap(empty, 24);
            empty.add(label(selected == null ? "让好想法，在群里相遇" : "从第一句话开始", 23, TEXT)); gap(empty, 14);
            empty.add(label("发送后的消息以服务器回显为准", 13, MUTED)); messages.add(empty);
        } else for (GroupMessage message : selected.messages.values().stream().sorted(java.util.Comparator.comparingLong(GroupMessage::getTimestamp).thenComparing(GroupMessage::getMessageId)).toList()) {
            boolean own = self.equals(message.getSender());
            JPanel row = panel(new BorderLayout(), SURFACE); row.setOpaque(false); row.setBorder(new EmptyBorder(0, 0, 18, 0));
            JPanel body = vertical(SURFACE); body.setOpaque(false);
            String time = MessageDates.full(message.getTimestamp());
            body.add(label((own ? "我" : message.getSender()) + "   " + time, 11, MUTED)); gap(body, 7);
            JComponent bubble=AttachmentCards.view(message.getContent(),own,350,.75,attachments,new AttachmentTarget(MessageType.GROUP_CHAT,null,selected.id));body.add(bubble);
            if (own) { gap(body, 5);String state=demo?"演示回显":"服务器已保存 · 不代表全员送达或已读";
                var ref=AttachmentReference.parse(message.getContent());if(ref.isPresent()&&attachments!=null){var update=attachments.state(ref.get().id());
                    if(update!=null&&update.upload())state=update.phase().label();}
                body.add(label(state,10,MUTED)); }
            body.setPreferredSize(new Dimension(Math.max(210,bubble.getPreferredSize().width), body.getPreferredSize().height)); row.add(body, own ? BorderLayout.EAST : BorderLayout.WEST);
            row.setMaximumSize(new Dimension(Integer.MAX_VALUE, row.getPreferredSize().height)); messages.add(row);
        }
        messages.add(Box.createVerticalGlue()); messages.revalidate(); messages.repaint();
        SwingUtilities.invokeLater(() -> messageScroll.getVerticalScrollBar().setValue(scrollToEnd?messageScroll.getVerticalScrollBar().getMaximum():scroll));
    }
    public void onGroupMessage(GroupMessage message) {
        if(released || revoked.contains(message.getGroupId()))return;
        if(self.equals(message.getSender())&&attachments!=null)AttachmentReference.parse(message.getContent()).ifPresent(attachments::confirmed);
        try {
            boolean fresh = store.receive(message, selected == null ? null : selected.id, isVisible()&&isActive(), self);
            if(self.equals(message.getSender())&&AttachmentReference.parse(message.getContent()).isPresent())store.open(message.getGroupId(),null).messages.put(message.getMessageId(),message);
            if(!memberships.containsKey(message.getGroupId()))refreshMemberships();
            if (fresh && self.equals(message.getSender()) && message.getContent().equals(pending.get(message.getGroupId()))) {
                long id = message.getGroupId(); pending.remove(id);
                Timer timeout = timeouts.remove(id); if (timeout != null) timeout.stop();
                var conversation = store.open(id, null);
                if (selected == conversation) {
                    stickerComposer.acknowledge(message.getContent()); conversation.draft = composer.getText();
                } else if (conversation.draft.equals(message.getContent())) conversation.draft = "";
                updateSend();
            }
            refreshGroups();notifyUnread();
            if (fresh && selected != null && selected.id == message.getGroupId()) render();
            if (fresh && self.equals(message.getSender())) notice.setText("群 " + message.getGroupId() + " 已收到服务器回显；不代表全体成员已读");
        } catch (IllegalStateException full) { notice.setText(full.getMessage()); }
    }
    void attachmentUpdated(com.team.chat.client.file.AttachmentUpdate update){
        if(released||update.reference()==null||!memberships.containsKey(update.target().groupId()))return;
        store.receive(new GroupMessage(update.reference().id(),self,update.target().groupId(),update.reference().token(),update.started(),ProtocolConstants.PROTOCOL_VERSION),null,false,self);
        refreshGroups();
    }
    void attachmentsChanged(long id){if(!released){if(selected!=null&&selected.id==id)render(false);if(historyWindow!=null)historyWindow.attachmentsChanged();}}
    public void onConnectionStateChanged(ClientConnectionState state) {
        authenticated = state == ClientConnectionState.AUTHENTICATED; updateSend();
    }
    public void onDisconnected(Throwable cause) { authenticated = false;cancelReadRequests();cancelManagement();clearPending(); notice.setText("连接已断开，请回到主窗口退出并重新登录"); }
    private void cancelReadRequests(){
        if(recentHistory!=null){gateway.cancelHistory(recentHistory.getMessageId());recentHistory=null;}
        readRequests.values().forEach(r->gateway.cancelGroup(r.getMessageId()));readRequests.clear();
    }
    public void onError(ResultMessage result) {
        clearPending();
        if(result.getCode()==ErrorCode.GROUP_PERMISSION_DENIED) {
            if(historyWindow!=null){historyWindow.dispose();historyWindow=null;}
            refreshMemberships();
        }
        notice.setText("服务器提示（不关联具体消息）：" + result.getMessage()); notice.setToolTipText(notice.getText());
    }
    public void onRegisterResult(ResultMessage result) { }
    public void onLoginResult(ResultMessage result) { }
    public void onOnlineUsersChanged(List<UserSummary> users) { }
    public void onPrivateMessage(PrivateMessage message) { }
    public void onFileRequest(FileMessage message) { }
    public void onFileProgress(String id, long done, long total) { }
    @Override public void dispose() {
        if (historyWindow != null) { historyWindow.dispose(); historyWindow = null; }
        if (!released) { released = true;cancelReadRequests();cancelManagement();clearPending();gateway.removeListener(this); }
        super.dispose();
    }
}
