package com.team.chat.common.model;

import com.team.chat.common.protocol.MessageType;
import com.team.chat.common.protocol.ContactAction;

/** Per-user contacts, exact conversation open, or a bounded private-conversation read cursor. */
public final class ContactRequestMessage extends ChatMessage {
    private static final long serialVersionUID=1L;
    public static final int MAX_CONTACTS=50, RECENT_MESSAGES=30;
    private final String peer;
    private final String afterPeer;
    private final long readThroughSequence;
    private final boolean markRead;
    private final ContactAction action;
    private final String query,remark;
    public ContactRequestMessage(String sender,String peer){this(sender,peer,null,false,0);}
    public ContactRequestMessage(String sender,String peer,String afterPeer,boolean markRead,long readThroughSequence){
        this(sender,markRead?ContactAction.MARK_READ:peer==null?ContactAction.LIST:ContactAction.OPEN,peer,afterPeer,readThroughSequence,null,null);
    }
    public ContactRequestMessage(String sender,ContactAction action,String peer,String afterPeer,long readThroughSequence,String query,String remark){
        super(MessageType.CONTACT_REQUEST,sender);this.peer=peer;this.afterPeer=afterPeer;
        this.markRead=action==ContactAction.MARK_READ;this.readThroughSequence=readThroughSequence;
        this.action=action;this.query=query;this.remark=remark;validateFields();
    }
    public void validateFields(){
        if(action==null)throw new IllegalArgumentException("Missing contact action");
        if(peer!=null&&(peer.isBlank()||peer.length()>100)
                ||afterPeer!=null&&(afterPeer.isBlank()||afterPeer.length()>100||peer!=null)
                ||markRead&&(peer==null||readThroughSequence<=0)
                ||!markRead&&readThroughSequence!=0)throw new IllegalArgumentException("Invalid contact request");
        boolean list=action==ContactAction.LIST||action==ContactAction.SEARCH;
        if(list!=(peer==null)||!list&&afterPeer!=null||markRead!=(action==ContactAction.MARK_READ)
                ||(action==ContactAction.SEARCH?(query==null||query.isBlank()||query.length()>100):query!=null)
                ||(action==ContactAction.SET_REMARK?(remark==null||remark.length()>40):remark!=null))throw new IllegalArgumentException("Invalid contact operation fields");
    }
    public String getPeer(){return peer;}
    public String getAfterPeer(){return afterPeer;}
    public boolean isMarkRead(){return markRead;}
    public long getReadThroughSequence(){return readThroughSequence;}
    public ContactAction getAction(){return action;}public String getQuery(){return query;}public String getRemark(){return remark;}
    public static ContactRequestMessage search(String sender,String query,String afterPeer){return new ContactRequestMessage(sender,ContactAction.SEARCH,null,afterPeer,0,query,null);}
    public static ContactRequestMessage profile(String sender,String peer){return new ContactRequestMessage(sender,ContactAction.PROFILE,peer,null,0,null,null);}
    public static ContactRequestMessage remark(String sender,String peer,String remark){return new ContactRequestMessage(sender,ContactAction.SET_REMARK,peer,null,0,null,remark);}
}
