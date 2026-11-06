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
    private final JLabel characterCount = label("0 / 4000", 11, MUTED), profileName = label("我的空间", 13, TEXT);
    private final JButton login = button("进入演示空间  →", true), register = button("创建账号", false), connect = button("自动发现", false);
    private final JButton send = ReferenceControls.button("send", "发送");
    private final JButton groupEntry=button("群聊",false);
    private boolean groupUnread;
    private final JTextArea composer = ReferenceControls.composer();
    private final StickerComposer stickerComposer = new StickerComposer(composer);
    private final JTextField search = ReferenceControls.searchField();
    private final DefaultListModel<UserSummary> people = new DefaultListModel<>();
    private final JList<UserSummary> userList = new JList<>(people);
    private final JLabel conversationAvatar = new JLabel();
    private double workspaceScale=1;
    private final JPanel messages = paperColumn();
    private final JScrollPane messageScroll = scroll(messages);
    private final Map<String, LinkedHashMap<String, PrivateMessage>> history = new HashMap<>();
    private DeliveryReceiver deliveryReceiver;
    private final DeliveryInbox deliveryInbox=new DeliveryInbox();
    private final DeliveryReceiptState deliveryReceipts=new DeliveryReceiptState();
    private final Set<String> serverSaved=new HashSet<>();
    private final Map<String,UserSummary> knownContacts=new LinkedHashMap<>();
    private record ContactLoad(ContactRequestMessage request,boolean open){}
    private final Map<String,ContactLoad> contactLoads=new HashMap<>();
    private final Set<String> restoredMessages=new HashSet<>(),historyLoaded=new HashSet<>();
    private final Set<String> profilesLoaded=new HashSet<>();
    private final Map<String, Integer> unread = new HashMap<>();
    private final ConversationReadState conversationRead=new ConversationReadState();
    private final Map<String, String> drafts = new HashMap<>();
    private List<UserSummary> online = List.of();
    private ChatGateway gateway;
    private GroupChatWindow groupWindow;
    private HistoryWindow historyWindow;
    private FileTransferWindow fileWindow;
    private com.team.chat.client.file.ClientAttachments attachments;
    private ClientConnectionState connectionState = ClientConnectionState.DISCONNECTED;
    private String currentUser, selected;
    private Runnable afterConnect;
    private boolean demo, authBusy, sendBusy;

    public ChatWindow(boolean startReal) {
        super("见信 · 局域网聊天");
        decorate(password);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        setMinimumSize(new Dimension(1040, 728));
        Rectangle usable=GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        double initialScale=Math.min(1,Math.min((usable.width-70)/1536.,(usable.height-75)/1024.));
        setSize((int)(1536*initialScale)+16,(int)(1024*initialScale)+39);setLocationRelativeTo(null);
        root.add(buildLogin(), "login"); root.add(buildWorkspace(), "main"); setContentPane(root);
        mode.setSelectedIndex(startReal ? 1 : 0);
        mode.addActionListener(e -> chooseGateway()); chooseGateway();
        login.addActionListener(e -> submitAuth(false)); register.addActionListener(e -> showRegistration());
        connect.addActionListener(e -> { if (connectionState == ClientConnectionState.DISCONNECTED) gateway.discoverAndConnect(); });
        addWindowListener(new WindowAdapter() { public void windowClosing(WindowEvent e) { releaseGateway(); dispose(); } });
        addWindowFocusListener(new WindowAdapter(){public void windowGainedFocus(WindowEvent e){
            if(!demo&&selected!=null&&connectionState==ClientConnectionState.AUTHENTICATED)requestContacts(selected,false);
        }});
    }
    private JPanel buildLogin() {
        JPanel p = PostalArt.scene(new GridLayout(1,2,22,0),false);
        p.setBorder(new EmptyBorder(44,34,32,34));
        p.add(new WelcomeArtwork());
        JPanel holder = clear(new GridBagLayout());
        JPanel form = PostalArt.sheet(null,false);form.setLayout(new BoxLayout(form,BoxLayout.Y_AXIS)); form.setBorder(new EmptyBorder(18,36,18,36));
        form.setPreferredSize(new Dimension(490, 602));
        form.add(badge("欢迎来到见信")); gap(form, 10);
        form.add(label("见信，见到你", 29, TEXT)); gap(form, 10);
        form.add(label("在这里，与伙伴保持连接。", 14, MUTED)); gap(form, 10);
        form.add(label("连接方式", 12, MUTED)); gap(form, 8);
        mode.setMaximumSize(new Dimension(Integer.MAX_VALUE,42)); mode.setAlignmentX(0);
        mode.setFont(font(Font.PLAIN,13)); mode.setBorder(new RoundBorder(LINE,12,4,8)); form.add(mode); gap(form,14);
        field(form,"账号",account); field(form,"密码",password);
        JPanel address = clear(new BorderLayout(10,0)); address.add(host);
        port.setPreferredSize(new Dimension(84,46)); address.add(port,BorderLayout.EAST);
        address.setMaximumSize(new Dimension(Integer.MAX_VALUE,46)); address.setAlignmentX(0);
        form.add(label("服务器地址 / 端口",12,MUTED)); gap(form,7); form.add(address); gap(form,14);
        login.setAlignmentX(0); login.setMaximumSize(new Dimension(Integer.MAX_VALUE,48)); form.add(login); gap(form,12);
        JPanel actions = clear(new GridLayout(1,2,10,0)); actions.add(register); actions.add(connect);
        actions.setMaximumSize(new Dimension(Integer.MAX_VALUE,42)); actions.setAlignmentX(0); form.add(actions);
        gap(form,14); loginNotice.setAlignmentX(0); form.add(loginNotice);
        GridBagConstraints formConstraints=new GridBagConstraints();
        formConstraints.weightx=1;formConstraints.fill=GridBagConstraints.HORIZONTAL;
        holder.add(form,formConstraints); p.add(holder); return p;
    }
    private void field(JPanel form,String text,JTextField field) {
        form.add(label(text,12,MUTED)); gap(form,7); field.setMaximumSize(new Dimension(Integer.MAX_VALUE,46)); field.setAlignmentX(0); form.add(field); gap(form,17);
    }

    private int px(double design){return Math.max(1,(int)Math.round(design*workspaceScale));}
    private int portrait(String user){
        if("zhangsan".equals(user))return 0;if("lisi".equals(user))return 1;
        if("wangwu".equals(user))return 2;if("zhigeng".equals(user)||Objects.equals(user,currentUser))return 3;
        return user==null?0:Math.floorMod(user.hashCode(),4);
    }
    private JPanel buildWorkspace() {
        ReferenceSkin.Canvas canvas=new ReferenceSkin.Canvas();
        search.setOpaque(false);search.setForeground(new Color(0xF1EAF1));search.setCaretColor(Color.WHITE);
        search.setBorder(BorderFactory.createEmptyBorder());search.setToolTipText("按昵称或账号筛选；输入完整账号后按 Enter 发起私聊");
        search.getAccessibleContext().setAccessibleName("搜索联系人");
        canvas.place(search,126,187,260,43);
        JLabel searchIcon=new JLabel();
        searchIcon.setLabelFor(search);
        canvas.place(searchIcon,77,191,37,37);
        userList.setOpaque(false);userList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        userList.setCellRenderer(new UserRenderer());
        userList.addListSelectionListener(e->{if(!e.getValueIsAdjusting()&&userList.getSelectedValue()!=null)select(userList.getSelectedValue().username());});
        userList.addMouseListener(new MouseAdapter(){public void mouseClicked(MouseEvent e){
            int index=userList.locationToIndex(e.getPoint());
            if(index>=0&&userList.getCellBounds(index,index).contains(e.getPoint())){
                String peer=people.get(index).username();
                if(!demo&&Objects.equals(peer,selected))requestContacts(peer,false);
            }
        }});
        JScrollPane roster=scroll(userList);roster.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        // Leave a few design pixels for per-row rounding at fractional desktop scales.
        canvas.place(roster,48,247,368,468);
        search.getDocument().addDocumentListener(new DocumentListener(){public void insertUpdate(DocumentEvent e){filterUsers();}public void removeUpdate(DocumentEvent e){filterUsers();}public void changedUpdate(DocumentEvent e){filterUsers();}});
        search.addActionListener(e->openPrivateChat(search.getText()));
        canvas.place(conversationAvatar,473,101,94,94);
        canvas.place(conversationTitle,590,106,440,48);
        canvas.place(conversationSubtitle,592,152,430,32);
        groupEntry.setHorizontalTextPosition(SwingConstants.LEFT);groupEntry.setToolTipText("打开群聊列表；圆点表示有群未读消息");
        groupEntry.addActionListener(e->{if(groupWindow!=null)groupWindow.showWorkspace();});
        canvas.place(groupEntry,1070,121,170,54);
        conversationTitle.setForeground(new Color(0x202E64));
        JButton toolbox=ReferenceControls.button("toolbox","工具箱");
        toolbox.setToolTipText("按账号发起私聊、历史记录与账号");
        toolbox.addActionListener(e->{
            JPopupMenu menu=new JPopupMenu();
            JMenuItem identity=new JMenuItem((demo?"演示模式 · ":"已登录 · ")+currentUser);identity.setEnabled(false);menu.add(identity);menu.addSeparator();
            JMenuItem privateChat=new JMenuItem("按账号发起私聊");privateChat.addActionListener(a->promptPrivateChat());menu.add(privateChat);
            JMenuItem h=new JMenuItem("查看更早记录（分页）");h.addActionListener(a->openHistory());menu.add(h);
            menu.addSeparator();
            JMenuItem help=new JMenuItem("使用帮助");help.addActionListener(a->showHelp());menu.add(help);
            if(demo){JMenuItem d=new JMenuItem("模拟断线");d.addActionListener(a->{if(gateway instanceof MockChatGateway m)m.simulateDisconnect();});menu.add(d);}
            JMenuItem exit=new JMenuItem("退出登录");exit.addActionListener(a->signOut());menu.add(exit);
            menu.show(toolbox,0,toolbox.getHeight()+6);
        });
        canvas.place(toolbox,1266,121,146,54);
        messageScroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        canvas.place(messageScroll,472,234,996,579);
        composer.setFont(new Font("SimSun",Font.PLAIN,26));composer.setLineWrap(true);composer.setWrapStyleWord(true);
        composer.setForeground(new Color(0x202E64));composer.setCaretColor(new Color(0x202E64));composer.setOpaque(false);
        composer.getAccessibleContext().setAccessibleName("消息输入框");composer.setToolTipText("Enter 发送 · Shift + Enter 换行");
        canvas.place(stickerComposer,579,862,578,61);
        JButton emoji=ReferenceControls.button("stickers","");emoji.getAccessibleContext().setAccessibleName("选择表情");
        emoji.setToolTipText("选择表情");emoji.addActionListener(e->stickerComposer.showPicker(emoji));canvas.place(emoji,1168,866,51,53);
        JButton attach=ReferenceControls.button("attach","");attach.getAccessibleContext().setAccessibleName("发送文件");
        attach.setToolTipText("发送附件，对方可稍后下载");attach.addActionListener(e->{if(selected==null)tell("请先选择联系人",true);
            else AttachmentCards.chooseUpload(this,attachments,new AttachmentTarget(MessageType.PRIVATE_CHAT,selected,0));});canvas.place(attach,498,866,51,53);
        send.setForeground(new Color(0xFFF6EA));send.setHorizontalAlignment(SwingConstants.CENTER);
        send.setToolTipText("Enter 发送 · Shift + Enter 换行");canvas.place(send,1300,853,176,78);
        // Thin separators are actual paint, while the editable text and buttons stay independent.
        JComponent separators=new JComponent(){
            protected void paintComponent(Graphics graphics){graphics.setColor(new Color(0xC8A790));graphics.drawLine(0,0,0,getHeight()-1);}
        };
        JComponent separator2=new JComponent(){
            protected void paintComponent(Graphics graphics){graphics.setColor(new Color(0xC8A790));graphics.drawLine(0,0,0,getHeight()-1);}
        };
        canvas.place(separators,559,871,1,43);canvas.place(separator2,1234,871,1,43);
        canvas.place(notice,485,939,976,23);
        composer.getDocument().addDocumentListener(new DocumentListener(){
            private void update(){int n=composer.getText().length();characterCount.setText(n+" / 4000");send.setToolTipText("Enter 发送 · Shift + Enter 换行 · "+n+" / 4000");}
            public void insertUpdate(DocumentEvent e){update();}public void removeUpdate(DocumentEvent e){update();}public void changedUpdate(DocumentEvent e){update();}
        });
        send.addActionListener(e->send());composer.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER,0),"send");
        composer.getActionMap().put("send",new AbstractAction(){public void actionPerformed(ActionEvent e){send();}});
        composer.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER,InputEvent.SHIFT_DOWN_MASK),"insert-break");
        canvas.onScale(scale->{
            workspaceScale=scale;
            search.setFont(new Font("SimSun",Font.PLAIN,px(24)));
            searchIcon.setIcon(ReferenceControls.icon("search",px(36)));
            userList.setFixedCellHeight(px(116));userList.repaint();
            conversationTitle.setFont(new Font("SimSun",Font.BOLD,px(32)));
            conversationSubtitle.setFont(new Font("SimSun",Font.PLAIN,px(25)));
            conversationAvatar.setIcon(ReferenceSkin.avatar(portrait(selected),px(94),false));
            toolbox.setFont(new Font("SimSun",Font.PLAIN,px(25)));toolbox.setIcon(ReferenceControls.icon("toolbox",px(42)));toolbox.setIconTextGap(px(9));
            groupEntry.setFont(new Font("SimSun",Font.PLAIN,px(25)));updateGroupBadge();
            send.setFont(new Font("SimSun",Font.PLAIN,px(29)));send.setIcon(ReferenceControls.icon("send",px(48)));send.setIconTextGap(px(16));
            emoji.setIcon(ReferenceControls.icon("smile",px(41)));attach.setIcon(ReferenceControls.icon("attach",px(41)));
            composer.setFont(new Font("SimSun",Font.PLAIN,px(26)));composer.setBorder(new EmptyBorder(px(10),0,0,0));
            stickerComposer.setCompactScale(scale);
            notice.setFont(font(Font.PLAIN,px(15)));
            messages.setBorder(new EmptyBorder(0,0,0,px(6)));
            SwingUtilities.invokeLater(()->renderMessages(false));
        });
        return canvas;
    }
    private void promptPrivateChat(){
        if(connectionState!=ClientConnectionState.AUTHENTICATED){tell("请先登录",true);return;}
        Object input=JOptionPane.showInputDialog(this,"输入对方已注册的完整账号（在线或离线均可）",
                "按账号发起私聊",JOptionPane.PLAIN_MESSAGE,null,null,search.getText().strip());
        if(input!=null)openPrivateChat(input.toString());
    }
    private void openPrivateChat(String username){
        if(connectionState!=ClientConnectionState.AUTHENTICATED){tell("请先登录",true);return;}
        try{
            String peer=PrivateChatTargets.normalize(username,currentUser);
            if(demo){PrivateChatTargets.open(peer,currentUser,online,knownContacts);showPrivateTarget(peer);}
            else requestContacts(peer,true);
        }catch(IllegalArgumentException invalid){tell(invalid.getMessage(),true);}
    }
    private void showPrivateTarget(String peer){
        search.setText("");filterUsers();userList.setSelectedValue(knownContacts.get(peer),true);select(peer);
        composer.requestFocusInWindow();tell("已打开与 "+name(peer)+" 的对话，离线时也可以留言",false);
    }
    private void requestContacts(String peer,boolean open){
        for(var pending:contactLoads.values())if(!pending.request().isMarkRead()&&Objects.equals(peer,pending.request().getPeer())){
            if(open)contactLoads.put(pending.request().getMessageId(),new ContactLoad(pending.request(),true));return;
        }
        if(contactLoads.size()>=8)return;
        sendContactRequest(new ContactRequestMessage(currentUser,peer),open);
    }
    private void sendContactRequest(ContactRequestMessage request,boolean open){
        String peer=request.getPeer();contactLoads.put(request.getMessageId(),new ContactLoad(request,open));
        try{gateway.requestContacts(request);}catch(RuntimeException unavailable){
            contactLoads.remove(request.getMessageId());
            tell("联系人和最近会话暂未加载，请确认客户端与服务器均已更新",true);
        }
    }
    public void onContactResult(ContactResultMessage result){
        var pending=contactLoads.remove(result.getRequestId());if(pending==null)return;
        if(!result.isSuccess()){tell(result.getMessage(),true);return;}
        for(var contact:result.getContacts()){knownContacts.put(contact.username(),contact);profilesLoaded.add(contact.username());}
        conversationRead.apply(result);
        RecentPrivateMessages.merge(currentUser,history,restoredMessages,result.getMessages());
        if(result.getPeer()!=null)historyLoaded.add(result.getPeer());
        filterUsers();refreshHeading();
        if(pending.open())showPrivateTarget(result.getPeer());
        else if(selected!=null)renderMessages();
        if(result.getPeer()!=null&&Objects.equals(selected,result.getPeer())&&isActive())markSelectedRead();
        if(result.getNextPeer()!=null){
            sendContactRequest(new ContactRequestMessage(currentUser,null,result.getNextPeer(),false,0),false);
        }
    }
    private void markSelectedRead(){
        if(demo||selected==null||!isActive()||!historyLoaded.contains(selected)||!conversationRead.unread(selected)
                ||connectionState!=ClientConnectionState.AUTHENTICATED||contactLoads.size()>=8)return;
        for(var load:contactLoads.values())if(load.request().isMarkRead()&&selected.equals(load.request().getPeer()))return;
        sendContactRequest(new ContactRequestMessage(currentUser,selected,null,true,conversationRead.through(selected)),false);
    }
    private void openHistory(){
        if(connectionState!=ClientConnectionState.AUTHENTICATED){tell("请先重新登录",true);return;}
        String peer=JOptionPane.showInputDialog(this,"联系人账号（也可查询离线联系人）",selected==null?"":selected);
        if(peer==null||peer.isBlank())return;
        if(historyWindow!=null)historyWindow.dispose();
        historyWindow=new HistoryWindow(this,gateway,currentUser,MessageType.PRIVATE_CHAT,peer.strip(),0,demo,attachments);historyWindow.showHistory();
    }
    private void showHelp(){
        JOptionPane.showMessageDialog(this,"演示空间用于体验界面，不连接真实服务器。\n真实连接请与伙伴使用同一整合版本。\n\n消息：选择联系人，或用工具箱按账号发起私聊；草稿会随会话保留。\n离线留言：输入对方已注册的完整账号，无需等对方先上线。\n搜索：筛选已有联系人；输入完整账号后按 Enter 也可打开对话。\n群聊：点击独立群聊入口，可创建、加入、查看成员和退出。\n历史：查看服务器保存的消息，继续加载更早记录。\n附件：点击聊天旁的回形针上传；服务器保存后，对方可稍后点击卡片下载。\n\nEnter 发送 · Shift + Enter 换行\n已提交不表示已读；退出登录后本地会话记录会清空。","使用见信",JOptionPane.INFORMATION_MESSAGE);
    }
    private void chooseGateway() {
        releaseGateway(); demo=mode.getSelectedIndex()==0; gateway=demo?new MockChatGateway(true):new ChatClient(); gateway.addListener(this);
        connectionState=ClientConnectionState.DISCONNECTED; afterConnect=null; authBusy=false;
        host.setEnabled(!demo); port.setEnabled(!demo); connect.setEnabled(!demo);
        login.setText(demo?"进入演示空间  →":"连接并登录  →"); login.setEnabled(true); register.setEnabled(true);
        loginNotice.setText(demo?"演示账号任意；密码 wrong 可测试失败":"填写服务器地址；也可以先尝试自动发现");
        modeBadge.setText(demo?"演示空间 · 模拟数据":"局域网 · 真实连接");
        setTitle(demo?"见信 / 纸城邮局 · 演示模式":"见信 / 纸城邮局 · 真实连接");
        if (!demo) {account.setText("");password.setText("");} else {account.setText("visitor");password.setText("demo");}
    }
    private void releaseGateway() {
        if(attachments!=null){attachments.close();attachments=null;}
        if(deliveryReceiver!=null){deliveryReceiver.close();deliveryReceiver=null;}
        deliveryInbox.clear();deliveryReceipts.clear();serverSaved.clear();knownContacts.clear();conversationRead.clear();groupUnread=false;updateGroupBadge();
        if(gateway!=null)for(var load:contactLoads.values())gateway.cancelContacts(load.request().getMessageId());
        contactLoads.clear();restoredMessages.clear();historyLoaded.clear();profilesLoaded.clear();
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
    private void signOut(){releaseGateway();history.clear();drafts.clear();unread.clear();online=List.of();people.clear();selected=null;currentUser=null;stickerComposer.clearSticker();composer.setText("");chooseGateway();cards.show(root,"login");}
    private void send(){
        if(sendBusy||selected==null||connectionState!=ClientConnectionState.AUTHENTICATED){tell("请先登录，并选择联系人或按账号发起私聊",true);return;}
        String text=stickerComposer.content();if(text.isBlank()||text.length()>4000){tell("消息需为 1–4000 个字符",true);return;}
        sendBusy=true;send.setEnabled(false);gateway.sendPrivate(selected,text);
    }
    private void tell(String text,boolean problem){
        boolean routine=text.startsWith("演示模式 ·")||text.startsWith("已登录。");
        notice.setText(routine?" ":text);notice.setForeground(problem?new Color(0xA75267):MUTED);
    }
    public void onConnectionStateChanged(ClientConnectionState next){
        host.setEnabled(!demo&&next==ClientConnectionState.DISCONNECTED);port.setEnabled(!demo&&next==ClientConnectionState.DISCONNECTED);connect.setEnabled(!demo&&next==ClientConnectionState.DISCONNECTED);
        connectionState=next;status.setText(switch(next){case DISCOVERING->"正在寻找服务器…";case CONNECTING->"正在连接…";case CONNECTED->"已连接 · 等待登录";case AUTHENTICATED->demo?"演示连接中":"已连接服务器";case DISCONNECTED->"连接已断开";});
        loginNotice.setText(status.getText());
        if(next==ClientConnectionState.CONNECTED&&afterConnect!=null){Runnable r=afterConnect;afterConnect=null;r.run();}
        if(next==ClientConnectionState.DISCONNECTED){finishAuth();sendBusy=false;send.setEnabled(false);}
    }
    public void onRegisterResult(ResultMessage result){finishAuth();loginNotice.setText(result.isSuccess()?"注册成功，请点击登录进入空间":result.getMessage());}
    public void onLoginResult(ResultMessage result){finishAuth();if(!result.isSuccess()){loginNotice.setText(result.getMessage());return;}password.setText("");profileName.setText(currentUser);profileName.setToolTipText(currentUser);if(!demo)attachments=new com.team.chat.client.file.ClientAttachments(gateway,currentUser,this::attachmentUpdated);groupWindow=new GroupChatWindow(this,gateway,currentUser,demo,attachments);fileWindow=new FileTransferWindow(this,gateway,demo);cards.show(root,"main");tell(demo?"演示模式 · 消息不会保存到服务器":"已登录。发送成功仅代表请求已提交，送达状态等待服务端确认。",false);
        groupWindow.setUnreadListener(value->{groupUnread=value;updateGroupBadge();});
        if(!demo)requestContacts(null,false);
        if(!demo)deliveryReceiver=new DeliveryReceiver(gateway,currentUser,this::acceptDelivery,groupWindow::applyDeliveryGroups,text->tell(text,false));
    }
    private boolean acceptDelivery(DeliveryItem item) {
        if(connectionState!=ClientConnectionState.AUTHENTICATED||!item.recipient().equals(currentUser))return false;
        if(item.message() instanceof GroupMessage group&&(groupWindow==null||!groupWindow.permitsDelivery(group.getGroupId())))return false;
        boolean accepted=deliveryInbox.receive(item,message->{
            if(message instanceof PrivateMessage privateMessage){saveMessage(privateMessage,true);return true;}
            return groupWindow.acceptDelivery(item);
        });
        if(accepted&&item.message() instanceof PrivateMessage privateMessage){
            conversationRead.observe(privateMessage.getSender(),item.sequence());userList.repaint();
            if(Objects.equals(selected,privateMessage.getSender()))markSelectedRead();
        }
        return accepted;
    }
    private void updateGroupBadge(){groupEntry.setIcon(groupUnread?new UnreadDot(px(16)):null);groupEntry.getAccessibleContext().setAccessibleName(groupUnread?"群聊，有未读消息":"群聊");}
    public void onOnlineUsersChanged(List<UserSummary> users){online=List.copyOf(users);users.forEach(user->profilesLoaded.add(user.username()));filterUsers();if(demo&&selected==null&&!people.isEmpty())userList.setSelectedIndex(0);refreshHeading();}
    private void filterUsers(){
        String term=search.getText().strip().toLowerCase(Locale.ROOT);String keep=selected;people.clear();
        for(var u:online)knownContacts.put(u.username(),u);
        for(String peer:history.keySet())knownContacts.putIfAbsent(peer,new UserSummary(peer,peer,"OFFLINE"));
        for(var u:knownContacts.values())if(!u.username().equals(currentUser)&&(u.nickname()+u.username()).toLowerCase(Locale.ROOT).contains(term))people.addElement(u);
        countLabel.setText("在线伙伴  "+online.stream().filter(u->!u.username().equals(currentUser)).count());
        for(int i=0;i<people.size();i++)if(people.get(i).username().equals(keep)){userList.setSelectedIndex(i);break;}
    }
    private void select(String user){if(java.util.Objects.equals(selected,user))return;stickerComposer.clearSticker();if(selected!=null)drafts.put(selected,composer.getText());selected=user;unread.remove(user);composer.setText(drafts.getOrDefault(user,""));refreshHeading();renderMessages();userList.repaint();if(user!=null&&!demo)requestContacts(user,false);}
    private String name(String user){var known=knownContacts.get(user);return known==null?user:known.nickname();}
    private void refreshHeading(){
        boolean available=selected!=null&&online.stream().anyMatch(u->u.username().equals(selected));
        send.setEnabled(selected!=null&&!sendBusy&&connectionState==ClientConnectionState.AUTHENTICATED);
        conversationAvatar.setIcon(ReferenceSkin.avatar(portrait(selected),px(94),false));
        conversationTitle.setText(selected==null?"选择一位伙伴":name(selected));
        conversationTitle.setToolTipText(selected==null?"":selected+" · 私人对话");
        boolean connected=available&&connectionState==ClientConnectionState.AUTHENTICATED;
        conversationSubtitle.setText(selected==null?"来信，见字如面":(connected?"● 在线":"● 离线")+" · "+selected);
        conversationSubtitle.setForeground(connected?new Color(0x819478):MUTED);
    }
    public void onPrivateMessageSent(PrivateMessage message){sendBusy=false;if(message.getReceiver().equals(selected)){stickerComposer.acknowledge(message.getContent());drafts.put(selected,composer.getText());}saveMessage(message);refreshHeading();}
    public void onPrivateMessage(PrivateMessage message){if(message.getSender().equals(currentUser)){serverSaved.add(message.getMessageId());if(attachments!=null)AttachmentReference.parse(message.getContent()).ifPresent(attachments::confirmed);}restoredMessages.remove(message.getMessageId());saveMessage(message);}
    public void onDeliveryPush(DeliveryPushMessage message){observeDeliveryProtocol(message);}
    public void onDeliverySyncResult(DeliverySyncResultMessage message){observeDeliveryProtocol(message);}
    public void onDeliveryAckResult(DeliveryAckResultMessage message){observeDeliveryProtocol(message);}
    private void observeDeliveryProtocol(ChatMessage message){if(deliveryReceipts.observe(message))renderMessages();}
    private String deliveryLabel(PrivateMessage message) {
        var reference=AttachmentReference.parse(message.getContent());
        if(reference.isPresent()&&attachments!=null){var update=attachments.state(reference.get().id());
            if(update!=null&&update.upload()&&update.phase()!=com.team.chat.client.file.AttachmentUpdate.Phase.SAVED)return update.phase().label();}
        if(restoredMessages.contains(message.getMessageId()))return "历史记录 · 不代表已读";
        return deliveryReceipts.label(message,serverSaved.contains(message.getMessageId()),demo);
    }
    private void saveMessage(PrivateMessage message){
        saveMessage(message,false);
    }
    private void saveMessage(PrivateMessage message,boolean delivery){
        boolean outgoing=message.getSender().equals(currentUser);String peer=outgoing?message.getReceiver():message.getSender();
        var conversation=history.computeIfAbsent(peer,k->new LinkedHashMap<>());boolean fresh=!conversation.containsKey(message.getMessageId());
        PrivateMessage previous=conversation.get(message.getMessageId());
        if(previous==null||!"DELIVERED".equals(previous.getDeliveryStatus())||!"PENDING".equals(message.getDeliveryStatus()))conversation.put(message.getMessageId(),message);
        if(conversation.size()>500)conversation.remove(conversation.keySet().iterator().next());
        boolean sample=gateway instanceof MockChatGateway mock&&mock.isSampleMessage(message.getMessageId());
        if(demo&&!outgoing&&(fresh||delivery)&&!peer.equals(selected)&&!sample)unread.merge(peer,1,Integer::sum);
        if(peer.equals(selected))renderMessages();filterUsers();userList.repaint();
        if(!demo&&!profilesLoaded.contains(peer))requestContacts(peer,false);
        if(demo&&selected==null&&!outgoing){userList.setSelectedValue(knownContacts.get(peer),true);select(peer);}
    }

    private void renderMessages(){renderMessages(true);}
    private void renderMessages(boolean scrollToEnd){
        int previousScroll=messageScroll.getVerticalScrollBar().getValue();
        messages.removeAll();
        var conversation=history.get(selected);
        if(conversation==null||conversation.isEmpty()){
            JPanel empty=clearColumn();empty.setBorder(new EmptyBorder(px(45),px(72),px(25),px(20)));
            JLabel art=new JLabel(ReferenceSkin.greeting(px(185)));art.setAlignmentX(0);empty.add(art);gap(empty,px(15));
            JLabel welcome=label(selected==null?"选择联系人，开启一封新信":"和 "+name(selected)+" 打个招呼吧",22,TEXT);
            welcome.setFont(new Font("SimSun",Font.PLAIN,px(28)));empty.add(welcome);gap(empty,px(20));
            if(selected!=null){JButton hello=button("让小狐狸替你打个招呼",false);hello.addActionListener(e->stickerComposer.select(com.team.chat.client.sticker.StickerCatalog.GREETING));empty.add(hello);}
            empty.setAlignmentX(0);messages.add(empty);
        }else{
            String previousSender=null,previousDay=null;
            for(var m:conversation.values().stream().sorted(java.util.Comparator.comparingLong(PrivateMessage::getTimestamp).thenComparing(PrivateMessage::getMessageId)).toList()){
                boolean own=m.getSender().equals(currentUser);
                String day=MessageDates.day(m.getTimestamp());
                if(!day.equals(previousDay)){
                    JLabel date=label(day,12,new Color(0x776A85));date.setBorder(new EmptyBorder(px(10),px(12),px(16),px(12)));
                    date.setAlignmentX(.5f);messages.add(date);previousDay=day;previousSender=null;
                }
                boolean sticker=com.team.chat.client.sticker.StickerCatalog.parse(m.getContent()).isPresent();
                boolean continuation=sticker&&m.getSender().equals(previousSender);
                JPanel row=clear(new BorderLayout());row.setAlignmentX(0);
                row.setBorder(new EmptyBorder(0,0,sticker?0:px(16),0));
                int available=Math.max(px(160),Math.min(px(670),messageScroll.getViewport().getWidth()-px(190)));
                JComponent bubble=AttachmentCards.view(m.getContent(),own,available,workspaceScale,attachments,new AttachmentTarget(MessageType.PRIVATE_CHAT,selected,0));
                bubble.setToolTipText(MessageDates.full(m.getTimestamp())+" · "+(own?deliveryLabel(m):name(m.getSender())));
                JPanel body=clearColumn();body.add(bubble);
                if(!sticker){
                    JLabel time=label(DateTimeFormatter.ofPattern("HH:mm").format(Instant.ofEpochMilli(m.getTimestamp()).atZone(ZoneId.systemDefault())),12,new Color(0x91859F));
                    time.setFont(font(Font.PLAIN,px(18)));time.setBorder(new EmptyBorder(px(2),px(24),0,px(20)));
                    if(own)time.setHorizontalAlignment(SwingConstants.RIGHT);
                    time.setToolTipText(MessageDates.full(m.getTimestamp())+" · "+(own?deliveryLabel(m):name(m.getSender())));
                    time.setPreferredSize(new Dimension(bubble.getPreferredSize().width,px(22)));
                    time.setMinimumSize(time.getPreferredSize());time.setMaximumSize(time.getPreferredSize());body.add(time);
                }
                body.setPreferredSize(new Dimension(bubble.getPreferredSize().width,body.getPreferredSize().height));
                JPanel cluster=clear(new BorderLayout(px(13),0));
                JComponent avatar;
                if(continuation){avatar=new JPanel();avatar.setOpaque(false);avatar.setPreferredSize(new Dimension(px(82),1));}
                else{
                    JLabel portrait=new JLabel(ReferenceSkin.avatar(portrait(m.getSender()),px(82),own));portrait.setVerticalAlignment(SwingConstants.TOP);
                    portrait.setToolTipText(name(m.getSender()));avatar=portrait;
                }
                cluster.add(avatar,own?BorderLayout.EAST:BorderLayout.WEST);cluster.add(body);
                row.add(cluster,own?BorderLayout.EAST:BorderLayout.WEST);
                row.setMaximumSize(new Dimension(Integer.MAX_VALUE,row.getPreferredSize().height));messages.add(row);
                previousSender=m.getSender();
            }
        }
        messages.add(Box.createVerticalGlue());messages.revalidate();messages.repaint();
        SwingUtilities.invokeLater(()->messageScroll.getVerticalScrollBar().setValue(scrollToEnd?messageScroll.getVerticalScrollBar().getMaximum():previousScroll));
    }
    public void onGroupMessage(GroupMessage message){
        if(groupWindow==null)return;
        // A group event may have been queued before the login callback installed the child listener.
        // Forward through the persistent listener too; messageId deduplication prevents double display.
        groupWindow.onGroupMessage(message);
        if(!groupWindow.isVisible())tell("群 "+message.getGroupId()+" 有新消息，点击群聊入口查看",false);
    }
    public void onFileTransferUpdated(com.team.chat.client.file.FileTransferUpdate update){if(fileWindow!=null)fileWindow.update(update);}
    private void attachmentUpdated(com.team.chat.client.file.AttachmentUpdate update){
        if(update.reference()!=null&&update.upload()){
            if(update.target().type()==MessageType.PRIVATE_CHAT){
                String peer=update.target().peer();var conversation=history.get(peer);
                if(conversation==null||!conversation.containsKey(update.reference().id()))saveMessage(new PrivateMessage(update.reference().id(),currentUser,peer,update.reference().token(),update.started(),ProtocolConstants.PROTOCOL_VERSION,"PENDING"));
            }else if(groupWindow!=null)groupWindow.attachmentUpdated(update);
        }
        if(update.target().type()==MessageType.PRIVATE_CHAT&&Objects.equals(selected,update.target().peer()))renderMessages(false);
        if(groupWindow!=null&&update.target().type()==MessageType.GROUP_CHAT)groupWindow.attachmentsChanged(update.target().groupId());if(historyWindow!=null)historyWindow.attachmentsChanged();
        tell(update.detail(),update.phase()==com.team.chat.client.file.AttachmentUpdate.Phase.FAILED);
    }
    public void onFileRequest(FileMessage message){if(fileWindow!=null)fileWindow.showFor(null);tell("收到文件邀请，请在文件传输窗口选择接受或拒绝",false);}
    public void onFileProgress(String id,long done,long total){ }
    public void onError(ResultMessage error){finishAuth();sendBusy=false;refreshHeading();String text=error.getCode()==ErrorCode.UNSUPPORTED_MESSAGE?"服务器尚未接入此功能；可切换演示模式体验界面":error.getMessage();loginNotice.setText(text);tell(text,true);}
    public void onDisconnected(Throwable cause){finishAuth();sendBusy=false;online=List.of();filterUsers();refreshHeading();String text=cause==null?"连接已结束":"连接中断或失败，请检查服务端。退出后可重新连接。";loginNotice.setText(text);tell(text,true);}

    private final class UserRenderer implements ListCellRenderer<UserSummary>{
        public Component getListCellRendererComponent(JList<? extends UserSummary> list,UserSummary u,int index,boolean chosen,boolean focus){
            JPanel row=new JPanel(new BorderLayout(px(15),0)){
                @Override protected void paintComponent(Graphics graphics){
                    if(chosen){Graphics2D g=ReferenceSkin.quality(graphics);ReferenceSkin.surface(g,2,getWidth(),getHeight());g.dispose();}
                }
            };row.setOpaque(false);row.setBorder(new EmptyBorder(px(10),px(12),px(5),px(15)));
            row.add(new JLabel(ReferenceSkin.avatar(portrait(u.username()),px(94),false)),BorderLayout.WEST);
            JPanel text=clearColumn();JPanel first=clear(new BorderLayout());first.setAlignmentX(0);
            JLabel nick=label(u.nickname(),18,new Color(0xFBF5F0));nick.setFont(new Font("SimSun",Font.BOLD,px(31)));first.add(nick);
            var records=history.get(u.username());PrivateMessage last=records==null?null:records.values().stream().max(java.util.Comparator.comparingLong(PrivateMessage::getTimestamp).thenComparing(PrivateMessage::getMessageId)).orElse(null);
            String stamp="";
            if(last!=null){
                var date=Instant.ofEpochMilli(last.getTimestamp()).atZone(ZoneId.systemDefault());
                stamp=date.toLocalDate().equals(LocalDate.now())?date.format(DateTimeFormatter.ofPattern("HH:mm")):
                    date.toLocalDate().equals(LocalDate.now().minusDays(1))?"昨天":date.format(DateTimeFormatter.ofPattern("E",Locale.CHINA));
            }
            JLabel time=label(stamp,11,new Color(0xD2C7DF));time.setFont(font(Font.PLAIN,px(17)));first.add(time,BorderLayout.EAST);
            first.setMaximumSize(new Dimension(Integer.MAX_VALUE,px(43)));first.setPreferredSize(new Dimension(px(210),px(43)));
            text.add(first);gap(text,px(7));
            PrivateMessage preview=last;
            if(last!=null&&gateway instanceof MockChatGateway mock&&mock.isSampleMessage(last.getMessageId())&&com.team.chat.client.sticker.StickerCatalog.parse(last.getContent()).isPresent()){
                for(var message:records.values())if(com.team.chat.client.sticker.StickerCatalog.parse(message.getContent()).isEmpty())preview=message;
            }
            boolean isOnline=online.stream().anyMatch(person->person.username().equals(u.username()));
            String summary=preview==null?(!isOnline?"离线 · 可留言":("BUSY".equals(u.status())?"忙碌 · 稍后回复":"在线 · "+u.username())):
                    AttachmentReference.parse(preview.getContent()).map(ref->"[附件] "+ref.name()).orElse(com.team.chat.client.sticker.StickerCatalog.summary(preview.getContent())).replace('\n',' ');
            if(summary.length()>12)summary=summary.substring(0,12)+"…";
            JLabel snippet=label(summary,12,new Color(0xD8D0E2));snippet.setFont(new Font("SimSun",Font.PLAIN,px(22)));
            snippet.setMaximumSize(new Dimension(Integer.MAX_VALUE,px(31)));text.add(snippet);
            row.add(text);int n=unread.getOrDefault(u.username(),0);
            boolean hasUnread=n>0||conversationRead.unread(u.username());
            if(hasUnread){time.setIcon(new UnreadDot(px(14)));time.setIconTextGap(px(8));time.setToolTipText("有未读消息，打开会话后清除");row.setToolTipText("有未读消息，打开会话后清除");}
            row.getAccessibleContext().setAccessibleName(u.nickname()+"，"+summary+(hasUnread?"，有未读消息":""));
            return row;
        }
    }
}
