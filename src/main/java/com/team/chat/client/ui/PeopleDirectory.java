package com.team.chat.client.ui;

import com.team.chat.client.network.*;
import com.team.chat.common.model.*;
import com.team.chat.common.protocol.ContactAction;
import com.team.chat.common.protocol.FriendState;
import java.awt.*;
import java.awt.event.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import static com.team.chat.client.ui.ChatTheme.*;

/** Viewer-owned public names/remarks. Only authenticated personalized responses may replace a remark. */
final class PeopleDirectory implements ClientEventListener,AutoCloseable {
    private record Pending(ContactRequestMessage request,Consumer<UserSummary> done){}
    private final ChatGateway gateway;private final String self;private final boolean demo;
    private final Map<String,UserSummary> people=new HashMap<>();
    private final Set<String> personalLoaded=new HashSet<>(),queued=new LinkedHashSet<>();
    private final Map<String,Pending> pending=new HashMap<>();
    private final List<Runnable> listeners=new CopyOnWriteArrayList<>();private final List<Window> windows=new ArrayList<>();
    private final javax.swing.Timer retry=new javax.swing.Timer(500,e->drain());
    private boolean closed,connected=true;
    private Consumer<String> goChat=ignored->{},addFriend=ignored->{};private Runnable invitations=()->{};
    PeopleDirectory(ChatGateway gateway,String self,boolean demo){this.gateway=gateway;this.self=self;this.demo=demo;retry.setRepeats(false);gateway.addListener(this);}
    void onChange(Runnable listener){listeners.add(listener);}void removeChange(Runnable listener){listeners.remove(listener);}
    private void changed(){listeners.forEach(Runnable::run);}
    UserSummary person(String user){return people.getOrDefault(user,new UserSummary(user,user,"OFFLINE"));}
    boolean known(String user){return people.containsKey(user);}
    void friendActions(Consumer<String> goChat,Consumer<String> addFriend,Runnable invitations){this.goChat=goChat;this.addFriend=addFriend;this.invitations=invitations;}
    void invalidate(Collection<String> users){personalLoaded.removeAll(users);ensure(users);}
    String name(String user){return user==null?"":person(user).displayName();}
    void accept(Collection<UserSummary> summaries,boolean personalized){
        for(var summary:summaries){var previous=people.get(summary.username());
            String remark=personalized?summary.remark():previous==null?summary.remark():previous.remark();
            people.put(summary.username(),new UserSummary(summary.username(),summary.nickname(),summary.status(),remark,
                    personalized?summary.friendship():previous==null?summary.friendship():previous.friendship()));
            if(personalized)personalLoaded.add(summary.username());
        }changed();
    }
    void ensure(Collection<String> users){if(demo||closed||!connected)return;for(String user:users)if(!personalLoaded.contains(user)&&pending.values().stream().noneMatch(p->user.equals(p.request().getPeer()))&&queued.size()<500)queued.add(user);drain();}
    private void drain(){
        if(closed||!connected)return;
        while(pending.size()<3&&!queued.isEmpty()){
            String user=queued.iterator().next();queued.remove(user);
            if(!send(ContactRequestMessage.profile(self,user),ignored->{})){queued.add(user);retry.restart();break;}
        }
    }
    private boolean send(ContactRequestMessage request,Consumer<UserSummary> done){
        pending.put(request.getMessageId(),new Pending(request,done));
        try{gateway.requestContacts(request);return true;}catch(RuntimeException failure){pending.remove(request.getMessageId());return false;}
    }
    public void onContactResult(ContactResultMessage result){
        var call=pending.remove(result.getRequestId());if(call==null||closed)return;
        if(result.isSuccess()){
            accept(result.getContacts(),true);call.done().accept(result.getContacts().get(0));
        }else if(call.request().getAction()==ContactAction.SET_REMARK){JOptionPane.showMessageDialog(null,result.getMessage(),"备注未保存",JOptionPane.INFORMATION_MESSAGE);}
        drain();
    }
    Icon avatar(String user,int size,boolean own){int index;
        if("zhangsan".equals(user))index=0;else if("lisi".equals(user))index=1;else if("wangwu".equals(user))index=2;
        else if("zhigeng".equals(user)||self.equals(user))index=3;else index=Math.floorMod(user.hashCode(),4);
        return ReferenceSkin.avatar(index,size,own);
    }
    void link(JComponent component,String user){
        component.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));component.setToolTipText("查看资料与个人备注");component.setFocusable(true);
        component.addMouseListener(new MouseAdapter(){public void mouseClicked(MouseEvent e){profile(component,user);}});
        component.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER,0),"profile");component.getActionMap().put("profile",new AbstractAction(){public void actionPerformed(ActionEvent e){profile(component,user);}});
    }
    void profile(Component parent,String user){
        Window owner=parent instanceof Window window?window:SwingUtilities.getWindowAncestor(parent);
        var dialog=new JDialog(owner,self.equals(user)?"我的资料":"联系人资料",Dialog.ModalityType.MODELESS);
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);var body=PostalArt.sheet(new BorderLayout(18,12),false);body.setBorder(new EmptyBorder(24,26,24,26));
        var picture=new JLabel(avatar(user,82,self.equals(user)));body.add(picture,BorderLayout.WEST);
        var fields=clearColumn();JLabel title=label(name(user),21,TEXT),nickname=label("昵称："+person(user).nickname(),13,MUTED),account=label("账号："+user,13,MUTED);
        for(JLabel label:List.of(title,nickname,account)){label.putClientProperty("html.disable",true);fields.add(label);gap(fields,10);}
        var remark=input(person(user).remark()==null?"":person(user).remark());JButton save=button("保存备注",false),clear=button("清空备注",false),relationship=button("加好友",true);
        if(!self.equals(user)){
            fields.add(label("我的备注（仅自己可见，最多 40 字）",12,MUTED));gap(fields,6);fields.add(remark);gap(fields,10);
            var actions=clear(new FlowLayout(FlowLayout.LEFT,8,0));actions.add(save);actions.add(clear);actions.add(relationship);fields.add(actions);
            Consumer<String> update=value->{
                if(value.strip().length()>40){JOptionPane.showMessageDialog(dialog,"备注最多 40 字");return;}
                if(demo){accept(List.of(new UserSummary(user,person(user).nickname(),person(user).status(),value.strip().isEmpty()?null:value.strip())),true);return;}
                if(!send(ContactRequestMessage.remark(self,user,value.strip()),p->{remark.setText(p.remark()==null?"":p.remark());}))JOptionPane.showMessageDialog(dialog,"暂未保存，请稍后重试");
            };
            save.addActionListener(e->update.accept(remark.getText()));clear.addActionListener(e->update.accept(""));
            remark.addActionListener(e->save.doClick());
            relationship.addActionListener(e->{
                var state=person(user).friendship();if(demo||state==FriendState.FRIEND){dialog.dispose();goChat.accept(user);}
                else if(state==FriendState.INCOMING)invitations.run();else if(state==FriendState.NONE)addFriend.accept(user);
            });
        }
        Runnable refresh=()->{var person=person(user);title.setText(person.displayName());nickname.setText("昵称："+person.nickname());if(!remark.isFocusOwner())remark.setText(person.remark()==null?"":person.remark());
            relationship.setText(demo||person.friendship()==FriendState.FRIEND?"去聊天":switch(person.friendship()){case NONE->"加好友";case OUTGOING->"申请已发送";case INCOMING->"处理申请";case FRIEND->"去聊天";});relationship.setEnabled(demo||person.friendship()!=FriendState.OUTGOING);
        };
        refresh.run();
        onChange(refresh);dialog.addWindowListener(new WindowAdapter(){public void windowClosed(WindowEvent e){removeChange(refresh);windows.remove(dialog);}});
        body.add(fields);dialog.setContentPane(body);dialog.pack();dialog.setMinimumSize(new Dimension(470,self.equals(user)?190:300));dialog.setLocationRelativeTo(parent);windows.add(dialog);dialog.setVisible(true);
        if(!demo&&!send(ContactRequestMessage.profile(self,user),ignored->refresh.run()))ensure(List.of(user));
    }
    public void onSessionResumed(){if(closed)return;connected=true;personalLoaded.clear();ensure(List.copyOf(people.keySet()));}
    public void onDisconnected(Throwable cause){connected=false;retry.stop();for(var request:pending.values())gateway.cancelContacts(request.request().getMessageId());pending.clear();queued.clear();List.copyOf(windows).forEach(Window::dispose);}
    public void close(){closed=true;onDisconnected(null);gateway.removeListener(this);listeners.clear();}
    public void onRegisterResult(ResultMessage r){}public void onLoginResult(ResultMessage r){}public void onPrivateMessage(PrivateMessage m){}public void onGroupMessage(GroupMessage m){}
    public void onOnlineUsersChanged(List<UserSummary> users){accept(users,false);ensure(users.stream().map(UserSummary::username).toList());}
    public void onFileRequest(FileMessage m){}public void onFileProgress(String id,long done,long total){}public void onError(ResultMessage r){}
}
