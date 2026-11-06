package com.team.chat.common.model;
import com.team.chat.common.protocol.*;
/** Short-lived bearer credential. Never log, display or persist this message. */
public final class SessionTokenMessage extends ChatMessage {
    private static final long serialVersionUID=1L;
    private final String username,token;private final long expiresAt;
    public SessionTokenMessage(String username,String token,long expiresAt){super(MessageType.SESSION_TOKEN,ProtocolConstants.SERVER_SENDER);this.username=username;this.token=token;this.expiresAt=expiresAt;validateFields();}
    public static void validateCredential(String username,String token){
        if(username==null||username.isBlank()||username.length()>100||token==null||!token.matches("[A-Za-z0-9_-]{43}"))throw new IllegalArgumentException("Invalid recovery credential");
    }
    public void validateFields(){validateCredential(username,token);if(expiresAt<=0||!ProtocolConstants.SERVER_SENDER.equals(getSender()))throw new IllegalArgumentException("Invalid session token envelope");}
    public String getUsername(){return username;}public String getToken(){return token;}public long getExpiresAt(){return expiresAt;}
}
