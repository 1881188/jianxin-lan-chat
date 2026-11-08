package com.team.chat.client.ui;

import com.team.chat.common.model.UserSummary;
import com.team.chat.common.protocol.FriendState;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.*;
import java.util.*;
import java.util.List;
import java.util.function.*;
import javax.swing.*;
import javax.swing.event.*;
import javax.swing.border.EmptyBorder;
import static com.team.chat.client.ui.ChatTheme.*;

/** The address book and incoming invitations share one paper window. */
final class FriendsWindow extends JDialog {
    private final PeopleDirectory directory;
    private final FriendController controller;
    private final Supplier<? extends Collection<UserSummary>> source;
    private final Consumer<String> goChat;
    private final boolean demo;
    private final JPanel paper=new PaperPanel();
    private final JPanel rows=clearColumn();
    private final JScrollPane scrolling=scroll(rows);
    private final JPanel invitations;
    private final JLabel title=plain("我的好友",44,TEXT),subtitle=plain("让每一封来信，都有熟悉的名字",25,new Color(0x7D907A));
    private final JLabel total=plain(" ",23,new Color(0x7D907A));
    private final JButton friendsTab=tab("好友列表"),requestTab=tab("新的朋友"),close=button("×",false);
    private final JTextField search=new JTextField(){
        protected void paintComponent(Graphics graphics){super.paintComponent(graphics);if(getText().isEmpty()){
            Graphics2D g=ReferenceSkin.quality(graphics);g.setFont(getFont());g.setColor(new Color(0x77747E));
            g.drawString("搜索好友昵称、账号或备注",px(57),getHeight()/2+g.getFontMetrics().getAscent()/2-px(3));g.dispose();}}
    };
    private boolean requests,disposed;
    private double scale=1;
    private final Runnable directoryListener=this::refresh;

    FriendsWindow(Window owner,PeopleDirectory directory,FriendController controller,
                  Supplier<? extends Collection<UserSummary>> source,Consumer<String> goChat,boolean demo){
        super(owner,"我的好友",Dialog.ModalityType.MODELESS);
        this.directory=Objects.requireNonNull(directory);this.controller=Objects.requireNonNull(controller);
        this.source=Objects.requireNonNull(source);this.goChat=Objects.requireNonNull(goChat);this.demo=demo;
        setUndecorated(true);setBackground(new Color(0,0,0,0));setDefaultCloseOperation(HIDE_ON_CLOSE);
        setContentPane(paper);paper.setLayout(null);paper.setOpaque(false);
        total.setHorizontalAlignment(SwingConstants.CENTER);
        for(JComponent item:List.of(title,subtitle,total,friendsTab,requestTab,close,search,scrolling))paper.add(item);
        close.setIcon(null);close.setBorder(new EmptyBorder(0,0,4,0));
        close.setToolTipText("关闭好友列表（Esc）");close.addActionListener(e->setVisible(false));
        search.setOpaque(false);search.setForeground(TEXT);search.setCaretColor(TEXT);search.setSelectionColor(PALE);
        search.setToolTipText("搜索已添加好友的昵称、账号或个人备注");search.getAccessibleContext().setAccessibleName("搜索好友昵称、账号或备注");
        search.getDocument().addDocumentListener(new DocumentListener(){public void insertUpdate(DocumentEvent e){refresh();}public void removeUpdate(DocumentEvent e){refresh();}public void changedUpdate(DocumentEvent e){refresh();}});
        scrolling.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scrolling.getViewport().setOpaque(false);rows.setOpaque(false);
        invitations=controller.requestsPanel(this);paper.add(invitations);invitations.setVisible(false);
        friendsTab.addActionListener(e->select(false));requestTab.addActionListener(e->select(true));
        var drag=new MouseAdapter(){private Point start;public void mousePressed(MouseEvent e){start=e.getLocationOnScreen();}public void mouseDragged(MouseEvent e){if(start!=null){Point next=e.getLocationOnScreen();setLocation(getX()+next.x-start.x,getY()+next.y-start.y);start=next;}}};
        title.addMouseListener(drag);title.addMouseMotionListener(drag);
        paper.addComponentListener(new ComponentAdapter(){public void componentResized(ComponentEvent e){layoutPaper();}});
        PaperDialogSupport.install(this);directory.onChange(directoryListener);controller.bind(this);
        setSize(1056,790);layoutPaper();refresh();
    }
    void open(boolean showRequests){
        if(disposed)return;
        if(!isVisible()){
            Rectangle bounds=getOwner().getBounds();double factor=Math.min(bounds.width/1536.,bounds.height/1024.);
            factor=Math.max(.65,Math.min(1.3,factor));setSize((int)Math.round(1056*factor),(int)Math.round(790*factor));
            setLocation(bounds.x+(int)(bounds.width*.26),bounds.y+(int)(bounds.height*.10));
            Rectangle screen=getGraphicsConfiguration().getBounds();setLocation(Math.max(screen.x,Math.min(getX(),screen.x+screen.width-getWidth())),Math.max(screen.y,Math.min(getY(),screen.y+screen.height-getHeight())));
        }
        select(showRequests);refresh();setVisible(true);toFront();if(showRequests)controller.refresh();
    }
    private void select(boolean value){requests=value;scrolling.setVisible(!value);search.setVisible(!value);invitations.setVisible(value);total.setVisible(!value);friendsTab.repaint();requestTab.repaint();paper.repaint();if(value)controller.refresh();}
    void refresh(){
        if(disposed)return;
        var candidates=new ArrayList<UserSummary>();
        for(var item:source.get())candidates.add(directory.known(item.username())?directory.person(item.username()):item);
        List<UserSummary> all=matching(candidates,"",demo),visible=matching(candidates,search.getText(),demo);
        friendsTab.setText("好友列表  "+all.size());requestTab.setText("新的朋友"+(controller.incomingCount()>0?"  "+controller.incomingCount():""));
        requestTab.getAccessibleContext().setAccessibleName("新的朋友，"+controller.incomingCount()+" 条待处理申请");
        int position=scrolling.getVerticalScrollBar().getValue();rows.removeAll();
        for(var person:visible)rows.add(new FriendRow(person));
        if(visible.isEmpty()){
            JLabel empty=plain(all.isEmpty()?"还没有好友，去在线用户中认识新朋友吧":"没有找到匹配的好友",22,MUTED);
            empty.setHorizontalAlignment(SwingConstants.CENTER);empty.setAlignmentX(.5f);empty.setBorder(new EmptyBorder(px(45),px(12),px(45),px(12)));rows.add(empty);
        }
        long online=all.stream().filter(FriendsWindow::online).count();
        total.setText("共 "+all.size()+" 位好友  ·  "+online+" 位在线"+(search.getText().isBlank()?"":"  ·  找到 "+visible.size()+" 位"));
        rows.revalidate();rows.repaint();SwingUtilities.invokeLater(()->scrolling.getVerticalScrollBar().setValue(position));
    }
    /** Personal remarks are searchable without widening the list to non-friends. */
    static List<UserSummary> matching(Collection<UserSummary> candidates,String query,boolean demo){
        String term=query.strip().toLowerCase(Locale.ROOT);Map<String,UserSummary> result=new LinkedHashMap<>();
        for(var person:candidates){
            if(!demo&&person.friendship()!=FriendState.FRIEND)continue;
            String searchable=person.nickname()+"\n"+person.username()+"\n"+(person.remark()==null?"":person.remark());
            if(searchable.toLowerCase(Locale.ROOT).contains(term))result.put(person.username(),person);
        }
        return List.copyOf(result.values());
    }
    static boolean online(UserSummary person){return "ONLINE".equalsIgnoreCase(person.status())||"BUSY".equalsIgnoreCase(person.status());}
    @Override public void dispose(){if(!disposed){disposed=true;directory.removeChange(directoryListener);}super.dispose();}
    private int px(double value){return Math.max(1,(int)Math.round(value*scale));}
    private void put(Component component,int x,int y,int w,int h){component.setBounds(px(x),px(y),px(w),px(h));}
    private void layoutPaper(){
        scale=Math.min(paper.getWidth()/1056.,paper.getHeight()/790.);if(scale<=0)scale=1;
        put(title,59,33,720,59);put(subtitle,60,90,790,39);put(close,986,23,48,46);
        put(friendsTab,49,153,229,57);put(requestTab,299,153,232,57);
        put(search,43,223,980,53);put(scrolling,43,289,980,413);put(invitations,45,228,978,490);put(total,48,725,975,43);
        title.setFont(hand(Font.BOLD,px(44)));subtitle.setFont(hand(Font.PLAIN,px(25)));total.setFont(hand(Font.PLAIN,px(23)));
        friendsTab.setFont(hand(Font.BOLD,px(29)));requestTab.setFont(hand(Font.BOLD,px(29)));close.setFont(font(Font.PLAIN,px(30)));
        search.setFont(hand(Font.PLAIN,px(25)));search.setBorder(new EmptyBorder(px(2),px(57),px(2),px(16)));
        refresh();paper.repaint();
    }
    private static JLabel plain(String text,int size,Color color){JLabel result=new JLabel(text);result.setForeground(color);result.setFont(hand(Font.PLAIN,size));result.putClientProperty("html.disable",true);return result;}
    private JButton tab(String text){
        JButton result=new JButton(text){protected void paintComponent(Graphics graphics){
            if((this==friendsTab&&!requests)||(this==requestTab&&requests)){
                Graphics2D g=ReferenceSkin.quality(graphics);ReferenceSkin.surface(g,2,getWidth(),getHeight());g.dispose();
            }else if(getModel().isRollover()){Graphics2D g=ReferenceSkin.quality(graphics);g.setColor(new Color(255,255,255,75));g.fillRoundRect(3,3,getWidth()-6,getHeight()-8,14,14);g.dispose();}
            super.paintComponent(graphics);
        }};
        result.setForeground(TEXT);result.setOpaque(false);result.setContentAreaFilled(false);result.setBorderPainted(false);result.setFocusPainted(false);result.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));ButtonInteraction.install(result);return result;
    }
    private final class FriendRow extends JPanel {
        FriendRow(UserSummary person){
            setLayout(null);setOpaque(false);setPreferredSize(new Dimension(px(965),px(103)));setMaximumSize(new Dimension(Integer.MAX_VALUE,px(103)));setMinimumSize(new Dimension(0,px(103)));
            JLabel avatar=new JLabel(directory.avatar(person.username(),px(83),false)),name=plain(person.displayName(),px(30),TEXT);name.setToolTipText(person.displayName());
            JLabel account=plain("@"+person.username(),px(20),new Color(0x8A7D99));account.setFont(font(Font.PLAIN,px(19)));account.setToolTipText(person.username());
            boolean online=online(person);JLabel state=plain("● "+("BUSY".equalsIgnoreCase(person.status())?"忙碌":online?"在线":"离线"),px(22),new Color(online?0x7E9679:0x96918F));
            JLabel remark=plain(person.remark()==null?"":"│ 备注："+person.remark(),px(21),new Color(0x77716D));remark.setToolTipText(person.remark());
            JButton profile=new JButton("查看资料");profile.setFont(hand(Font.PLAIN,px(22)));profile.setForeground(TEXT);profile.setBorder(new EmptyBorder(0,0,0,0));profile.setContentAreaFilled(false);profile.setBorderPainted(false);profile.setFocusPainted(false);profile.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));ButtonInteraction.install(profile);
            profile.addActionListener(e->directory.profile(FriendsWindow.this,person.username()));
            JButton chat=button("去聊天",false);chat.setIcon(null);chat.setFont(hand(Font.PLAIN,px(25)));chat.setBorder(new EmptyBorder(0,0,px(4),0));
            chat.addActionListener(e->{FriendsWindow.this.setVisible(false);goChat.accept(person.username());});
            for(JComponent component:List.of(avatar,name,account,state,remark,profile,chat))add(component);
            put(avatar,13,9,83,83);put(name,124,9,470,40);put(account,125,53,146,30);put(state,269,53,97,30);put(remark,365,53,300,30);put(profile,682,24,115,48);put(chat,821,20,154,56);
        }
        @Override protected void paintComponent(Graphics graphics){super.paintComponent(graphics);Graphics2D g=ReferenceSkin.quality(graphics);g.setColor(new Color(194,154,128,130));g.drawLine(px(2),getHeight()-2,getWidth()-px(4),getHeight()-2);g.setColor(new Color(255,255,255,150));g.drawLine(px(2),getHeight()-1,getWidth()-px(4),getHeight()-1);g.dispose();}
    }
    private final class PaperPanel extends JPanel {
        @Override protected void paintComponent(Graphics graphics){
            Graphics2D g=ReferenceSkin.quality(graphics);int w=getWidth(),h=getHeight();
            g.setColor(new Color(32,24,28,24));for(int i=7;i>=1;i--)g.fillRoundRect(i/2,i,w-2-i,h-i-1,px(36),px(36));
            Shape face=new RoundRectangle2D.Double(2,2,w-7,h-9,px(32),px(32));g.clip(face);ReferenceSkin.paperTexture(g,w,h);
            g.setColor(new Color(255,255,255,80));g.fill(face);
            g.setColor(new Color(178,165,194,60));Path2D hills=new Path2D.Double();hills.moveTo(0,h-px(51));hills.curveTo(w*.12,h-px(83),w*.19,h+px(17),w*.35,h);hills.curveTo(w*.58,h-px(8),w*.76,h-px(59),w,h-px(42));hills.lineTo(w,h);hills.lineTo(0,h);hills.closePath();g.fill(hills);
            g.setColor(new Color(217,153,116,26));g.fillOval(-px(75),h-px(56),px(370),px(160));
            PostalArt.postmark(g,px(838),px(29),px(105),.14f);
            g.setColor(new Color(162,115,91,78));g.drawLine(px(44),px(138),w-px(40),px(138));g.setColor(new Color(255,255,255,180));g.drawLine(px(44),px(136),w-px(40),px(136));
            if(!requests){g.setColor(new Color(255,255,255,45));g.fillRoundRect(px(43),px(223),px(980),px(53),px(50),px(50));g.setColor(new Color(173,151,135,170));g.drawRoundRect(px(43),px(223),px(980),px(53),px(50),px(50));g.setColor(TEXT);g.setStroke(new BasicStroke(Math.max(1f,(float)(2*scale))));g.drawOval(px(68),px(238),px(17),px(17));g.drawLine(px(83),px(252),px(92),px(261));}
            g.setClip(null);g.setColor(new Color(255,250,238));g.setStroke(new BasicStroke(Math.max(1f,(float)(2*scale))));g.draw(new RoundRectangle2D.Double(3,3,w-9,h-11,px(32),px(32)));g.dispose();
        }
    }
}
