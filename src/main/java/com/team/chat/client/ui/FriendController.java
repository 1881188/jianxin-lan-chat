package com.team.chat.client.ui;

import com.team.chat.client.network.*;
import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import java.awt.*;
import java.util.*;
import java.util.List;
import java.util.function.IntConsumer;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import static com.team.chat.client.ui.ChatTheme.*;

/** Authenticated friend requests are separate from contact discovery and message read receipts. */
final class FriendController implements ClientEventListener,AutoCloseable {
    private final ChatGateway gateway;private final String self;private final PeopleDirectory directory;private final boolean demo;
    private final IntConsumer badge;private final Runnable changed;private final Map<String,FriendRequestMessage> pending=new HashMap<>();
    private final List<FriendInvitation> invitations=new ArrayList<>();private final javax.swing.Timer timer=new javax.swing.Timer(5000,e->refresh());
    private final DefaultListModel<FriendInvitation> model=new DefaultListModel<>();private final JList<FriendInvitation> list=new JList<>(model);
    private JDialog dialog;private FriendsWindow friendsWindow;private JPanel requestPanel;private Window requestOwner;
    private final JLabel status=label(" ",14,MUTED);private final JButton accept=button("同意",true),reject=button("拒绝",false);private boolean closed,connected=true;
    FriendController(ChatGateway gateway,String self,PeopleDirectory directory,boolean demo,IntConsumer badge,Runnable changed){
        this.gateway=gateway;this.self=self;this.directory=directory;this.demo=demo;this.badge=badge;this.changed=changed;gateway.addListener(this);if(!demo){timer.start();refresh();}
    }
    void send(String peer){request(new FriendRequestMessage(self,FriendAction.SEND,peer,null));}
    private Component feedbackOwner(){return friendsWindow!=null&&friendsWindow.isVisible()?friendsWindow:dialog;}
    private void request(FriendRequestMessage request){
        if(closed||demo||!connected)return;pending.put(request.getMessageId(),request);
        try{gateway.requestFriend(request);status.setText("正在等待确认…");}catch(RuntimeException failure){pending.remove(request.getMessageId());status.setText("暂未完成，请稍后重试");if(request.getAction()!=FriendAction.LIST)JOptionPane.showMessageDialog(feedbackOwner(),"好友操作暂未完成，请刷新确认");}
        updateActions();
    }
    void refresh(){if(closed||demo||!connected||pending.values().stream().anyMatch(r->r.getAction()==FriendAction.LIST))return;request(new FriendRequestMessage(self,FriendAction.LIST,null,null));}
    public void onFriendResult(FriendResultMessage result){
        var request=pending.remove(result.getRequestId());if(request==null||closed)return;
        status.setText(result.getMessage());if(!result.isSuccess()){if(request.getAction()!=FriendAction.LIST)JOptionPane.showMessageDialog(feedbackOwner(),result.getMessage());updateActions();return;}
        var affected=new HashSet<String>();if(request.getPeer()!=null)affected.add(request.getPeer());
        if(result.getAction()==FriendAction.LIST){
            var old=invitations.stream().map(FriendInvitation::id).collect(java.util.stream.Collectors.toSet());var next=result.getInvitations().stream().map(FriendInvitation::id).collect(java.util.stream.Collectors.toSet());
            if(!old.equals(next)){for(var invitation:invitations){affected.add(invitation.sender().username());affected.add(invitation.receiver().username());}for(var invitation:result.getInvitations()){affected.add(invitation.sender().username());affected.add(invitation.receiver().username());}}
            String selected=list.getSelectedValue()==null?null:list.getSelectedValue().id();
            invitations.clear();invitations.addAll(result.getInvitations());model.clear();invitations.forEach(model::addElement);
            for(int i=0;i<model.size();i++)if(model.get(i).id().equals(selected)){list.setSelectedIndex(i);break;}
            badge.accept(incomingCount());
        }
        for(var invitation:result.getInvitations()){directory.accept(List.of(invitation.sender(),invitation.receiver()),true);if(result.getAction()!=FriendAction.LIST){affected.add(invitation.sender().username());affected.add(invitation.receiver().username());}}
        affected.remove(self);if(!affected.isEmpty()){directory.invalidate(affected);changed.run();}
        if(result.getAction()!=FriendAction.LIST)refresh();updateActions();if(friendsWindow!=null)friendsWindow.refresh();
    }
    void bind(FriendsWindow window){friendsWindow=window;}
    int incomingCount(){return (int)invitations.stream().filter(i->i.receiver().username().equals(self)).count();}
    /** Reuses one request model and listener set inside the address book's second tab. */
    JPanel requestsPanel(Window owner){
        requestOwner=owner;if(requestPanel!=null)return requestPanel;
        requestPanel=clear(new BorderLayout(12,16));list.setOpaque(false);list.setFixedCellHeight(98);list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setCellRenderer((items,invitation,index,selected,focus)->{
            var other=invitation.sender().username().equals(self)?invitation.receiver():invitation.sender();
            var row=card(new BorderLayout(18,8),selected?PALE:SURFACE);row.setBorder(new EmptyBorder(12,14,12,14));
            row.add(new JLabel(directory.avatar(other.username(),70,false)),BorderLayout.WEST);
            var names=clearColumn();var name=label(directory.name(other.username()),22,TEXT);name.putClientProperty("html.disable",true);names.add(name);gap(names,7);
            names.add(label("@"+other.username()+"   ·   "+(invitation.receiver().username().equals(self)?"请求添加你为好友":"等待对方同意"),14,MUTED));row.add(names);return row;
        });
        list.addListSelectionListener(e->updateActions());requestPanel.add(scroll(list));
        var bottom=clear(new BorderLayout(12,12));bottom.add(status,BorderLayout.NORTH);
        var actions=clear(new FlowLayout(FlowLayout.RIGHT,10,0));var refresh=button("刷新",false);var profile=button("查看资料",false);
        refresh.addActionListener(e->refresh());profile.addActionListener(e->{var item=list.getSelectedValue();if(item!=null)directory.profile(requestOwner,item.sender().username().equals(self)?item.receiver().username():item.sender().username());});
        accept.addActionListener(e->decide(FriendAction.ACCEPT));reject.addActionListener(e->decide(FriendAction.REJECT));
        actions.add(profile);actions.add(refresh);actions.add(accept);actions.add(reject);bottom.add(actions,BorderLayout.SOUTH);requestPanel.add(bottom,BorderLayout.SOUTH);
        if(demo)status.setText("演示模式不发送真实好友申请");else if(invitations.isEmpty())status.setText("暂时没有新的好友申请");updateActions();return requestPanel;
    }
    void open(Window owner){
        if(friendsWindow!=null){friendsWindow.open(true);return;}
        if(dialog==null||!dialog.isDisplayable()){
            dialog=new JDialog(owner,"新的朋友",Dialog.ModalityType.MODELESS);dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);dialog.setSize(680,500);dialog.setLocationRelativeTo(owner);
            var body=PostalArt.sheet(new BorderLayout(12,12),false);body.setBorder(new EmptyBorder(20,22,18,22));body.add(label("新的朋友 · 好友申请",22,TEXT),BorderLayout.NORTH);body.add(requestsPanel(dialog));dialog.setContentPane(body);
        }
        dialog.setVisible(true);dialog.toFront();if(demo)status.setText("演示模式不发送真实好友申请");else refresh();updateActions();
    }
    private void decide(FriendAction action){var item=list.getSelectedValue();if(item!=null&&item.receiver().username().equals(self)&&!deciding(item.id()))request(new FriendRequestMessage(self,action,null,item.id()));}
    private boolean deciding(String id){return pending.values().stream().anyMatch(r->r.getAction()!=FriendAction.LIST&&Objects.equals(id,r.getInvitationId()));}
    private void updateActions(){var item=list.getSelectedValue();boolean incoming=connected&&!demo&&item!=null&&item.receiver().username().equals(self)&&!deciding(item.id());accept.setEnabled(incoming);reject.setEnabled(incoming);list.repaint();}
    void peopleChanged(){list.repaint();if(friendsWindow!=null)friendsWindow.refresh();}
    public void onSessionResumed(){if(!closed&&!demo){connected=true;timer.start();refresh();updateActions();}}
    public void onDisconnected(Throwable cause){connected=false;timer.stop();for(String id:pending.keySet())gateway.cancelFriend(id);pending.clear();if(dialog!=null)dialog.dispose();if(friendsWindow!=null)friendsWindow.setVisible(false);updateActions();}
    public void close(){closed=true;onDisconnected(null);if(friendsWindow!=null)friendsWindow.dispose();gateway.removeListener(this);}
    public void onRegisterResult(ResultMessage r){}public void onLoginResult(ResultMessage r){}public void onPrivateMessage(PrivateMessage m){}public void onGroupMessage(GroupMessage m){}
    public void onOnlineUsersChanged(List<UserSummary> u){}public void onFileRequest(FileMessage m){}public void onFileProgress(String id,long done,long total){}public void onError(ResultMessage r){}
}
