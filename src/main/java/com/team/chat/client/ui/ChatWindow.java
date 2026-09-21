package com.team.chat.client.ui;

import com.team.chat.client.network.*;
import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import java.awt.*;
import java.awt.event.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.List;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import static com.team.chat.client.ui.ChatTheme.*;

/** One UI for the real and mock gateways; all changes occur on EDT. */
public final class ChatWindow extends JFrame implements ClientEventListener {
    static { install(); }
    private final CardLayout cards = new CardLayout();
    private final JPanel root = panel(cards, BACKGROUND);
    private final JComboBox<String> mode = new JComboBox<>(new String[]{"演示模式 · 无需服务器", "真实连接 · 局域网服务器"});
    private final JTextField account = input("visitor"), host = input("127.0.0.1"), port = input("5050"), nickname = input("");
    private final JPasswordField password = new JPasswordField("demo");
    private final JLabel loginNotice = label("演示模式不会创建真实账号或保存消息", 12, MUTED);
    private final JLabel status = label("尚未连接", 12, MUTED), conversationTitle = label("选择一位伙伴，开始聊天", 20, TEXT);
    private final JLabel conversationSubtitle = label("让每一次交流，都轻松一点。", 12, MUTED);
    private final JLabel modeBadge = label("演示空间", 12, MUTED), countLabel = label("在线伙伴", 13, MUTED);
    private final JLabel notice = label(" ", 12, MUTED);
    private final JButton login = button("进入演示空间  →", true), register = button("创建账号", false), connect = button("自动发现", false);
    private final JButton send = button("发送消息  ↗", true);
    private final JTextArea composer = new JTextArea(3, 20);
    private final JTextField search = input("");
    private final DefaultListModel<UserSummary> people = new DefaultListModel<>();
    private final JList<UserSummary> userList = new JList<>(people);
    private final JPanel messages = vertical(BACKGROUND);
    private final JScrollPane messageScroll = scroll(messages);
    private final Map<String, LinkedHashMap<String, PrivateMessage>> history = new HashMap<>();
    private final Map<String, Integer> unread = new HashMap<>();
    private final Map<String, String> drafts = new HashMap<>();
    private List<UserSummary> online = List.of();
    private ChatGateway gateway;
    private GroupChatWindow groupWindow;
    private HistoryWindow historyWindow;
    private FileTransferWindow fileWindow;
    private ClientConnectionState connectionState = ClientConnectionState.DISCONNECTED;
    private String currentUser, selected;
    private Runnable afterConnect;
    private boolean demo, authBusy, sendBusy;

    public ChatWindow(boolean startReal) {
        super("紫笺 · 局域网聊天");
        decorate(password);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        setMinimumSize(new Dimension(980, 680)); setSize(1160, 790); setLocationRelativeTo(null);
        root.add(buildLogin(), "login"); root.add(buildWorkspace(), "main"); setContentPane(root);
        mode.setSelectedIndex(startReal ? 1 : 0);
        mode.addActionListener(e -> chooseGateway()); chooseGateway();
        login.addActionListener(e -> submitAuth(false)); register.addActionListener(e -> showRegistration());
        connect.addActionListener(e -> { if (connectionState == ClientConnectionState.DISCONNECTED) gateway.discoverAndConnect(); });
        addWindowListener(new WindowAdapter() { public void windowClosing(WindowEvent e) { releaseGateway(); dispose(); } });
    }
    private JPanel buildLogin() {
        JPanel p = panel(new GridLayout(1, 2), SURFACE);
        JPanel art = new JPanel() {
            @Override protected void paintComponent(Graphics graphics) {
                super.paintComponent(graphics);
                Graphics2D g = (Graphics2D) graphics.create(); g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setPaint(new GradientPaint(0, 0, new Color(0xE5DCF9), getWidth(), getHeight(), new Color(0xF6F1FD)));
                g.fillRect(0, 0, getWidth(), getHeight());
                g.setColor(new Color(255,255,255,95)); g.fillOval(-140, 220, 450,450); g.fillOval(210,-160,460,460);
                int x = 54, y = getHeight()/2;
                g.setColor(new Color(0x796294)); g.setFont(font(Font.BOLD, 20)); g.drawString("紫笺  /  ZIJIAN", x, 78);
                g.setFont(font(Font.BOLD, 38)); g.setColor(TEXT); g.drawString("让对话", x, y-105); g.drawString("在此刻发生。", x, y-47);
                g.setFont(font(Font.PLAIN, 15)); g.setColor(new Color(0x746681));
                g.drawString("同一片网络，连接每一个想法。", x, y+3);
                g.setColor(new Color(255,255,255,210)); g.fillRoundRect(x, y+55, 330,110,24,24);
                g.setColor(PURPLE); g.fillRoundRect(x+22,y+79,38,38,14,14);
                g.setFont(font(Font.BOLD,15)); g.setColor(TEXT); g.drawString("轻松连接 · 自在交流",x+78,y+95);
                g.setFont(font(Font.PLAIN,12)); g.setColor(MUTED); g.drawString("在线伙伴、即时私聊，都在这里。",x+78,y+122);
                g.setFont(font(Font.PLAIN,12)); g.drawString("LOCAL NETWORK  /  A LITTLE CLOSER",x,getHeight()-48); g.dispose();
            }
        };
        p.add(art);
        JPanel form = vertical(SURFACE); form.setBorder(new EmptyBorder(64, 52, 40, 52));
        form.add(label("欢迎来到紫笺", 27, TEXT)); gap(form,8); form.add(label("选择一个空间，开始今天的对话",13,MUTED)); gap(form,28);
        mode.setMaximumSize(new Dimension(Integer.MAX_VALUE,40)); mode.setAlignmentX(0); form.add(mode); gap(form,22);
        field(form,"账号",account); field(form,"密码",password);
        JPanel address = panel(new BorderLayout(10,0),SURFACE); address.add(host); port.setPreferredSize(new Dimension(85,46)); address.add(port,BorderLayout.EAST);
        address.setMaximumSize(new Dimension(Integer.MAX_VALUE,46)); address.setAlignmentX(0);
        form.add(label("服务器地址 / 端口",12,MUTED)); gap(form,7); form.add(address); gap(form,20);
        login.setAlignmentX(0); login.setMaximumSize(new Dimension(Integer.MAX_VALUE,46)); form.add(login); gap(form,12);
        JPanel actions = panel(new GridLayout(1,2,10,0),SURFACE); actions.add(register); actions.add(connect); actions.setMaximumSize(new Dimension(Integer.MAX_VALUE,42)); actions.setAlignmentX(0); form.add(actions);
        gap(form,16); loginNotice.setAlignmentX(0); form.add(loginNotice); p.add(form); return p;
    }
    private void field(JPanel form,String text,JTextField field) {
        form.add(label(text,12,MUTED)); gap(form,7); field.setMaximumSize(new Dimension(Integer.MAX_VALUE,46)); field.setAlignmentX(0); form.add(field); gap(form,17);
    }
    private JPanel buildWorkspace() {
        JPanel p=panel(new BorderLayout(),BACKGROUND);
        JPanel left=panel(new BorderLayout(),SURFACE); left.setPreferredSize(new Dimension(325,0));
        JPanel rail=vertical(RAIL); rail.setBorder(new EmptyBorder(25,12,24,12)); rail.setPreferredSize(new Dimension(70,0));
        rail.add(new Avatar("笺",44,PALE)); gap(rail,36); rail.add(label("聊",25,Color.WHITE)); gap(rail,8); rail.add(label("天",11,new Color(0xD3C8E5))); rail.add(Box.createVerticalGlue());
        JButton exit=button("退出",false); exit.setMargin(new Insets(2,2,2,2)); exit.setBorder(new EmptyBorder(9,2,9,2)); exit.addActionListener(e->signOut()); rail.add(exit); left.add(rail,BorderLayout.WEST);
        JPanel roster=panel(new BorderLayout(),SURFACE); roster.setBorder(new EmptyBorder(28,20,18,20));
        JPanel title=vertical(SURFACE); title.add(label("消息",25,TEXT)); gap(title,8); title.add(modeBadge); gap(title,22);
        search.setToolTipText("搜索昵称或账号"); search.putClientProperty("JTextField.placeholderText","搜索伙伴");
        title.add(label("搜索伙伴",11,MUTED)); gap(title,6); title.add(search); gap(title,24); title.add(countLabel); gap(title,12); roster.add(title,BorderLayout.NORTH);
        userList.setBackground(SURFACE); userList.setFixedCellHeight(78); userList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION); userList.setCellRenderer(new UserRenderer());
        userList.addListSelectionListener(e->{if(!e.getValueIsAdjusting()&&userList.getSelectedValue()!=null)select(userList.getSelectedValue().username());});
        roster.add(scroll(userList)); JPanel foot=vertical(SURFACE); foot.add(status); gap(foot,10); foot.add(label("只在当前会话保留聊天记录",10,MUTED)); roster.add(foot,BorderLayout.SOUTH); left.add(roster); p.add(left,BorderLayout.WEST);
        search.getDocument().addDocumentListener(new DocumentListener(){public void insertUpdate(DocumentEvent e){filterUsers();}public void removeUpdate(DocumentEvent e){filterUsers();}public void changedUpdate(DocumentEvent e){filterUsers();}});
        JPanel chat=panel(new BorderLayout(),BACKGROUND);
        JPanel top=panel(new BorderLayout(),SURFACE); top.setBorder(new EmptyBorder(24,30,20,30));
        JPanel heading=vertical(SURFACE); heading.add(conversationTitle); gap(heading,6); heading.add(conversationSubtitle); top.add(heading);
        JButton info=button("使用说明",false); info.addActionListener(e->JOptionPane.showMessageDialog(this,"演示模式：模拟账号与消息，不连接服务器。\n真实连接：请使用同一整合版本的服务器。\n私聊或群聊中点击查看历史，可继续加载更早记录。\n历史记录不代表已读。真实模式可点击文件传输，双方完成确认后才表示成功。\nEnter 发送，Shift+Enter 换行。\n真实模式的已提交不代表对端已收到。","关于紫笺",JOptionPane.INFORMATION_MESSAGE)); top.add(info,BorderLayout.EAST); chat.add(top,BorderLayout.NORTH);
        JPanel headerActions=panel(new FlowLayout(FlowLayout.RIGHT,8,0),SURFACE);
        JButton groupButton=button("群聊空间",false);
        groupButton.addActionListener(e->{if(groupWindow!=null){groupWindow.setVisible(true);groupWindow.toFront();}});
        JButton historyButton=button("查看历史",false);
        historyButton.addActionListener(e->{
            if(connectionState!=ClientConnectionState.AUTHENTICATED){tell("请先重新登录",true);return;}
            String peer=JOptionPane.showInputDialog(this,"联系人账号（也可查询离线联系人）",selected==null?"":selected);
            if(peer==null||peer.isBlank())return;
            if(historyWindow!=null)historyWindow.dispose();
            historyWindow=new HistoryWindow(this,gateway,currentUser,MessageType.PRIVATE_CHAT,peer.strip(),0,demo);
            historyWindow.showHistory();
        });
        JButton fileButton=button("文件传输",false);
        fileButton.addActionListener(e->{if(fileWindow!=null)fileWindow.showFor(selected);});
        headerActions.add(historyButton);headerActions.add(groupButton);headerActions.add(fileButton);headerActions.add(info);top.add(headerActions,BorderLayout.EAST);
        messages.setBorder(new EmptyBorder(26,30,20,30)); chat.add(messageScroll);
        JPanel bottom=panel(new BorderLayout(0,10),SURFACE); bottom.setBorder(new EmptyBorder(16,26,18,26));
        bottom.add(notice,BorderLayout.NORTH);
        composer.setFont(font(Font.PLAIN,15)); composer.setLineWrap(true); composer.setWrapStyleWord(true); composer.setForeground(TEXT); composer.setBorder(new EmptyBorder(8,6,8,6));
        bottom.add(scroll(composer)); JPanel tools=panel(new BorderLayout(),SURFACE); tools.add(label("Enter 发送  ·  Shift + Enter 换行",11,MUTED),BorderLayout.WEST);
        JPanel buttons=panel(new FlowLayout(FlowLayout.RIGHT,8,0),SURFACE);
        JButton drop=button("模拟断线",false); drop.addActionListener(e->{if(gateway instanceof MockChatGateway m)m.simulateDisconnect();else tell("真实模式请通过关闭服务端测试断线",false);}); buttons.add(drop); buttons.add(send); tools.add(buttons,BorderLayout.EAST); bottom.add(tools,BorderLayout.SOUTH); chat.add(bottom,BorderLayout.SOUTH); p.add(chat);
        send.addActionListener(e->send()); composer.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER,0),"send"); composer.getActionMap().put("send",new AbstractAction(){public void actionPerformed(ActionEvent e){send();}});
        composer.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER,InputEvent.SHIFT_DOWN_MASK),"insert-break");
        renderMessages(); return p;
    }
    private void chooseGateway() {
        releaseGateway(); demo=mode.getSelectedIndex()==0; gateway=demo?new MockChatGateway():new ChatClient(); gateway.addListener(this);
        connectionState=ClientConnectionState.DISCONNECTED; afterConnect=null; authBusy=false;
        host.setEnabled(!demo); port.setEnabled(!demo); connect.setEnabled(!demo);
        login.setText(demo?"进入演示空间  →":"连接并登录  →"); login.setEnabled(true); register.setEnabled(true);
        loginNotice.setText(demo?"演示账号任意；密码 wrong 可测试失败":"填写服务器地址；也可以先尝试自动发现");
        modeBadge.setText(demo?"演示空间 · 所有消息均为模拟":"真实连接 · 局域网");
        if (!demo) {account.setText("");password.setText("");} else {account.setText("visitor");password.setText("demo");}
    }
    private void releaseGateway() {
        if(fileWindow!=null){fileWindow.dispose();fileWindow=null;}
        if(historyWindow!=null){historyWindow.dispose();historyWindow=null;}
        if(groupWindow!=null){groupWindow.dispose();groupWindow=null;}
        if(gateway!=null){gateway.removeListener(this);try{gateway.logout();gateway.close();}catch(Exception ignored){} gateway=null;}
    }
    private void submitAuth(boolean registration) {
        if(authBusy)return;
        String user=account.getText().strip(); char[] chars=password.getPassword();String pass=new String(chars);Arrays.fill(chars,'\0');
        if(user.isBlank()||pass.isBlank()||(registration&&nickname.getText().isBlank())){loginNotice.setText("请填写完整的账号信息");return;}
        int parsed;
        try{parsed=Integer.parseInt(port.getText());if(parsed<1||parsed>65535)throw new NumberFormatException();}catch(NumberFormatException ex){loginNotice.setText("端口必须为 1–65535");return;}
        if(!demo&&host.getText().isBlank()){loginNotice.setText("请输入服务器地址");return;}
        authBusy=true;login.setEnabled(false);register.setEnabled(false);mode.setEnabled(false); currentUser=user;
        Runnable task=()->{if(registration)gateway.register(user,pass,nickname.getText().strip());else gateway.login(user,pass);};
        if(connectionState==ClientConnectionState.CONNECTED)task.run();
        else {afterConnect=task;if(connectionState==ClientConnectionState.DISCONNECTED)gateway.connect(host.getText(),parsed);}
        loginNotice.setText(registration?"正在提交注册…":"正在连接并验证账号…");
    }
    private void showRegistration(){
        if(authBusy)return;
        JPanel form=vertical(SURFACE);form.setBorder(new EmptyBorder(10,10,10,10));form.add(label("使用登录页填写的账号和密码",13,MUTED));gap(form,12);field(form,"昵称",nickname);
        if(JOptionPane.showConfirmDialog(this,form,"创建账号",JOptionPane.OK_CANCEL_OPTION,JOptionPane.PLAIN_MESSAGE)==JOptionPane.OK_OPTION)submitAuth(true);
    }
    private void finishAuth(){authBusy=false;afterConnect=null;login.setEnabled(true);register.setEnabled(true);mode.setEnabled(true);}
    private void signOut(){releaseGateway();history.clear();drafts.clear();unread.clear();online=List.of();people.clear();selected=null;currentUser=null;composer.setText("");chooseGateway();cards.show(root,"login");}
    private void send(){
        if(sendBusy||selected==null||connectionState!=ClientConnectionState.AUTHENTICATED){tell("请先登录并选择在线伙伴",true);return;}
        String text=composer.getText();if(text.isBlank()||text.length()>4000){tell("消息需为 1–4000 个字符",true);return;}
        sendBusy=true;send.setEnabled(false);gateway.sendPrivate(selected,text);
    }
    private void tell(String text,boolean problem){notice.setText(text);notice.setForeground(problem?new Color(0xA75267):MUTED);}
    public void onConnectionStateChanged(ClientConnectionState next){
        host.setEnabled(!demo&&next==ClientConnectionState.DISCONNECTED);port.setEnabled(!demo&&next==ClientConnectionState.DISCONNECTED);connect.setEnabled(!demo&&next==ClientConnectionState.DISCONNECTED);
        connectionState=next;status.setText(switch(next){case DISCOVERING->"正在寻找服务器…";case CONNECTING->"正在连接…";case CONNECTED->"已连接 · 等待登录";case AUTHENTICATED->demo?"演示连接中":"已连接服务器";case DISCONNECTED->"连接已断开";});
        loginNotice.setText(status.getText());
        if(next==ClientConnectionState.CONNECTED&&afterConnect!=null){Runnable r=afterConnect;afterConnect=null;r.run();}
        if(next==ClientConnectionState.DISCONNECTED){finishAuth();sendBusy=false;send.setEnabled(false);}
    }
    public void onRegisterResult(ResultMessage result){finishAuth();loginNotice.setText(result.isSuccess()?"注册成功，请点击登录进入空间":result.getMessage());}
    public void onLoginResult(ResultMessage result){finishAuth();if(!result.isSuccess()){loginNotice.setText(result.getMessage());return;}password.setText("");groupWindow=new GroupChatWindow(this,gateway,currentUser,demo);fileWindow=new FileTransferWindow(this,gateway,demo);cards.show(root,"main");tell(demo?"演示模式：账号、伙伴与回复均为模拟数据":"已登录。发送成功仅代表请求已提交，送达状态等待服务端确认。",false);}
    public void onOnlineUsersChanged(List<UserSummary> users){online=List.copyOf(users);filterUsers();if(selected==null&&!people.isEmpty())userList.setSelectedIndex(0);refreshHeading();}
    private void filterUsers(){
        String term=search.getText().strip().toLowerCase(Locale.ROOT);String keep=selected;people.clear();
        for(var u:online)if(!u.username().equals(currentUser)&&(u.nickname()+u.username()).toLowerCase(Locale.ROOT).contains(term))people.addElement(u);
        countLabel.setText("在线伙伴  "+online.stream().filter(u->!u.username().equals(currentUser)).count());
        for(int i=0;i<people.size();i++)if(people.get(i).username().equals(keep)){userList.setSelectedIndex(i);break;}
    }
    private void select(String user){if(selected!=null)drafts.put(selected,composer.getText());selected=user;unread.remove(user);composer.setText(drafts.getOrDefault(user,""));refreshHeading();renderMessages();userList.repaint();}
    private String name(String user){return online.stream().filter(u->u.username().equals(user)).map(UserSummary::nickname).findFirst().orElse(user);}
    private void refreshHeading(){boolean available=selected!=null&&online.stream().anyMatch(u->u.username().equals(selected));send.setEnabled(available&&!sendBusy&&connectionState==ClientConnectionState.AUTHENTICATED);conversationTitle.setText(selected==null?"选择一位伙伴，开始聊天":name(selected));conversationSubtitle.setText(selected==null?"让每一次交流，都轻松一点。":(available?"在线 · ":"离线 · ")+selected+"  /  私人对话");}
    public void onPrivateMessageSent(PrivateMessage message){sendBusy=false;if(message.getReceiver().equals(selected)&&composer.getText().equals(message.getContent())){composer.setText("");drafts.remove(selected);}saveMessage(message);refreshHeading();}
    public void onPrivateMessage(PrivateMessage message){saveMessage(message);}
    private void saveMessage(PrivateMessage message){
        boolean outgoing=message.getSender().equals(currentUser);String peer=outgoing?message.getReceiver():message.getSender();
        var conversation=history.computeIfAbsent(peer,k->new LinkedHashMap<>());boolean fresh=!conversation.containsKey(message.getMessageId());
        PrivateMessage previous=conversation.get(message.getMessageId());
        if(previous==null||!"DELIVERED".equals(previous.getDeliveryStatus())||!"PENDING".equals(message.getDeliveryStatus()))conversation.put(message.getMessageId(),message);
        if(conversation.size()>500)conversation.remove(conversation.keySet().iterator().next());
        if(!outgoing&&fresh&&!peer.equals(selected))unread.merge(peer,1,Integer::sum);
        if(peer.equals(selected))renderMessages();userList.repaint();
    }
    private void renderMessages(){
        messages.removeAll();
        var conversation=history.get(selected);
        if(conversation==null||conversation.isEmpty()){
            JPanel empty=vertical(BACKGROUND);empty.setBorder(new EmptyBorder(70,35,70,20));empty.add(new Avatar("笺",66,PALE));gap(empty,22);
            empty.add(label(selected==null?"每一段对话，都值得期待":"和 "+name(selected)+" 打个招呼吧",22,TEXT));gap(empty,12);empty.add(label("从一句「你好」开始，让想法在这里相遇。",13,MUTED));gap(empty,22);
            if(selected!=null){JButton hello=button("你好，很高兴在这里见到你。",false);hello.addActionListener(e->{composer.setText("你好，很高兴在这里见到你。");composer.requestFocusInWindow();});empty.add(hello);}messages.add(empty);
        }else{
            JLabel day=label("今天的对话",11,MUTED);day.setAlignmentX(.5f);messages.add(day);gap(messages,20);
            for(var m:conversation.values()){
                boolean own=m.getSender().equals(currentUser);JPanel row=panel(new BorderLayout(12,0),BACKGROUND);row.setBorder(new EmptyBorder(0,0,18,0));
                JPanel body=vertical(BACKGROUND);JLabel meta=label((own?"我":name(m.getSender()))+"   "+DateTimeFormatter.ofPattern("HH:mm").format(Instant.ofEpochMilli(m.getTimestamp()).atZone(ZoneId.systemDefault())),11,MUTED);meta.setAlignmentX(0);body.add(meta);gap(body,7);
                JTextArea bubble=new JTextArea(m.getContent()){
                    @Override protected void paintComponent(Graphics graphics){Graphics2D g=(Graphics2D)graphics.create();g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);g.setColor(getBackground());g.fillRoundRect(0,0,getWidth(),getHeight(),18,18);g.dispose();super.paintComponent(graphics);}
                };bubble.setOpaque(false);bubble.setAlignmentX(0);bubble.setEditable(false);bubble.setLineWrap(true);bubble.setWrapStyleWord(true);bubble.setFont(font(Font.PLAIN,15));bubble.setForeground(TEXT);bubble.setBackground(own?PALE:SURFACE);bubble.setBorder(new EmptyBorder(14,17,14,17));
                bubble.setSize(new Dimension(390,Integer.MAX_VALUE));Dimension measured=bubble.getPreferredSize();bubble.setPreferredSize(new Dimension(390,Math.max(48,measured.height)));bubble.setMaximumSize(new Dimension(420,Math.max(48,measured.height)));body.add(bubble);
                if(own){gap(body,5);body.add(label(demo?"演示消息":("DELIVERED".equals(m.getDeliveryStatus())?"服务端标记已送达":"已提交 · 送达待确认"),10,MUTED));}
                body.setPreferredSize(new Dimension(410,body.getPreferredSize().height));row.add(body,own?BorderLayout.EAST:BorderLayout.WEST);row.setMaximumSize(new Dimension(Integer.MAX_VALUE,row.getPreferredSize().height));messages.add(row);
            }
        }
        messages.add(Box.createVerticalGlue());messages.revalidate();messages.repaint();SwingUtilities.invokeLater(()->messageScroll.getVerticalScrollBar().setValue(messageScroll.getVerticalScrollBar().getMaximum()));
    }
    public void onGroupMessage(GroupMessage message){
        if(groupWindow==null)return;
        // A group event may have been queued before the login callback installed the child listener.
        // Forward through the persistent listener too; messageId deduplication prevents double display.
        groupWindow.onGroupMessage(message);
        if(!groupWindow.isVisible())tell("群 "+message.getGroupId()+" 有新消息，点击右上方群聊空间查看",false);
    }
    public void onFileTransferUpdated(com.team.chat.client.file.FileTransferUpdate update){if(fileWindow!=null)fileWindow.update(update);}
    public void onFileRequest(FileMessage message){if(fileWindow!=null)fileWindow.showFor(null);tell("收到文件邀请，请在文件传输窗口选择接受或拒绝",false);}
    public void onFileProgress(String id,long done,long total){ }
    public void onError(ResultMessage error){finishAuth();sendBusy=false;refreshHeading();String text=error.getCode()==ErrorCode.UNSUPPORTED_MESSAGE?"服务器尚未接入此功能；可切换演示模式体验界面":error.getMessage();loginNotice.setText(text);tell(text,true);}
    public void onDisconnected(Throwable cause){finishAuth();sendBusy=false;online=List.of();filterUsers();refreshHeading();String text=cause==null?"连接已结束":"连接中断或失败，请检查服务端。退出后可重新连接。";loginNotice.setText(text);tell(text,true);}
    private final class UserRenderer implements ListCellRenderer<UserSummary>{
        public Component getListCellRendererComponent(JList<? extends UserSummary> list,UserSummary u,int index,boolean chosen,boolean focus){
            JPanel row=panel(new BorderLayout(12,0),chosen?PALE:SURFACE);row.setBorder(new EmptyBorder(14,10,14,8));row.add(new Avatar(u.nickname().isEmpty()?"友":u.nickname().substring(0,1),42,new Color(0xE5DDF5)),BorderLayout.WEST);
            JPanel labels=vertical(row.getBackground());labels.add(label(u.nickname(),14,TEXT));gap(labels,4);int n=unread.getOrDefault(u.username(),0);labels.add(label(n>0?n+" 条未读消息":("BUSY".equals(u.status())?"忙碌 · 稍后回复":"在线 · 可以聊聊"),11,MUTED));row.add(labels);return row;
        }
    }
}
