package com.team.chat.client.ui;
import com.team.chat.client.network.*;
import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import java.awt.*;
import java.awt.event.*;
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
    private JDialog dialog;private final JLabel status=label(" ",12,MUTED);private final JButton accept=button("同意",true),reject=button("拒绝",false);private boolean closed;
    FriendController(ChatGateway gateway,String self,PeopleDirectory directory,boolean demo,IntConsumer badge,Runnable changed){
        this.gateway=gateway;this.self=self;this.directory=directory;this.demo=demo;this.badge=badge;this.changed=changed;gateway.addListener(this);if(!demo){timer.start();refresh();}
    }
    void send(String peer){request(new FriendRequestMessage(self,FriendAction.SEND,peer,null));}
    private void request(FriendRequestMessage request){
        if(closed)return;pending.put(request.getMessageId(),request);
        try{gateway.requestFriend(request);status.setText("正在等待确认…");}catch(RuntimeException failure){pending.remove(request.getMessageId());status.setText("暂未完成，请稍后重试");if(request.getAction()!=FriendAction.LIST)JOptionPane.showMessageDialog(dialog,"好友操作暂未完成，请刷新确认");}
    }
    void refresh(){if(closed||demo||pending.values().stream().anyMatch(r->r.getAction()==FriendAction.LIST))return;request(new FriendRequestMessage(self,FriendAction.LIST,null,null));}
    public void onFriendResult(FriendResultMessage result){
        var request=pending.remove(result.getRequestId());if(request==null||closed)return;
        status.setText(result.getMessage());if(!result.isSuccess()){if(request.getAction()!=FriendAction.LIST)JOptionPane.showMessageDialog(dialog,result.getMessage());return;}
        var affected=new HashSet<String>();
        if(request.getPeer()!=null)affected.add(request.getPeer());
        if(result.getAction()==FriendAction.LIST){
            var old=invitations.stream().map(FriendInvitation::id).collect(java.util.stream.Collectors.toSet());var next=result.getInvitations().stream().map(FriendInvitation::id).collect(java.util.stream.Collectors.toSet());
            if(!old.equals(next)){for(var invitation:invitations){affected.add(invitation.sender().username());affected.add(invitation.receiver().username());}for(var invitation:result.getInvitations()){affected.add(invitation.sender().username());affected.add(invitation.receiver().username());}}
            invitations.clear();invitations.addAll(result.getInvitations());model.clear();invitations.forEach(model::addElement);
            badge.accept((int)invitations.stream().filter(i->i.receiver().username().equals(self)).count());
        }
        for(var invitation:result.getInvitations()){directory.accept(List.of(invitation.sender(),invitation.receiver()),true);if(result.getAction()!=FriendAction.LIST){affected.add(invitation.sender().username());affected.add(invitation.receiver().username());}}
        affected.remove(self);if(!affected.isEmpty()){directory.invalidate(affected);changed.run();}
        if(result.getAction()!=FriendAction.LIST)refresh();updateActions();
    }
    void open(Window owner){
        if(dialog==null||!dialog.isDisplayable()){
            dialog=new JDialog(owner,"新的朋友",Dialog.ModalityType.MODELESS);dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);dialog.setSize(600,480);dialog.setLocationRelativeTo(owner);
            var body=PostalArt.sheet(new BorderLayout(12,12),false);body.setBorder(new EmptyBorder(20,22,18,22));body.add(label("新的朋友 · 好友申请",22,TEXT),BorderLayout.NORTH);
            list.setBackground(SURFACE);list.setCellRenderer((items,invitation,index,selected,focus)->{
                var other=invitation.sender().username().equals(self)?invitation.receiver():invitation.sender();
                var row=card(new BorderLayout(12,8),selected?PALE:SURFACE);row.setBorder(new EmptyBorder(10,10,10,10));row.add(new JLabel(directory.avatar(other.username(),48,false)),BorderLayout.WEST);
                var names=clearColumn();var name=label(directory.name(other.username()),16,TEXT);name.putClientProperty("html.disable",true);names.add(name);gap(names,6);names.add(label(invitation.receiver().username().equals(self)?"请求添加你为好友":"等待对方同意",12,MUTED));row.add(names);return row;
            });body.add(scroll(list));list.addListSelectionListener(e->updateActions());
            var bottom=clear(new BorderLayout());bottom.add(status);var actions=clear(new FlowLayout(FlowLayout.RIGHT,8,0));var refresh=button("刷新",false);var profile=button("查看资料",false);
            refresh.addActionListener(e->refresh());profile.addActionListener(e->{var item=list.getSelectedValue();if(item!=null)directory.profile(dialog,item.sender().username().equals(self)?item.receiver().username():item.sender().username());});
            actions.add(profile);actions.add(refresh);actions.add(accept);actions.add(reject);bottom.add(actions,BorderLayout.SOUTH);body.add(bottom,BorderLayout.SOUTH);dialog.setContentPane(body);
            for(var listener:accept.getActionListeners())accept.removeActionListener(listener);for(var listener:reject.getActionListeners())reject.removeActionListener(listener);
            accept.addActionListener(e->decide(FriendAction.ACCEPT));reject.addActionListener(e->decide(FriendAction.REJECT));
        }
        dialog.setVisible(true);dialog.toFront();if(demo)status.setText("演示模式不发送真实好友申请");else refresh();updateActions();
    }
    private void decide(FriendAction action){var item=list.getSelectedValue();if(item!=null&&item.receiver().username().equals(self))request(new FriendRequestMessage(self,action,null,item.id()));}
    private void updateActions(){var item=list.getSelectedValue();boolean incoming=item!=null&&item.receiver().username().equals(self);accept.setEnabled(incoming);reject.setEnabled(incoming);list.repaint();}
    void peopleChanged(){list.repaint();}
    public void onSessionResumed(){if(!closed&&!demo){timer.start();refresh();}}
    public void onDisconnected(Throwable cause){timer.stop();for(String id:pending.keySet())gateway.cancelFriend(id);pending.clear();if(dialog!=null)dialog.dispose();}
    public void close(){closed=true;onDisconnected(null);gateway.removeListener(this);}
    public void onRegisterResult(ResultMessage r){}public void onLoginResult(ResultMessage r){}public void onPrivateMessage(PrivateMessage m){}public void onGroupMessage(GroupMessage m){}
    public void onOnlineUsersChanged(List<UserSummary> u){}public void onFileRequest(FileMessage m){}public void onFileProgress(String id,long done,long total){}public void onError(ResultMessage r){}
}
