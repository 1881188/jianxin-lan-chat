package com.team.chat.client.ui;

import com.team.chat.client.network.*;
import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import java.awt.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.List;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import static com.team.chat.client.ui.ChatTheme.*;

/** Read-only conversation timeline with correlated, cancellable pagination on EDT. */
final class HistoryWindow extends JDialog implements ClientEventListener {
    private final ChatGateway gateway;
    private final com.team.chat.client.file.ClientAttachments attachments;
    private final String self, peer;
    private final MessageType type;
    private final long group;
    private final HistoryTimeline timeline;
    private final DefaultListModel<HistoryEntry> rows = new DefaultListModel<>();
    private final JList<HistoryEntry> list = new JList<>(rows);
    private final JScrollPane pane = scroll(list);
    private final JButton earlier = button("查看历史", true);
    private final JLabel status = label("查询保存在服务器中的历史记录", 12, MUTED);
    private final JLabel count = label("尚未加载", 12, MUTED);
    private HistoryRequestMessage pending;
    private HistoryCursor cursor;
    private boolean loaded, hasMore = true, connected = true, released;
    HistoryWindow(Window owner, ChatGateway gateway, String self, MessageType type, String peer, long group, boolean demo) {
        this(owner,gateway,self,type,peer,group,demo,null);
    }
    HistoryWindow(Window owner,ChatGateway gateway,String self,MessageType type,String peer,long group,boolean demo,com.team.chat.client.file.ClientAttachments attachments){
        super(owner, "见信 · 历史消息", ModalityType.MODELESS);
        this.gateway = gateway; this.self = self; this.type = type; this.peer = peer; this.group = group;this.attachments=attachments;
        timeline = new HistoryTimeline(self, type, peer, group);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE); setSize(780, 700); setMinimumSize(new Dimension(650, 550)); setLocationRelativeTo(owner);
        JPanel root = PostalArt.scene(new BorderLayout(0,14),false);root.setBorder(new EmptyBorder(46,18,18,18));
        JPanel header = card(new BorderLayout(16, 0), SURFACE); header.setBorder(new EmptyBorder(24, 26, 22, 26));
        JPanel titles = vertical(SURFACE);titles.add(badge("回顾每一次交流"));gap(titles,14); titles.add(label(type == MessageType.PRIVATE_CHAT ? "与 " + peer + " 的历史" : "群 " + group + " · 历史消息", 23, TEXT));
        gap(titles, 9); titles.add(label(demo ? "演示历史 · 不代表数据库内容" : "主聊天显示最近对话；这里可分页查看更早记录 · 查询不清除未读", 12, MUTED));
        header.add(titles); JPanel historyAction=panel(new GridBagLayout(),SURFACE);historyAction.add(earlier);header.add(historyAction, BorderLayout.EAST); root.add(header, BorderLayout.NORTH);
        list.setBackground(SURFACE); list.setBorder(new EmptyBorder(15, 20, 15, 20));
        list.setCellRenderer((items, entry, index, selected, focus) -> {
            JPanel cell = vertical(SURFACE); cell.setBorder(new EmptyBorder(8, 6, 14, 6));
            String time = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").format(Instant.ofEpochMilli(entry.timestamp()).atZone(ZoneId.systemDefault()));
            cell.add(label((self.equals(entry.sender()) ? "我" : entry.sender()) + "   " + time, 12, MUTED)); gap(cell, 7);
            cell.add(AttachmentCards.view(entry.content(),self.equals(entry.sender()),Math.max(460,pane.getViewport().getWidth()-65),.75,attachments,new AttachmentTarget(type,peer,group)));
            return cell;
        });
        root.add(pane); JPanel footer = card(new BorderLayout(15, 0), SURFACE); footer.setBorder(new EmptyBorder(16, 26, 18, 26));
        footer.add(status); footer.add(count, BorderLayout.EAST); root.add(footer, BorderLayout.SOUTH); setContentPane(root);
        earlier.addActionListener(e -> load()); gateway.addListener(this);
        list.setToolTipText("点击历史附件卡片，或选中附件后按 Enter 下载");
        list.addMouseListener(new java.awt.event.MouseAdapter(){public void mouseClicked(java.awt.event.MouseEvent e){
            int index=list.locationToIndex(e.getPoint());if(e.getClickCount()==1&&index>=0&&list.getCellBounds(index,index).contains(e.getPoint()))downloadAt(index);
        }});
        list.getInputMap().put(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ENTER,0),"download-attachment");
        list.getActionMap().put("download-attachment",new AbstractAction(){public void actionPerformed(java.awt.event.ActionEvent e){downloadAt(list.getSelectedIndex());}});
    }
    private void downloadAt(int index){
        if(index<0||attachments==null||!connected)return;
        AttachmentReference.parse(rows.get(index).content()).ifPresent(ref->{
            var state=attachments.state(ref.id());
            if(attachments.active(ref.id())&&state!=null&&state.phase().active()){attachments.cancel();return;}
            if(state!=null&&state.upload()&&(state.phase()==com.team.chat.client.file.AttachmentUpdate.Phase.FAILED||state.phase()==com.team.chat.client.file.AttachmentUpdate.Phase.CANCELLED))return;
            AttachmentCards.chooseDownload(this,attachments,new AttachmentTarget(type,peer,group),ref);
        });
    }
    void attachmentsChanged(){list.repaint();}
    void showHistory() { setVisible(true); toFront(); if (!loaded && pending == null) load(); }
    private void load() {
        if (!connected || pending != null || (loaded && !hasMore) || timeline.remaining() == 0) return;
        // Publish pending ID before invoking gateway; even synchronous implementations cannot race registration.
        pending = new HistoryRequestMessage(self, type, peer, group, Math.min(30, timeline.remaining()), loaded ? cursor : null);
        updateButton(); say("正在加载历史消息…");
        try { gateway.requestHistory(pending); }
        catch (RuntimeException failure) { pending = null; say("暂时无法查询，请重试或更新客户端"); updateButton(); }
    }
    private void updateButton() {
        earlier.setText(pending != null ? "加载中…" : timeline.remaining() == 0 ? "已达显示上限" : !loaded ? "查看历史" : hasMore ? "加载更早" : "已无更早记录");
        earlier.setEnabled(connected && pending == null && (!loaded || hasMore) && timeline.remaining() > 0);
    }
    private void say(String text) { status.setText(text); status.setToolTipText(text); }
    public void onHistoryResult(HistoryResultMessage result) {
        if (released || pending == null || !pending.getMessageId().equals(result.getRequestId())) return;
        pending = null;
        if (result.getConversationType() != type || !java.util.Objects.equals(result.getPeerUsername(), peer) || result.getGroupId() != group) {
            say("响应会话不一致，请重试"); updateButton(); return;
        }
        if (!result.isSuccess()) { say(result.getMessage() + "；可重试"); updateButton(); return; }
        try {
            boolean first = !loaded;
            Anchor anchor = anchor(); timeline.merge(result.getEntries());
            cursor = result.getNextCursor(); hasMore = result.hasMore(); loaded = true;
            render(anchor, first); say(result.getEntries().isEmpty() && rows.isEmpty() ? "这段会话暂无历史消息" : hasMore ? "已加载，可继续查看更早的记录" : "已到最早记录");
        } catch (IllegalArgumentException failure) { say("响应内容与当前会话不符"); }
        updateButton();
    }
    private record Anchor(String id, int offset, boolean bottom) { }
    private Anchor anchor() {
        int index = list.getFirstVisibleIndex(); Rectangle bounds = index < 0 ? null : list.getCellBounds(index, index);
        var bar = pane.getVerticalScrollBar();
        return new Anchor(index < 0 ? null : rows.get(index).messageId(), bounds == null ? 0 : pane.getViewport().getViewPosition().y - bounds.y,
                bar.getValue() + bar.getVisibleAmount() >= bar.getMaximum() - 24);
    }
    private void render(Anchor anchor, boolean bottom) {
        rows.clear(); timeline.entries().forEach(rows::addElement); count.setText(rows.size() + " 条记录");
        SwingUtilities.invokeLater(() -> {
            if (released) return;
            if (bottom && !rows.isEmpty()) list.ensureIndexIsVisible(rows.size() - 1);
            else if (anchor.id() != null) for (int i = 0; i < rows.size(); i++) if (rows.get(i).messageId().equals(anchor.id())) {
                Rectangle rect = list.getCellBounds(i, i); if (rect != null) pane.getViewport().setViewPosition(new Point(0, Math.max(0, rect.y + anchor.offset()))); break;
            }
        });
    }
    private void live(HistoryEntry entry) {
        if (released || !timeline.matches(entry)) return;
        Anchor anchor = anchor(); timeline.merge(List.of(entry)); render(anchor, loaded && anchor.bottom()); updateButton();
    }
    public void onPrivateMessage(PrivateMessage message) {
        live(new HistoryEntry(message.getMessageId(), MessageType.PRIVATE_CHAT, message.getSender(), message.getReceiver(), 0, message.getContent(), message.getTimestamp()));
    }
    public void onGroupMessage(GroupMessage message) {
        live(new HistoryEntry(message.getMessageId(), MessageType.GROUP_CHAT, message.getSender(), null, message.getGroupId(), message.getContent(), message.getTimestamp()));
    }
    public void onDisconnected(Throwable cause) {
        connected = false; if (pending != null) gateway.cancelHistory(pending.getMessageId()); pending = null;
        say("连接已断开；重新登录后再打开历史窗口"); updateButton();
    }
    public void onConnectionStateChanged(ClientConnectionState state) { if (state == ClientConnectionState.DISCONNECTED) onDisconnected(null); }
    public void onRegisterResult(ResultMessage message) { }
    public void onLoginResult(ResultMessage message) { }
    public void onOnlineUsersChanged(List<UserSummary> users) { }
    public void onFileRequest(FileMessage message) { }
    public void onFileProgress(String id, long done, long total) { }
    public void onError(ResultMessage error) { /* Unrelated errors must not clear a correlated history query. */ }
    @Override public void dispose() {
        if (!released) { released = true; if (pending != null) gateway.cancelHistory(pending.getMessageId()); pending = null; gateway.removeListener(this); }
        super.dispose();
    }
}
