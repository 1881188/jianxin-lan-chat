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
    private final JLabel modeBadge = label("演示空间", 12, MUTED), countLabel = label("我的好友", 13, MUTED);
    private final JLabel notice = label(" ", 12, MUTED);
    private final JLabel characterCount = label("0 / 4000", 11, MUTED), profileName = label("我的空间", 13, TEXT);
    private final JButton login = button("进入演示空间  →", true), register = button("创建账号", false), connect = button("自动发现", false);
    private final JButton send = ReferenceControls.button("send", "发送");
    private final JButton groupEntry=ReferenceControls.edgeTab("groups","群聊",false);
    private final JButton friendsEntry=ReferenceControls.edgeTab("friends","我的好友",false);
    private FriendsWindow friendsWindow;
    private final JButton historySearch=ReferenceControls.paperButton("history-search","查找记录"),older=button("加载更早消息",false),latest=button("返回最新",false),moreSearch=button("更多搜索结果",false);
    private boolean groupUnread;
    private final JTextArea composer = ReferenceControls.composer();
    private final StickerComposer stickerComposer = new StickerComposer(composer);
    private final JTextField search = ReferenceControls.searchField();
    private final DefaultListModel<UserSummary> people = new DefaultListModel<>();
    private final JList<UserSummary> userList = new JList<>(people) {
        // Hidden horizontal scrolling must not leave the timestamp outside the viewport.
        @Override public boolean getScrollableTracksViewportWidth() { return true; }
    };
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
    private PeopleDirectory directory;
    private HistorySearchWindow historyQuery;
    private FriendController friendships;
    private final JButton discoverPeople=ReferenceControls.edgeTab("online-users","在线用户",true);private JDialog discoveryWindow;
    private final DefaultListModel<UserSummary> discoveryModel=new DefaultListModel<>();
    private final ConversationBrowse browse=new ConversationBrowse();
    private HistoryRequestMessage pageHistory;
    private boolean positionJump,rebuildingPeople;
    private final Map<String,UserSummary> searchResults=new LinkedHashMap<>();
    private String searchNext;
    private final javax.swing.Timer searchDelay=new javax.swing.Timer(300,e->searchUsers(null));
    private ClientConnectionState connectionState = ClientConnectionState.DISCONNECTED;
    private String currentUser, selected,sessionUser;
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
        search.setBorder(BorderFactory.createEmptyBorder());search.setToolTipText("搜索账号、昵称或我的备注；可查找离线用户并申请好友");
        search.getAccessibleContext().setAccessibleName("搜索联系人");
        canvas.place(search,126,187,216,43);
        JLabel searchIcon=new JLabel();
        searchIcon.setLabelFor(search);
        canvas.place(searchIcon,77,191,37,37);
        userList.setOpaque(false);userList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        userList.setCellRenderer(new UserRenderer());
        userList.addListSelectionListener(e->{if(!rebuildingPeople&&!e.getValueIsAdjusting()&&userList.getSelectedValue()!=null){
            var user=userList.getSelectedValue();
            if(!demo&&directory!=null&&directory.person(user.username()).friendship()!=FriendState.FRIEND)return;
            knownContacts.putIfAbsent(user.username(),user);select(user.username());if(!search.getText().isBlank())search.setText("");
        }});
        userList.addMouseListener(new MouseAdapter(){public void mouseClicked(MouseEvent e){
            int index=userList.locationToIndex(e.getPoint());
            if(index>=0&&userList.getCellBounds(index,index).contains(e.getPoint())){
                String peer=people.get(index).username();
                if(!demo&&directory!=null&&directory.person(peer).friendship()!=FriendState.FRIEND)directory.profile(ChatWindow.this,peer);
                else if(!demo&&Objects.equals(peer,selected))requestContacts(peer,false);
            }
        }});
        userList.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER,0),"open-person");
        userList.getActionMap().put("open-person",new AbstractAction(){public void actionPerformed(ActionEvent e){var user=userList.getSelectedValue();if(user!=null)openPrivateChat(user.username());}});
        JScrollPane roster=scroll(userList);roster.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        // Leave a few design pixels for per-row rounding at fractional desktop scales.
        canvas.place(roster,65,245,355,420);
        searchDelay.setRepeats(false);
        search.getDocument().addDocumentListener(new DocumentListener(){public void insertUpdate(DocumentEvent e){searchChanged();}public void removeUpdate(DocumentEvent e){searchChanged();}public void changedUpdate(DocumentEvent e){searchChanged();}});
        search.addActionListener(e->{String term=search.getText().strip();for(int i=0;i<people.size();i++)if(people.get(i).username().equals(term)){openPrivateChat(term);return;}
            searchUsers(null);tell("请选择搜索结果中的具体联系人",false);});
        moreSearch.setText("›");moreSearch.setIcon(null);moreSearch.setToolTipText("更多搜索结果");
        moreSearch.getAccessibleContext().setAccessibleName("更多搜索结果");
        moreSearch.addActionListener(e->searchUsers(searchNext));moreSearch.setVisible(false);canvas.place(moreSearch,349,190,47,39);
        friendsEntry.addActionListener(e->{if(friendsWindow!=null)friendsWindow.open(false);});canvas.place(friendsEntry,5,233,51,136);
        discoverPeople.addActionListener(e->showOnlineUsers());canvas.place(discoverPeople,5,481,51,170);
        canvas.place(conversationAvatar,473,101,94,94);
        canvas.place(conversationTitle,590,106,440,48);
        canvas.place(conversationSubtitle,592,152,430,32);
        countLabel.setForeground(new Color(0xF1EAF1));
        groupEntry.setHorizontalTextPosition(SwingConstants.LEFT);groupEntry.setToolTipText("打开独立群聊窗口；圆点表示有群未读消息");
        groupEntry.addActionListener(e->{if(groupWindow!=null)groupWindow.showWorkspace();});
        canvas.place(groupEntry,5,377,51,96);
        conversationTitle.setForeground(new Color(0x202E64));
        JButton toolbox=ReferenceControls.edgeTab("more","更多",false);
        toolbox.setToolTipText("我的资料、使用帮助与退出登录");
        toolbox.addActionListener(e->{
            JPopupMenu menu=new JPopupMenu();
            JMenuItem identity=new JMenuItem("我的资料");identity.addActionListener(a->{if(directory!=null)directory.profile(this,currentUser);});menu.add(identity);menu.addSeparator();
            JMenuItem help=new JMenuItem("使用帮助");help.addActionListener(a->showHelp());menu.add(help);
            if(demo){JMenuItem d=new JMenuItem("模拟断线");d.addActionListener(a->{if(gateway instanceof MockChatGateway m)m.simulateDisconnect();});menu.add(d);}
            if(connectionState==ClientConnectionState.RECONNECTING){JMenuItem cancel=new JMenuItem("停止自动重连");cancel.addActionListener(a->gateway.cancelReconnect());menu.add(cancel);}
            if(sessionUser!=null&&connectionState!=ClientConnectionState.AUTHENTICATED&&connectionState!=ClientConnectionState.RECONNECTING){JMenuItem retry=new JMenuItem("重新登录");retry.addActionListener(a->showRecoveryLogin("请输入密码重新登录"));menu.add(retry);}
            JMenuItem exit=new JMenuItem("退出登录");exit.addActionListener(a->signOut());menu.add(exit);
            menu.show(toolbox,0,-menu.getPreferredSize().height-6);
        });
        canvas.place(toolbox,5,662,51,96);
        historySearch.addActionListener(e->openHistory());canvas.place(historySearch,1146,121,146,54);
        conversationAvatar.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));conversationTitle.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        MouseAdapter profile=new MouseAdapter(){public void mouseClicked(MouseEvent e){if(directory!=null&&selected!=null)directory.profile(ChatWindow.this,selected);}};
        conversationAvatar.addMouseListener(profile);conversationTitle.addMouseListener(profile);conversationTitle.putClientProperty("html.disable",true);
        messageScroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        JPanel historyBar=clear(new FlowLayout(FlowLayout.CENTER,12,0));historyBar.add(older);historyBar.add(latest);canvas.place(historyBar,472,225,996,42);
        older.addActionListener(e->loadOlder());latest.addActionListener(e->returnLatest());latest.setEnabled(false);older.setEnabled(false);
        canvas.place(messageScroll,472,291,996,498);
        composer.setFont(new Font("SimSun",Font.PLAIN,26));composer.setLineWrap(true);composer.setWrapStyleWord(true);
        composer.setForeground(new Color(0x202E64));composer.setCaretColor(new Color(0x202E64));composer.setOpaque(false);
        composer.getAccessibleContext().setAccessibleName("消息输入框");composer.setToolTipText("Enter 发送 · Shift + Enter 换行");
        canvas.place(stickerComposer,579,838,578,61);
        JButton emoji=ReferenceControls.button("stickers","");emoji.getAccessibleContext().setAccessibleName("选择表情");
        emoji.setToolTipText("选择表情");emoji.addActionListener(e->stickerComposer.showPicker(emoji));canvas.place(emoji,1168,842,51,53);
        JButton attach=ReferenceControls.button("attach","");attach.getAccessibleContext().setAccessibleName("发送文件");
        attach.setToolTipText("发送附件，对方可稍后下载");attach.addActionListener(e->{if(selected==null)tell("请先选择联系人",true);
            else if(!demo&&directory!=null&&directory.person(selected).friendship()!=FriendState.FRIEND)directory.profile(this,selected);
            else AttachmentCards.chooseUpload(this,attachments,new AttachmentTarget(MessageType.PRIVATE_CHAT,selected,0));});canvas.place(attach,498,842,51,53);
        send.setForeground(new Color(0xFFF6EA));send.setHorizontalAlignment(SwingConstants.CENTER);
        send.setToolTipText("Enter 发送 · Shift + Enter 换行");canvas.place(send,1300,829,176,78);
        // Thin separators are actual paint, while the editable text and buttons stay independent.
        JComponent separators=new JComponent(){
            protected void paintComponent(Graphics graphics){graphics.setColor(new Color(0xC8A790));graphics.drawLine(0,0,0,getHeight()-1);}
        };
        JComponent separator2=new JComponent(){
            protected void paintComponent(Graphics graphics){graphics.setColor(new Color(0xC8A790));graphics.drawLine(0,0,0,getHeight()-1);}
        };
        canvas.place(separators,559,847,1,43);canvas.place(separator2,1234,847,1,43);
        canvas.place(notice,485,924,976,23);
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
            userList.setFixedCellHeight(px(106));userList.repaint();
            conversationTitle.setFont(new Font("SimSun",Font.BOLD,px(32)));
            conversationSubtitle.setFont(new Font("SimSun",Font.PLAIN,px(25)));
            conversationAvatar.setIcon(ReferenceSkin.avatar(portrait(selected),px(94),false));
            historySearch.setFont(new Font("SimSun",Font.PLAIN,px(24)));
            groupEntry.setFont(new Font("SimSun",Font.PLAIN,px(25)));updateGroupBadge();
            friendsEntry.setFont(new Font("SimSun",Font.BOLD,px(24)));
            for(JButton navigation:List.of(older,latest)){
                navigation.setFont(new Font("SimSun",Font.PLAIN,px(22)));
                navigation.setBorder(new EmptyBorder(px(4),px(16),px(8),px(16)));
            }
            countLabel.setFont(new Font("SimSun",Font.PLAIN,px(23)));
            send.setFont(new Font("SimSun",Font.PLAIN,px(29)));send.setIcon(ReferenceControls.icon("send",px(48)));send.setIconTextGap(px(16));
            emoji.setIcon(ReferenceControls.icon("smile",px(41)));attach.setIcon(ReferenceControls.icon("attach",px(41)));
            composer.setFont(new Font("SimSun",Font.PLAIN,px(26)));composer.setBorder(new EmptyBorder(px(10),0,0,0));
            stickerComposer.setCompactScale(scale);
            notice.setFont(font(Font.PLAIN,px(15)));
            messages.setBorder(new EmptyBorder(0,px(72),0,px(6)));
            SwingUtilities.invokeLater(()->renderMessages(false));
        });
        return canvas;
    }
    private void openPrivateChat(String username){
        if(connectionState!=ClientConnectionState.AUTHENTICATED){tell("请先登录",true);return;}
        try{
            String peer=PrivateChatTargets.normalize(username,currentUser);
            if(!demo&&directory!=null&&directory.person(peer).friendship()!=FriendState.FRIEND){directory.profile(this,peer);return;}
            if(demo){PrivateChatTargets.open(peer,currentUser,online,knownContacts);showPrivateTarget(peer);}
            else requestContacts(peer,true);
        }catch(IllegalArgumentException invalid){tell(invalid.getMessage(),true);}
    }
    private void showPrivateTarget(String peer){
        search.setText("");filterUsers();userList.setSelectedValue(knownContacts.get(peer),true);select(peer);
        composer.requestFocusInWindow();tell("已打开与 "+name(peer)+" 的对话，离线时也可以留言",false);
    }
    private void searchChanged(){
        searchDelay.stop();searchNext=null;searchResults.clear();
        for(var load:List.copyOf(contactLoads.values()))if(load.request().getAction()==ContactAction.SEARCH){gateway.cancelContacts(load.request().getMessageId());contactLoads.remove(load.request().getMessageId());}
        filterUsers();moreSearch.setVisible(false);if(!search.getText().isBlank()&&!demo&&connectionState==ClientConnectionState.AUTHENTICATED)searchDelay.restart();
    }
    private void searchUsers(String after){
        String term=search.getText().strip();if(demo||term.isEmpty()||connectionState!=ClientConnectionState.AUTHENTICATED)return;
        for(var load:contactLoads.values())if(load.request().getAction()==ContactAction.SEARCH)return;
        sendContactRequest(ContactRequestMessage.search(currentUser,term,after),false);
    }
    private void requestContacts(String peer,boolean open){
        for(var pending:contactLoads.values())if(pending.request().getAction()==(peer==null?ContactAction.LIST:ContactAction.OPEN)&&Objects.equals(peer,pending.request().getPeer())){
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
        if(pending.request().getAction()==ContactAction.SEARCH){
            if(!pending.request().getQuery().equals(search.getText().strip()))return;
            if(directory!=null)directory.accept(result.getContacts(),true);result.getContacts().forEach(user->searchResults.put(user.username(),user));
            searchNext=result.getNextPeer();moreSearch.setVisible(searchNext!=null);filterUsers();return;
        }
        for(var contact:result.getContacts()){knownContacts.put(contact.username(),contact);profilesLoaded.add(contact.username());}
        if(directory!=null)directory.accept(result.getContacts(),true);
        conversationRead.apply(result);
        RecentPrivateMessages.merge(currentUser,history,restoredMessages,result.getMessages());
        if(result.getPeer()!=null)historyLoaded.add(result.getPeer());
        filterUsers();refreshHeading();
        if(pending.open())showPrivateTarget(result.getPeer());
        else if(selected!=null)renderMessages(!browse.browsing());
        if(result.getPeer()!=null&&Objects.equals(selected,result.getPeer())&&isActive())markSelectedRead();
        if(result.getNextPeer()!=null){
            sendContactRequest(new ContactRequestMessage(currentUser,null,result.getNextPeer(),false,0),false);
        }
    }
    private void markSelectedRead(){
        if(demo||selected==null||browse.browsing()||!isActive()||!historyLoaded.contains(selected)||!conversationRead.unread(selected)
                ||connectionState!=ClientConnectionState.AUTHENTICATED||contactLoads.size()>=8)return;
        for(var load:contactLoads.values())if(load.request().isMarkRead()&&selected.equals(load.request().getPeer()))return;
        sendContactRequest(new ContactRequestMessage(currentUser,selected,null,true,conversationRead.through(selected)),false);
    }
    private void openHistory(){
        if(connectionState!=ClientConnectionState.AUTHENTICATED){tell("请先重新登录",true);return;}
        if(selected==null){tell("请先选择联系人",true);return;}String peer=selected;
        if(historyQuery!=null)historyQuery.dispose();
        historyQuery=new HistorySearchWindow(this,gateway,currentUser,MessageType.PRIVATE_CHAT,peer,0,directory,entry->jumpTo(peer,entry));historyQuery.open();
    }
    private List<HistoryEntry> privateEntries(){var records=history.get(selected);return records==null?List.of():records.values().stream().map(m->new HistoryEntry(m.getMessageId(),MessageType.PRIVATE_CHAT,m.getSender(),m.getReceiver(),0,m.getContent(),m.getTimestamp())).sorted(ConversationBrowse.order()).toList();}
    private void loadOlder(){
        if(selected==null||pageHistory!=null||connectionState!=ClientConnectionState.AUTHENTICATED)return;
        browse.seed(privateEntries());if(!browse.hasMore())return;
        pageHistory=new HistoryRequestMessage(currentUser,MessageType.PRIVATE_CHAT,selected,0,30,browse.cursor());updateHistoryBar();
        try{gateway.requestHistory(pageHistory);}catch(RuntimeException failure){pageHistory=null;updateHistoryBar();tell("更早消息暂未加载，请重试",true);}
    }
    private void returnLatest(){if(pageHistory!=null)gateway.cancelHistory(pageHistory.getMessageId());pageHistory=null;browse.latest();updateHistoryBar();renderMessages();if(selected!=null&&!demo)requestContacts(selected,false);}
    private void jumpTo(String peer,HistoryEntry entry){
        if(!Objects.equals(peer,selected)){knownContacts.putIfAbsent(peer,directory.person(peer));select(peer);filterUsers();}
        if(pageHistory!=null)gateway.cancelHistory(pageHistory.getMessageId());browse.latest();browse.seed(List.of());
        pageHistory=new HistoryRequestMessage(currentUser,MessageType.PRIVATE_CHAT,peer,0,30,null,HistoryFilter.all(),entry.messageId());updateHistoryBar();
        try{gateway.requestHistory(pageHistory);}catch(RuntimeException failure){pageHistory=null;updateHistoryBar();tell("消息定位暂未完成，请重试",true);}toFront();
    }
    public void onHistoryResult(HistoryResultMessage result){
        if(pageHistory==null||!pageHistory.getMessageId().equals(result.getRequestId()))return;var request=pageHistory;pageHistory=null;
        if(!result.isSuccess()){tell(result.getMessage(),true);updateHistoryBar();return;}
        if(request.getAnchorMessageId()!=null){browse.anchor(result,request.getAnchorMessageId());positionJump=true;}else browse.page(result);
        renderMessages(false);updateHistoryBar();
    }
    private void updateHistoryBar(){older.setEnabled(selected!=null&&connectionState==ClientConnectionState.AUTHENTICATED&&pageHistory==null&&(!browse.browsing()||browse.hasMore()));
        older.setText(pageHistory!=null?"加载中…":browse.browsing()&&!browse.hasMore()?"已到最早记录":"加载更早消息");latest.setEnabled(browse.browsing());latest.setText(selected!=null&&conversationRead.unread(selected)?"返回最新（有未读）":"返回最新");historySearch.setEnabled(selected!=null&&connectionState==ClientConnectionState.AUTHENTICATED);}
    private void peopleChanged(){filterUsers();refreshHeading();renderMessages(false);refreshDiscovery();if(historyQuery!=null)historyQuery.peopleChanged();if(friendships!=null)friendships.peopleChanged();}
    private void showOnlineUsers(){
        if(discoveryWindow==null||!discoveryWindow.isDisplayable()){
            discoveryWindow=new JDialog(this,"发现在线用户",false);discoveryWindow.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);discoveryWindow.setSize(440,520);discoveryWindow.setLocationRelativeTo(this);
            var list=new JList<UserSummary>(discoveryModel);list.setBackground(SURFACE);list.setFixedCellHeight(70);
            list.setCellRenderer((items,user,index,selected,focus)->{
                var row=card(new BorderLayout(12,0),selected?PALE:SURFACE);row.setBorder(new EmptyBorder(10,12,10,12));row.add(new JLabel(directory.avatar(user.username(),48,false)),BorderLayout.WEST);
                var texts=clearColumn();var name=label(directory.name(user.username()),16,TEXT);name.putClientProperty("html.disable",true);texts.add(name);texts.add(label(directory.person(user.username()).friendship()==FriendState.FRIEND?"在线好友":"在线用户 · 可查看资料申请好友",11,MUTED));row.add(texts);return row;
            });
            list.addMouseListener(new MouseAdapter(){public void mouseClicked(MouseEvent e){int i=list.locationToIndex(e.getPoint());if(e.getClickCount()==1&&i>=0&&list.getCellBounds(i,i).contains(e.getPoint()))directory.profile(list,discoveryModel.get(i).username());}});
            list.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER,0),"profile");list.getActionMap().put("profile",new AbstractAction(){public void actionPerformed(ActionEvent e){var user=list.getSelectedValue();if(user!=null)directory.profile(list,user.username());}});
            var body=PostalArt.sheet(new BorderLayout(10,12),false);body.setBorder(new EmptyBorder(18,20,18,20));body.add(label("当前在线伙伴",21,TEXT),BorderLayout.NORTH);body.add(scroll(list));body.add(label("列表自动更新；陌生人不会自动成为联系人",11,MUTED),BorderLayout.SOUTH);discoveryWindow.setContentPane(body);
        }
        refreshDiscovery();discoveryWindow.setVisible(true);discoveryWindow.toFront();
    }
    private void refreshDiscovery(){discoveryModel.clear();online.stream().filter(user->!user.username().equals(currentUser)).forEach(discoveryModel::addElement);discoverPeople.setToolTipText("在线用户（"+discoveryModel.size()+"）");}
    private void showHelp(){
        JOptionPane.showMessageDialog(this,"演示空间用于体验界面，不连接真实服务器。\n真实连接请与伙伴使用同一整合版本。\n\n消息：左侧搜索账号、昵称或备注；先申请好友，对方同意后私聊。\n离线留言：成为好友后，即使对方离线也可以发送消息。\n搜索：选择结果查看资料、申请好友或开始聊天。\n群聊：点击独立群聊入口，可创建、加入、查看成员和退出。\n记录：在聊天顶部加载更早消息；查找记录可按日期、文字、文件和表情筛选并定位。\n附件：点击聊天旁的回形针上传；服务器保存后，对方可稍后点击卡片下载。\n\nEnter 发送 · Shift + Enter 换行\n已提交不表示已读；退出登录后本地会话记录会清空。","使用见信",JOptionPane.INFORMATION_MESSAGE);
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
        sessionUser=null;
        if(friendsWindow!=null){friendsWindow.dispose();friendsWindow=null;}
        if(discoveryWindow!=null){discoveryWindow.dispose();discoveryWindow=null;}discoveryModel.clear();
        searchDelay.stop();searchResults.clear();searchNext=null;browse.latest();
        if(pageHistory!=null&&gateway!=null)gateway.cancelHistory(pageHistory.getMessageId());pageHistory=null;
        if(historyQuery!=null){historyQuery.dispose();historyQuery=null;}
        if(friendships!=null){friendships.close();friendships=null;}
        if(directory!=null){directory.close();directory=null;}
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
        if(selected!=null&&!demo&&directory!=null&&directory.person(selected).friendship()!=FriendState.FRIEND){directory.profile(this,selected);tell("请先添加好友，对方同意后再私聊",true);return;}
        if(sendBusy||selected==null||connectionState!=ClientConnectionState.AUTHENTICATED){tell("请先登录，并选择联系人或按账号发起私聊",true);return;}
        String text=stickerComposer.content();if(text.isBlank()||text.length()>4000){tell("消息需为 1–4000 个字符",true);return;}
        if(browse.browsing())returnLatest();sendBusy=true;send.setEnabled(false);gateway.sendPrivate(selected,text);
    }
    private void tell(String text,boolean problem){
        notice.setText(text);notice.setForeground(problem?new Color(0xA75267):MUTED);
    }
    public void onConnectionStateChanged(ClientConnectionState next){
        host.setEnabled(!demo&&next==ClientConnectionState.DISCONNECTED);port.setEnabled(!demo&&next==ClientConnectionState.DISCONNECTED);connect.setEnabled(!demo&&next==ClientConnectionState.DISCONNECTED);
        connectionState=next;status.setText(switch(next){case RECONNECTING->"连接中断 · 正在自动重连…";case DISCOVERING->"正在寻找服务器…";case CONNECTING->"正在连接…";case CONNECTED->"已连接 · 等待登录";case AUTHENTICATED->demo?"演示连接中":"已连接服务器";case DISCONNECTED->"连接已断开";});
        loginNotice.setText(status.getText());
        if(next==ClientConnectionState.CONNECTED&&afterConnect!=null){Runnable r=afterConnect;afterConnect=null;r.run();}
        if(next==ClientConnectionState.DISCONNECTED){finishAuth();sendBusy=false;send.setEnabled(false);}
    }
    public void onRegisterResult(ResultMessage result){finishAuth();loginNotice.setText(result.isSuccess()?"注册成功，请点击登录进入空间":result.getMessage());}
    public void onLoginResult(ResultMessage result){finishAuth();if(!result.isSuccess()){loginNotice.setText(result.getMessage());return;}password.setText("");if(sessionUser!=null&&sessionUser.equals(currentUser)&&directory!=null){directory.onSessionResumed();friendships.onSessionResumed();groupWindow.onSessionResumed();onSessionResumed();cards.show(root,"main");return;}if(sessionUser!=null)discardRetainedSession();sessionUser=currentUser;profileName.setText(currentUser);profileName.setToolTipText(currentUser);if(!demo)attachments=new com.team.chat.client.file.ClientAttachments(gateway,currentUser,this::attachmentUpdated);directory=new PeopleDirectory(gateway,currentUser,demo);directory.onChange(this::peopleChanged);groupWindow=new GroupChatWindow(this,gateway,currentUser,demo,attachments,directory);friendships=new FriendController(gateway,currentUser,directory,demo,n->{friendsEntry.setIcon(n>0?new UnreadDot(px(14)):null);friendsEntry.setToolTipText(n>0?"有 "+n+" 条好友申请，点击后查看新的朋友":"查看好友列表与新的朋友");},()->requestContacts(null,false));
        friendsWindow=new FriendsWindow(this,directory,friendships,()->knownContacts.values().stream().filter(u->!u.username().equals(currentUser)).toList(),this::openPrivateChat,demo);
        directory.friendActions(peer->{if(groupWindow!=null)groupWindow.setVisible(false);openPrivateChat(peer);toFront();},friendships::send,()->friendships.open(this));fileWindow=new FileTransferWindow(this,gateway,demo);cards.show(root,"main");tell(demo?"演示模式 · 消息不会保存到服务器":"已登录。发送成功仅代表请求已提交，送达状态等待服务端确认。",false);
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
    public void onOnlineUsersChanged(List<UserSummary> users){online=List.copyOf(users);users.forEach(user->profilesLoaded.add(user.username()));if(demo)users.forEach(user->knownContacts.put(user.username(),user));filterUsers();refreshDiscovery();if(demo&&selected==null&&!people.isEmpty())userList.setSelectedIndex(0);refreshHeading();}
    private void filterUsers(){
        String term=search.getText().strip().toLowerCase(Locale.ROOT);String keep=selected;rebuildingPeople=true;people.clear();
        for(String peer:history.keySet())knownContacts.putIfAbsent(peer,new UserSummary(peer,peer,"OFFLINE"));
        var shown=new HashSet<String>();
        for(var original:knownContacts.values()){
            var u=directory!=null&&directory.known(original.username())?directory.person(original.username()):original;
            if(!u.username().equals(currentUser)&&(demo||u.friendship()==FriendState.FRIEND)&&(u.displayName()+u.nickname()+u.username()).toLowerCase(Locale.ROOT).contains(term)){people.addElement(u);shown.add(u.username());}
        }
        if(!term.isEmpty())for(var original:searchResults.values())if(shown.add(original.username()))people.addElement(directory==null?original:directory.person(original.username()));
        countLabel.setText((term.isEmpty()?"我的好友  ":"搜索结果  ")+people.size());
        long friendCount=knownContacts.values().stream().filter(u->!u.username().equals(currentUser)).filter(u->demo||(directory!=null&&directory.person(u.username()).friendship()==FriendState.FRIEND)).count();
        friendsEntry.setText("我的好友  "+friendCount);
        friendsEntry.setToolTipText("我的好友（"+friendCount+"）· 好友列表与新的朋友");
        friendsEntry.getAccessibleContext().setAccessibleName("我的好友，"+friendCount+" 位");
        for(int i=0;i<people.size();i++)if(people.get(i).username().equals(keep)){userList.setSelectedIndex(i);break;}
        rebuildingPeople=false;
    }
    private void select(String user){if(java.util.Objects.equals(selected,user))return;
        if(pageHistory!=null)gateway.cancelHistory(pageHistory.getMessageId());pageHistory=null;browse.latest();
        stickerComposer.clearSticker();if(selected!=null)drafts.put(selected,composer.getText());selected=user;unread.remove(user);composer.setText(drafts.getOrDefault(user,""));refreshHeading();renderMessages();userList.repaint();if(user!=null&&!demo)requestContacts(user,false);}
    private String name(String user){if(directory!=null&&directory.known(user))return directory.name(user);var known=knownContacts.get(user);return known==null?user:known.displayName();}
    private void refreshHeading(){
        boolean available=selected!=null&&online.stream().anyMatch(u->u.username().equals(selected));
        send.setEnabled(selected!=null&&!sendBusy&&connectionState==ClientConnectionState.AUTHENTICATED&&(demo||directory!=null&&directory.person(selected).friendship()==FriendState.FRIEND));
        conversationAvatar.setIcon(ReferenceSkin.avatar(portrait(selected),px(94),false));
        conversationTitle.setText(selected==null?"选择一位伙伴":name(selected));
        conversationTitle.setToolTipText(selected==null?"":"点击查看个人资料与备注");
        boolean connected=available&&connectionState==ClientConnectionState.AUTHENTICATED;
        conversationSubtitle.setText(selected==null?"来信，见字如面":(connected?"● 在线":"● 离线")+(demo||directory!=null&&directory.person(selected).friendship()==FriendState.FRIEND?" · 私人对话":" · 需先添加好友，点击头像查看资料"));
        conversationSubtitle.setForeground(connected?new Color(0x819478):MUTED);
        updateHistoryBar();
    }
    public void onPrivateMessageSent(PrivateMessage message){sendBusy=false;if(message.getReceiver().equals(selected)){stickerComposer.acknowledge(message.getContent());drafts.put(selected,composer.getText());}saveMessage(message);refreshHeading();}
    public void onPrivateMessage(PrivateMessage message){if(message.getSender().equals(currentUser)){serverSaved.add(message.getMessageId());if(attachments!=null)AttachmentReference.parse(message.getContent()).ifPresent(attachments::confirmed);}restoredMessages.remove(message.getMessageId());saveMessage(message);}
    public void onDeliveryPush(DeliveryPushMessage message){observeDeliveryProtocol(message);}
    public void onDeliverySyncResult(DeliverySyncResultMessage message){observeDeliveryProtocol(message);}
    public void onDeliveryAckResult(DeliveryAckResultMessage message){observeDeliveryProtocol(message);}
    private void observeDeliveryProtocol(ChatMessage message){if(deliveryReceipts.observe(message))renderMessages(!browse.browsing());}
    private String deliveryLabel(PrivateMessage message) {
        var reference=AttachmentReference.parse(message.getContent());
        if(reference.isPresent()&&attachments!=null){var update=attachments.state(reference.get().id());
            if(update!=null&&update.upload()&&update.phase()!=com.team.chat.client.file.AttachmentUpdate.Phase.SAVED)return update.phase().label();}
        if(browse.browsing()||restoredMessages.contains(message.getMessageId()))return "历史记录 · 不代表已读";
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
        if(peer.equals(selected))renderMessages(!browse.browsing());filterUsers();userList.repaint();updateHistoryBar();
        if(!demo&&!profilesLoaded.contains(peer))requestContacts(peer,false);
        if(demo&&selected==null&&!outgoing){userList.setSelectedValue(knownContacts.get(peer),true);select(peer);}
    }

    private void renderMessages(){renderMessages(true);}
    private void renderMessages(boolean scrollToEnd){
        var anchor=scrollToEnd?null:ScrollAnchors.capture(messages,messageScroll);String jump=positionJump?browse.highlight():null;positionJump=false;
        int previousScroll=messageScroll.getVerticalScrollBar().getValue();
        messages.removeAll();
        var conversation=history.get(selected);
        List<PrivateMessage> display=browse.browsing()?browse.entries().stream().map(e->new PrivateMessage(e.messageId(),e.sender(),e.receiver(),e.content(),e.timestamp(),ProtocolConstants.PROTOCOL_VERSION,"PENDING")).toList():conversation==null?List.of():List.copyOf(conversation.values());
        if(display.isEmpty()){
            JPanel empty=clearColumn();empty.setBorder(new EmptyBorder(px(45),px(72),px(25),px(20)));
            JLabel art=new JLabel(ReferenceSkin.greeting(px(185)));art.setAlignmentX(0);empty.add(art);gap(empty,px(15));
            JLabel welcome=label(pageHistory!=null?"正在加载聊天记录…":selected==null?"选择联系人，开启一封新信":"和 "+name(selected)+" 打个招呼吧",22,TEXT);
            welcome.setFont(new Font("SimSun",Font.PLAIN,px(28)));empty.add(welcome);gap(empty,px(20));
            if(selected!=null){JButton hello=button("让小狐狸替你打个招呼",false);hello.addActionListener(e->stickerComposer.select(com.team.chat.client.sticker.StickerCatalog.GREETING));empty.add(hello);}
            empty.setAlignmentX(0);messages.add(empty);
        }else{
            String previousSender=null,previousDay=null;
            for(var m:display.stream().sorted(java.util.Comparator.comparingLong(PrivateMessage::getTimestamp).thenComparing(PrivateMessage::getMessageId)).toList()){
                boolean own=m.getSender().equals(currentUser);
                String day=MessageDates.day(m.getTimestamp());
                if(!day.equals(previousDay)){
                    messages.add(MessageDates.separator(m.getTimestamp(),workspaceScale));
                    previousDay=day;previousSender=null;
                }
                boolean sticker=com.team.chat.client.sticker.StickerCatalog.parse(m.getContent()).isPresent();
                boolean continuation=sticker&&m.getSender().equals(previousSender);
                JPanel row=clear(new BorderLayout());row.setAlignmentX(0);
                row.setBorder(new EmptyBorder(0,0,sticker?0:px(8),0));
                row.putClientProperty("messageId",m.getMessageId());
                if(m.getMessageId().equals(browse.highlight()))row.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(new Color(0xAE92BA),2),new EmptyBorder(6,6,6,6)));
                int available=Math.max(px(160),Math.min(px(670),messageScroll.getViewport().getWidth()-px(190)));
                JComponent bubble=AttachmentCards.view(m.getContent(),own,available,workspaceScale,attachments,new AttachmentTarget(MessageType.PRIVATE_CHAT,selected,0));
                bubble.setToolTipText(MessageDates.full(m.getTimestamp())+" · "+(own?deliveryLabel(m):name(m.getSender())));
                JPanel body=clearColumn();body.add(bubble);
                {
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
                    portrait.setToolTipText(name(m.getSender()));if(directory!=null)directory.link(portrait,m.getSender());avatar=portrait;
                }
                cluster.add(avatar,own?BorderLayout.EAST:BorderLayout.WEST);cluster.add(body);
                row.add(cluster,own?BorderLayout.EAST:BorderLayout.WEST);
                row.setMaximumSize(new Dimension(Integer.MAX_VALUE,row.getPreferredSize().height));messages.add(row);
                previousSender=m.getSender();
            }
        }
        messages.add(Box.createVerticalGlue());messages.revalidate();messages.repaint();
        SwingUtilities.invokeLater(()->{if(jump!=null)ScrollAnchors.jump(messages,messageScroll,jump);else if(scrollToEnd)messageScroll.getVerticalScrollBar().setValue(messageScroll.getVerticalScrollBar().getMaximum());else if(!ScrollAnchors.restore(messages,messageScroll,anchor))messageScroll.getVerticalScrollBar().setValue(previousScroll);});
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
        boolean selectedPrivate=update.target().type()==MessageType.PRIVATE_CHAT&&Objects.equals(selected,update.target().peer());
        boolean added=false;
        if(update.upload()&&selectedPrivate&&update.phase()==com.team.chat.client.file.AttachmentUpdate.Phase.PREPARING&&browse.browsing())returnLatest();
        if(update.reference()!=null&&update.upload()){
            if(update.target().type()==MessageType.PRIVATE_CHAT){
                String peer=update.target().peer();var conversation=history.get(peer);
                added=conversation==null||!conversation.containsKey(update.reference().id());
                if(added){
                    if(selectedPrivate&&browse.browsing())returnLatest();
                    saveMessage(new PrivateMessage(update.reference().id(),currentUser,peer,update.reference().token(),update.started(),ProtocolConstants.PROTOCOL_VERSION,"PENDING"));
                }
            }
        }
        if(selectedPrivate)renderMessages(added);
        if(groupWindow!=null&&update.target().type()==MessageType.GROUP_CHAT){
            if(update.upload())groupWindow.attachmentUpdated(update);else groupWindow.attachmentsChanged(update.target().groupId());
        }
        if(historyWindow!=null)historyWindow.attachmentsChanged();
        tell(update.detail(),update.phase()==com.team.chat.client.file.AttachmentUpdate.Phase.FAILED);
    }
    public void onFileRequest(FileMessage message){if(fileWindow!=null)fileWindow.showFor(null);tell("收到文件邀请，请在文件传输窗口选择接受或拒绝",false);}
    public void onFileProgress(String id,long done,long total){ }
    public void onError(ResultMessage error){finishAuth();sendBusy=false;refreshHeading();String text=error.getCode()==ErrorCode.UNSUPPORTED_MESSAGE?"服务器尚未接入此功能；可切换演示模式体验界面":error.getMessage();loginNotice.setText(text);tell(text,true);}
    public void onServerEndpoint(String address,int serverPort){if(!demo){host.setText(address);port.setText(String.valueOf(serverPort));}}
    public void onReconnectScheduled(int attempt,long delayMillis){String text="连接中断，第 "+attempt+" 次自动重连将在 "+Math.max(1,(delayMillis+999)/1000)+" 秒后进行；可在“更多”停止";status.setText(text);tell(text,false);}
    public void onSessionResumed(){
        if(sessionUser==null||!sessionUser.equals(currentUser)||groupWindow==null)return;
        sendBusy=false;contactLoads.clear();requestContacts(null,false);if(selected!=null)requestContacts(selected,false);
        if(deliveryReceiver!=null)deliveryReceiver.close();deliveryReceiver=new DeliveryReceiver(gateway,currentUser,this::acceptDelivery,groupWindow::applyDeliveryGroups,text->tell(text,false));
        searchChanged();refreshHeading();tell("连接与登录已恢复，正在补收离线消息；未确认的消息和文件不会自动重发",false);
    }
    public void onSessionRecoveryFailed(String reason){showRecoveryLogin(reason);}
    private void showRecoveryLogin(String reason){
        finishAuth();password.setText("");if(sessionUser!=null){currentUser=sessionUser;account.setText(sessionUser);}
        if(groupWindow!=null)groupWindow.setVisible(false);if(fileWindow!=null)fileWindow.setVisible(false);if(discoveryWindow!=null)discoveryWindow.setVisible(false);if(friendsWindow!=null)friendsWindow.setVisible(false);
        cards.show(root,"login");loginNotice.setText(reason);password.requestFocusInWindow();
    }
    private void discardRetainedSession(){
        if(friendsWindow!=null){friendsWindow.dispose();friendsWindow=null;}
        if(deliveryReceiver!=null){deliveryReceiver.close();deliveryReceiver=null;}
        if(groupWindow!=null){groupWindow.dispose();groupWindow=null;}if(friendships!=null){friendships.close();friendships=null;}
        if(directory!=null){directory.close();directory=null;}if(attachments!=null){attachments.close();attachments=null;}
        if(fileWindow!=null){fileWindow.dispose();fileWindow=null;}if(historyQuery!=null){historyQuery.dispose();historyQuery=null;}
        if(historyWindow!=null){historyWindow.dispose();historyWindow=null;}if(discoveryWindow!=null){discoveryWindow.dispose();discoveryWindow=null;}
        history.clear();drafts.clear();unread.clear();knownContacts.clear();profilesLoaded.clear();historyLoaded.clear();contactLoads.clear();searchResults.clear();restoredMessages.clear();serverSaved.clear();
        searchDelay.stop();searchNext=null;online=List.of();discoveryModel.clear();search.setText("");deliveryInbox.clear();deliveryReceipts.clear();conversationRead.clear();browse.latest();pageHistory=null;selected=null;stickerComposer.clearSticker();composer.setText("");groupUnread=false;updateGroupBadge();sessionUser=null;
    }
    public void onDisconnected(Throwable cause){
        finishAuth();sendBusy=false;online=List.of();contactLoads.clear();searchDelay.stop();
        if(pageHistory!=null)gateway.cancelHistory(pageHistory.getMessageId());pageHistory=null;
        if(historyQuery!=null){historyQuery.dispose();historyQuery=null;}
        if(deliveryReceiver!=null){deliveryReceiver.close();deliveryReceiver=null;}
        if(directory!=null)directory.onDisconnected(cause);if(friendships!=null)friendships.onDisconnected(cause);if(groupWindow!=null)groupWindow.onDisconnected(cause);
        if(attachments!=null)attachments.connectionLost();
        filterUsers();refreshHeading();String text=connectionState==ClientConnectionState.RECONNECTING?"连接中断，正在自动重连；草稿保留，暂时不能发送":cause==null?"连接已结束；可在更多中重新登录":"连接中断，请重新登录";
        loginNotice.setText(text);tell(text,true);
    }

    private final class UserRenderer implements ListCellRenderer<UserSummary>{
        public Component getListCellRendererComponent(JList<? extends UserSummary> list,UserSummary u,int index,boolean chosen,boolean focus){
            JPanel row=new JPanel(new BorderLayout(px(15),0)){
                @Override protected void paintComponent(Graphics graphics){
                    if(chosen){Graphics2D g=ReferenceSkin.quality(graphics);ReferenceSkin.surface(g,2,getWidth(),getHeight());g.dispose();}
                }
            };row.setOpaque(false);row.setBorder(new EmptyBorder(px(10),px(12),px(5),px(15)));
            row.add(new JLabel(ReferenceSkin.avatar(portrait(u.username()),px(82),false)),BorderLayout.WEST);
            // Reserve the right-hand timestamp first; only the name/preview may shrink.
            JPanel text=clear(new BorderLayout(0,px(7)));JPanel first=clear(new BorderLayout(px(6),0));
            JLabel nick=label(name(u.username()),18,new Color(0xFBF5F0));nick.putClientProperty("html.disable",true);nick.setFont(new Font("SimSun",Font.BOLD,px(31)));first.add(nick);
            var records=history.get(u.username());PrivateMessage last=records==null?null:records.values().stream().max(java.util.Comparator.comparingLong(PrivateMessage::getTimestamp).thenComparing(PrivateMessage::getMessageId)).orElse(null);
            String stamp="";
            if(last!=null){
                var date=Instant.ofEpochMilli(last.getTimestamp()).atZone(ZoneId.systemDefault());
                stamp=date.toLocalDate().equals(LocalDate.now())?date.format(DateTimeFormatter.ofPattern("HH:mm")):
                    date.toLocalDate().equals(LocalDate.now().minusDays(1))?"昨天":date.format(DateTimeFormatter.ofPattern("E",Locale.CHINA));
            }
            JLabel time=label(stamp,11,new Color(0xD2C7DF));time.setFont(font(Font.PLAIN,px(17)));first.add(time,BorderLayout.EAST);
            first.setPreferredSize(new Dimension(0,px(43)));
            text.add(first,BorderLayout.NORTH);
            PrivateMessage preview=last;
            if(last!=null&&gateway instanceof MockChatGateway mock&&mock.isSampleMessage(last.getMessageId())&&com.team.chat.client.sticker.StickerCatalog.parse(last.getContent()).isPresent()){
                for(var message:records.values())if(com.team.chat.client.sticker.StickerCatalog.parse(message.getContent()).isEmpty())preview=message;
            }
            boolean isOnline=online.stream().anyMatch(person->person.username().equals(u.username()));
            String summary=preview==null?(!isOnline?"离线 · 可留言":("BUSY".equals(u.status())?"忙碌 · 稍后回复":"在线 · "+u.username())):
                    AttachmentReference.parse(preview.getContent()).map(ref->"[附件] "+ref.name()).orElse(com.team.chat.client.sticker.StickerCatalog.summary(preview.getContent())).replace('\n',' ');
            boolean searching=!search.getText().isBlank();
            if(searching)summary=(u.friendship()==FriendState.FRIEND?"好友 · ":"用户 · ")+u.username();
            if(!searching&&summary.length()>12)summary=summary.substring(0,12)+"…";
            row.setToolTipText("昵称："+u.nickname()+" · 账号："+u.username());
            JLabel snippet=label(summary,12,new Color(0xD8D0E2));snippet.setFont(new Font("SimSun",Font.PLAIN,px(22)));
            snippet.setVerticalAlignment(SwingConstants.TOP);text.add(snippet,BorderLayout.CENTER);
            row.add(text);int n=unread.getOrDefault(u.username(),0);
            boolean hasUnread=n>0||conversationRead.unread(u.username());
            if(hasUnread){time.setIcon(new UnreadDot(px(14)));time.setIconTextGap(px(8));time.setToolTipText("有未读消息，打开会话后清除");row.setToolTipText("有未读消息，打开会话后清除");}
            row.getAccessibleContext().setAccessibleName(name(u.username())+"，"+summary+(hasUnread?"，有未读消息":""));
            return row;
        }
    }
}
