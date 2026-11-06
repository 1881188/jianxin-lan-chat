package com.team.chat.common.model;
import com.team.chat.common.protocol.MessageType;
/** Proof possession, never the envelope sender, authorizes recovery. */
public final class ResumeRequestMessage extends ChatMessage {
    private static final long serialVersionUID=1L;
    private final String username,token;
    public ResumeRequestMessage(String username,String token){super(MessageType.RESUME_REQUEST,username);this.username=username;this.token=token;validateFields();}
    public void validateFields(){SessionTokenMessage.validateCredential(username,token);}
    public String getUsername(){return username;}public String getToken(){return token;}
}
