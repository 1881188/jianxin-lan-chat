package com.team.chat.common.model;
import com.team.chat.common.protocol.*;
import java.util.UUID;
public final class ResumeResultMessage extends ChatMessage {
    private static final long serialVersionUID=1L;
    private final String requestId,username,message;private final long expiresAt;private final ErrorCode code;
    public ResumeResultMessage(String requestId,ErrorCode code,String message,String username,long expiresAt){super(MessageType.RESUME_RESULT,ProtocolConstants.SERVER_SENDER);this.requestId=requestId;this.code=code;this.message=message;this.username=username;this.expiresAt=expiresAt;validateFields();}
    public void validateFields(){UUID.fromString(requestId);if(code==null||message==null||message.length()>256||!ProtocolConstants.SERVER_SENDER.equals(getSender()))throw new IllegalArgumentException("Invalid recovery result");
        if(code==ErrorCode.OK?(username==null||username.isBlank()||username.length()>100||expiresAt<=0):(username!=null||expiresAt!=0))throw new IllegalArgumentException("Invalid recovery result identity");}
    public String getRequestId(){return requestId;}public ErrorCode getCode(){return code;}public String getMessage(){return message;}public String getUsername(){return username;}public long getExpiresAt(){return expiresAt;}public boolean isSuccess(){return code==ErrorCode.OK;}
}
