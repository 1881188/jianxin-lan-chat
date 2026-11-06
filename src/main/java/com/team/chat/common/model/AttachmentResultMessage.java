package com.team.chat.common.model;

import com.team.chat.common.protocol.*;
import java.util.*;

public final class AttachmentResultMessage extends ChatMessage {
    private static final long serialVersionUID=1L;
    private final String requestId,message;
    private final AttachmentAction action;
    private final ErrorCode code;
    private final AttachmentReference reference;
    private final long offset;
    private final boolean complete;
    private final byte[] data;
    public AttachmentResultMessage(String requestId,AttachmentAction action,ErrorCode code,String message,AttachmentReference reference,long offset,boolean complete,byte[] data){
        super(MessageType.ATTACHMENT_RESULT,ProtocolConstants.SERVER_SENDER);this.requestId=requestId;this.action=action;this.code=code;this.message=message;
        this.reference=reference;this.offset=offset;this.complete=complete;this.data=data.clone();validateFields();
    }
    public void validateFields(){
        UUID.fromString(requestId);
        if(!ProtocolConstants.SERVER_SENDER.equals(getSender())||action==null||code==null||message==null||message.length()>256||offset<0||data==null||data.length>ProtocolConstants.FILE_CHUNK_SIZE)
            throw new IllegalArgumentException("Invalid attachment response");
        if(code!=ErrorCode.OK){if(reference!=null||offset!=0||complete||data.length!=0)throw new IllegalArgumentException("Attachment error contains data");return;}
        if(reference==null||offset>reference.size()||action!=AttachmentAction.READ&&data.length!=0
                ||action==AttachmentAction.READ&&(offset+data.length>reference.size()||complete!=(offset+data.length==reference.size())))
            throw new IllegalArgumentException("Invalid attachment result payload");
    }
    public static AttachmentResultMessage failure(AttachmentRequestMessage request,ErrorCode code,String text){return new AttachmentResultMessage(request.getMessageId(),request.getAction(),code,text,null,0,false,new byte[0]);}
    public String getRequestId(){return requestId;}public AttachmentAction getAction(){return action;}public ErrorCode getCode(){return code;}
    public boolean isSuccess(){return code==ErrorCode.OK;}public String getMessage(){return message;}public AttachmentReference getReference(){return reference;}
    public long getOffset(){return offset;}public boolean isComplete(){return complete;}public byte[] getData(){return data.clone();}
}
