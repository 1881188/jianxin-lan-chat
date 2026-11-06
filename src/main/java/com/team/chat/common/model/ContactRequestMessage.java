package com.team.chat.common.model;

import com.team.chat.common.protocol.MessageType;

/** Per-user contacts, exact conversation open, or a bounded private-conversation read cursor. */
public final class ContactRequestMessage extends ChatMessage {
    private static final long serialVersionUID=1L;
    public static final int MAX_CONTACTS=50, RECENT_MESSAGES=30;
    private final String peer;
    private final String afterPeer;
    private final long readThroughSequence;
    private final boolean markRead;
    public ContactRequestMessage(String sender,String peer){this(sender,peer,null,false,0);}
    public ContactRequestMessage(String sender,String peer,String afterPeer,boolean markRead,long readThroughSequence){
        super(MessageType.CONTACT_REQUEST,sender);this.peer=peer;this.afterPeer=afterPeer;
        this.markRead=markRead;this.readThroughSequence=readThroughSequence;validateFields();
    }
    public void validateFields(){
        if(peer!=null&&(peer.isBlank()||peer.length()>100)
                ||afterPeer!=null&&(afterPeer.isBlank()||afterPeer.length()>100||peer!=null)
                ||markRead&&(peer==null||readThroughSequence<=0)
                ||!markRead&&readThroughSequence!=0)throw new IllegalArgumentException("Invalid contact request");
    }
    public String getPeer(){return peer;}
    public String getAfterPeer(){return afterPeer;}
    public boolean isMarkRead(){return markRead;}
    public long getReadThroughSequence(){return readThroughSequence;}
}
