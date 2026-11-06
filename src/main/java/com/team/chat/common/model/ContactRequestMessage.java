package com.team.chat.common.model;

import com.team.chat.common.protocol.MessageType;

/** null peer requests the signed-in user's recent private conversations; otherwise exact profile/open. */
public final class ContactRequestMessage extends ChatMessage {
    private static final long serialVersionUID=1L;
    public static final int MAX_CONTACTS=50, RECENT_MESSAGES=30;
    private final String peer;
    public ContactRequestMessage(String sender,String peer){super(MessageType.CONTACT_REQUEST,sender);this.peer=peer;validateFields();}
    public void validateFields(){if(peer!=null&&(peer.isBlank()||peer.length()>100))throw new IllegalArgumentException("Invalid contact account");}
    public String getPeer(){return peer;}
}
