package com.team.chat.common;

import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AttachmentProtocolTest {
    private AttachmentReference ref(long size){return new AttachmentReference(UUID.randomUUID().toString(),"报告 中文.txt",size,"0".repeat(64));}
    @Test void versionedReferenceRoundTripsAndInvalidPathsOrMetadataStayPlainText(){
        var ref=ref(0);assertEquals(ref,AttachmentReference.parse(ref.token()).orElseThrow());
        assertTrue(AttachmentReference.parse(ref.token()+" trailing").isEmpty());assertTrue(AttachmentReference.parse("[附件1|broken]").isEmpty());
        for(String name:List.of("../x","C:\\x","a/b","\n",".",".."))assertThrows(IllegalArgumentException.class,()->new AttachmentReference(UUID.randomUUID().toString(),name,0,"a".repeat(64)));
        assertThrows(IllegalArgumentException.class,()->ref(AttachmentReference.MAX_SIZE+1));
    }
    @Test void actionsEnforceChunkBoundsAndConversationTargets(){
        var target=new AttachmentTarget(MessageType.PRIVATE_CHAT,"bob",0);var ref=ref(1);
        assertThrows(IllegalArgumentException.class,()->new AttachmentTarget(MessageType.GROUP_CHAT,"bob",1));
        assertThrows(IllegalArgumentException.class,()->new AttachmentRequestMessage("a",AttachmentAction.WRITE,target,ref,0,new byte[0]));
        assertThrows(IllegalArgumentException.class,()->new AttachmentRequestMessage("a",AttachmentAction.WRITE,target,ref,1,new byte[]{1}));
        assertThrows(IllegalArgumentException.class,()->new AttachmentRequestMessage("a",AttachmentAction.COMMIT,target,ref,0,new byte[0]));
        assertThrows(IllegalArgumentException.class,()->new AttachmentRequestMessage("a",AttachmentAction.BEGIN,target,ref,1,new byte[0]));
    }
    @Test void errorRepliesDiscloseNoMetadataAndWireArraysAreDefensivelyCopied(){
        var reference=ref(1);var target=new AttachmentTarget(MessageType.PRIVATE_CHAT,"b",0);byte[] bytes={1};
        var request=new AttachmentRequestMessage("a",AttachmentAction.WRITE,target,reference,0,bytes);bytes[0]=2;assertEquals(1,request.getData()[0]);
        var result=new AttachmentResultMessage(request.getMessageId(),AttachmentAction.READ,ErrorCode.OK,"ok",reference,0,true,new byte[]{1});
        result.getData()[0]=5;assertEquals(1,result.getData()[0]);
        assertThrows(IllegalArgumentException.class,()->new AttachmentResultMessage(request.getMessageId(),AttachmentAction.READ,ErrorCode.GROUP_PERMISSION_DENIED,"denied",reference,0,false,new byte[0]));
    }
}
