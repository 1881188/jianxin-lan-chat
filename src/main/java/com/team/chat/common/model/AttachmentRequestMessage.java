package com.team.chat.common.model;

import com.team.chat.common.protocol.*;
import java.util.*;

/** Stop-and-wait chunks on the authenticated chat connection. */
public final class AttachmentRequestMessage extends ChatMessage {
    private static final long serialVersionUID=1L;
    private final AttachmentAction action;
    private final AttachmentTarget target;
    private final AttachmentReference reference;
    private final long offset;
    private final byte[] data;
    public AttachmentRequestMessage(String sender,AttachmentAction action,AttachmentTarget target,AttachmentReference reference,long offset,byte[] data){
        super(MessageType.ATTACHMENT_REQUEST,sender);this.action=action;this.target=target;this.reference=reference;this.offset=offset;this.data=data.clone();validateFields();
    }
    public void validateFields(){
        if(action==null||target==null||reference==null||data==null||offset<0||offset>reference.size()||data.length>ProtocolConstants.FILE_CHUNK_SIZE
                ||(action==AttachmentAction.WRITE?(data.length==0||offset+data.length>reference.size()):data.length!=0)
                ||action==AttachmentAction.BEGIN&&offset!=0||action==AttachmentAction.COMMIT&&offset!=reference.size())throw new IllegalArgumentException("Invalid attachment request");
    }
    public AttachmentAction getAction(){return action;}public AttachmentTarget getTarget(){return target;}
    public AttachmentReference getReference(){return reference;}public long getOffset(){return offset;}public byte[] getData(){return data.clone();}
}
