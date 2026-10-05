package com.team.chat.client.ui;

import com.team.chat.client.network.*;
import com.team.chat.common.model.*;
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

    GroupChatWindow(JFrame owner, ChatGateway gateway, String self, boolean demo) {
        super(owner, "见信 · 群聊空间", false);
        this.gateway = gateway; this.self = self; this.demo = demo;
        setDefaultCloseOperation(HIDE_ON_CLOSE);
        setSize(1080, 740); setMinimumSize(new Dimension(900, 640)); setLocationRelativeTo(owner);
        JPanel root = PostalArt.scene(new BorderLayout(0,0),false); root.setBorder(new EmptyBorder(54,18,18,18));
        JPanel side = PostalArt.sidebar(new BorderLayout(0, 20));
        side.setPreferredSize(new Dimension(250, 0)); side.setBorder(new EmptyBorder(28, 22, 22, 22));
        JPanel heading = clearColumn();
        heading.add(badge("一起聊点什么")); gap(heading, 18);
        heading.add(label("群聊空间", 25, Color.WHITE)); gap(heading, 10);
        heading.add(label(demo ? "演示群 · 模拟消息" : "我的群会话", 12, new Color(0xCDD2E0))); gap(heading, 24);
        JButton open = button("＋ 打开群会话", false); open.addActionListener(e -> openGroup()); heading.add(open);
        side.add(heading, BorderLayout.NORTH);
        groups.setBackground(PostalArt.NAVY);groups.setOpaque(false); groups.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        groups.setFixedCellHeight(80);
        groups.setCellRenderer((list, value, index, chosen, focused) -> {
            JPanel row = chosen?card(new BorderLayout(12,0),PALE):clear(new BorderLayout(12,0));
            row.setBorder(new EmptyBorder(14, 10, 14, 8)); row.add(new Avatar("群", 42, PALE), BorderLayout.WEST);
            JPanel text = clearColumn(); text.add(label(value.title, 14, chosen?TEXT:Color.WHITE)); gap(text, 6);
            text.add(label(value.unread > 0 ? value.unread + " 条未读" : "群号 " + value.id, 11, chosen?MUTED:new Color(0xCDD2E0)));
            row.add(text); return row;
        });
        groups.addListSelectionListener(e -> { if (!e.getValueIsAdjusting()) select(groups.getSelectedValue()); });
        side.add(scroll(groups)); side.add(label("本次登录的群会话", 11, new Color(0xCDD2E0)), BorderLayout.SOUTH);
        root.add(side, BorderLayout.WEST);
        JPanel main = PostalArt.sheet(new BorderLayout(0,8),true);main.setBorder(new EmptyBorder(8,10,10,12));
        JPanel top = clearColumn(); top.setOpaque(false);top.setBorder(new EmptyBorder(25, 28, 22, 28));
        top.add(title); gap(top, 8); top.add(subtitle);
        JPanel header = clear(new BorderLayout()); header.add(top);
        JButton history = button("查看历史", false);
        history.addActionListener(e -> {
            if (!authenticated || selected == null) { notice.setText("请先登录并选择群会话"); return; }
            if (historyWindow != null) historyWindow.dispose();
            historyWindow = new HistoryWindow(this, gateway, self, com.team.chat.common.protocol.MessageType.GROUP_CHAT, null, selected.id, demo);
            historyWindow.showHistory();
        });
        JPanel headerActions = panel(new FlowLayout(FlowLayout.RIGHT, 22, 24), SURFACE);headerActions.setOpaque(false); headerActions.add(history);
        header.add(headerActions, BorderLayout.EAST); main.add(header, BorderLayout.NORTH);
        messages.setBorder(new EmptyBorder(20, 22, 16, 18)); main.add(messageScroll);
        JPanel bottom = card(new BorderLayout(0, 12), SURFACE); bottom.setBorder(new EmptyBorder(15, 22, 18, 22));
        notice.setToolTipText("通用错误无法关联某条消息；请勿把服务器回显理解为全体成员已读。"); bottom.add(notice, BorderLayout.NORTH);
        composer.setFont(font(Font.PLAIN, 15)); composer.setLineWrap(true); composer.setWrapStyleWord(true);
        composer.setForeground(TEXT); composer.setBackground(SURFACE);composer.setOpaque(false); composer.setBorder(new EmptyBorder(8, 8, 8, 8)); bottom.add(stickerComposer);
        JPanel actions = clear(new BorderLayout());
        JButton stickers=button("表情包",false);stickers.addActionListener(e->stickerComposer.showPicker(stickers));actions.add(stickers,BorderLayout.WEST); actions.add(send, BorderLayout.EAST);
        bottom.add(actions, BorderLayout.SOUTH); main.add(bottom, BorderLayout.SOUTH); root.add(main); setContentPane(root);
        send.addActionListener(e -> sendMessage());
        composer.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "send-group");
        composer.getActionMap().put("send-group", new AbstractAction() { public void actionPerformed(ActionEvent e) { sendMessage(); } });
        composer.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, InputEvent.SHIFT_DOWN_MASK), "insert-break");
        addComponentListener(new ComponentAdapter() { public void componentShown(ComponentEvent e) { markRead(); } });
        gateway.addListener(this);
        if (demo) { store.open(1, "项目讨论室"); store.open(2, "灵感交流站"); }
        refreshGroups(); if (!model.isEmpty()) groups.setSelectedIndex(0); else render();
        notice.setText(demo ? "模拟群聊：所有消息仅用于演示" : "群号由管理员提供；打开会话不会创建群或加入群");
        send.setEnabled(selected != null);
    }
    private void openGroup() {
        JTextField id = input(""), alias = input("");
        JPanel form = panel(new GridLayout(0, 1, 0, 8), SURFACE);
        form.add(label("输入已加入的群号，不会创建群或改变成员资格", 12, MUTED));
        form.add(label("群号", 12, MUTED)); form.add(id); form.add(label("本地备注（可选）", 12, MUTED)); form.add(alias);
        if (JOptionPane.showConfirmDialog(this, form, "打开群会话", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return;
        try {
            long value = Long.parseLong(id.getText().strip());
            if (demo && value != 1 && value != 2) throw new IllegalArgumentException("演示群号为 1 或 2");
            var conversation = store.open(value, alias.getText()); refreshGroups(); groups.setSelectedValue(conversation, true);
        } catch (IllegalArgumentException | IllegalStateException failure) {
            notice.setText(failure instanceof NumberFormatException ? "请输入有效的正整数群号" : failure.getMessage());
        }
    }
    private void refreshGroups() {
        var keep = selected;
        // Do not rebuild for each echo: selection changes must not reset drafts or read state.
        for (var conversation : store.all()) if (!model.contains(conversation)) model.addElement(conversation);
        if (keep != null) groups.setSelectedValue(keep, true);
        groups.repaint();
    }
    private void select(GroupConversationStore.Conversation next) {
        if (selected == next) return;
        stickerComposer.clearSticker();
        if (selected != null) selected.draft = composer.getText();
        selected = next; composer.setText(next == null ? "" : next.draft);
        title.setText(next == null ? "选择群聊，汇聚想法" : next.title);
        subtitle.setText(next == null ? "左侧打开一个群会话" : "群号 " + next.id + "  ·  " + (demo ? "演示空间" : "成员权限由服务器校验"));
        updateSend(); markRead(); render();
    }
    private void markRead() { if (selected != null && isVisible()) { selected.unread = 0; groups.repaint(); } }
    private void sendMessage() {
        if (!authenticated || selected == null) { notice.setText("请先登录并选择群会话"); return; }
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
    private void updateSend() { send.setEnabled(authenticated && selected != null && !pending.containsKey(selected.id)); }
    private void clearPending() {
        timeouts.values().forEach(Timer::stop); timeouts.clear(); pending.clear(); updateSend();
    }
    private void render() {
        messages.removeAll();
        if (selected == null || selected.messages.isEmpty()) {
            JPanel empty = vertical(SURFACE); empty.setOpaque(false); empty.setBorder(new EmptyBorder(70, 20, 40, 20));
            empty.add(StickerAssets.mascot(0,120)); gap(empty, 24);
            empty.add(label(selected == null ? "让好想法，在群里相遇" : "从第一句话开始", 23, TEXT)); gap(empty, 14);
            empty.add(label("发送后的消息以服务器回显为准", 13, MUTED)); messages.add(empty);
        } else for (GroupMessage message : selected.messages.values()) {
            boolean own = self.equals(message.getSender());
            JPanel row = panel(new BorderLayout(), SURFACE); row.setOpaque(false); row.setBorder(new EmptyBorder(0, 0, 18, 0));
            JPanel body = vertical(SURFACE); body.setOpaque(false);
            String time = DateTimeFormatter.ofPattern("HH:mm").format(Instant.ofEpochMilli(message.getTimestamp()).atZone(ZoneId.systemDefault()));
            body.add(label((own ? "我" : message.getSender()) + "   " + time, 11, MUTED)); gap(body, 7);
            JComponent bubble=MessageContent.view(message.getContent(),own,350);body.add(bubble);
            if (own) { gap(body, 5); body.add(label(demo ? "演示回显" : "服务器回显 · 不代表全员已读", 10, MUTED)); }
            body.setPreferredSize(new Dimension(Math.max(210,bubble.getPreferredSize().width), body.getPreferredSize().height)); row.add(body, own ? BorderLayout.EAST : BorderLayout.WEST);
            row.setMaximumSize(new Dimension(Integer.MAX_VALUE, row.getPreferredSize().height)); messages.add(row);
        }
        messages.add(Box.createVerticalGlue()); messages.revalidate(); messages.repaint();
        SwingUtilities.invokeLater(() -> messageScroll.getVerticalScrollBar().setValue(messageScroll.getVerticalScrollBar().getMaximum()));
    }
    public void onGroupMessage(GroupMessage message) {
        try {
            boolean fresh = store.receive(message, selected == null ? null : selected.id, isVisible(), self);
            if (fresh && self.equals(message.getSender()) && message.getContent().equals(pending.get(message.getGroupId()))) {
                long id = message.getGroupId(); pending.remove(id);
                Timer timeout = timeouts.remove(id); if (timeout != null) timeout.stop();
                var conversation = store.open(id, null);
                if (selected == conversation) {
                    stickerComposer.acknowledge(message.getContent()); conversation.draft = composer.getText();
                } else if (conversation.draft.equals(message.getContent())) conversation.draft = "";
                updateSend();
            }
            refreshGroups();
            if (fresh && selected != null && selected.id == message.getGroupId()) render();
            if (fresh && self.equals(message.getSender())) notice.setText("群 " + message.getGroupId() + " 已收到服务器回显；不代表全体成员已读");
        } catch (IllegalStateException full) { notice.setText(full.getMessage()); }
    }
    public void onConnectionStateChanged(ClientConnectionState state) {
        authenticated = state == ClientConnectionState.AUTHENTICATED; updateSend();
    }
    public void onDisconnected(Throwable cause) { authenticated = false; clearPending(); notice.setText("连接已断开，请回到主窗口退出并重新登录"); }
    public void onError(ResultMessage result) {
        clearPending();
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
        if (!released) { released = true; clearPending(); gateway.removeListener(this); }
        super.dispose();
    }
}
