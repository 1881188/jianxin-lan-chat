package com.team.chat.common.model;

import com.team.chat.common.protocol.*;
import java.util.*;

/** Read-only profiles and private conversation previews. Never a delivery or read acknowledgement. */
public final class ContactResultMessage extends ChatMessage {
    private static final long serialVersionUID=1L;
    private final String requestId,peer,message;
    private final ErrorCode code;
    private final ArrayList<UserSummary> contacts;
    private final ArrayList<HistoryEntry> messages;
    public ContactResultMessage(String requestId,String peer,ErrorCode code,String message,List<UserSummary> contacts,List<HistoryEntry> messages){
        super(MessageType.CONTACT_RESULT,ProtocolConstants.SERVER_SENDER);
        this.requestId=requestId;this.peer=peer;this.code=code;this.message=message;
        this.contacts=new ArrayList<>(contacts);this.messages=new ArrayList<>(messages);validateFields();
    }
    public void validateFields(){
        UUID.fromString(requestId);
        if(!ProtocolConstants.SERVER_SENDER.equals(getSender())||code==null||message==null||message.length()>256
                ||(peer!=null&&(peer.isBlank()||peer.length()>100))||contacts==null||messages==null
                ||contacts.size()>ContactRequestMessage.MAX_CONTACTS
                ||messages.size()>(peer==null?ContactRequestMessage.MAX_CONTACTS:ContactRequestMessage.RECENT_MESSAGES))
            throw new IllegalArgumentException("Invalid contact response");
        if(code!=ErrorCode.OK){if(!contacts.isEmpty()||!messages.isEmpty())throw new IllegalArgumentException("Contact error contains data");return;}
        var usernames=new HashSet<String>();
        for(var contact:contacts){
            if(contact==null||contact.username()==null||contact.username().isBlank()||contact.username().length()>100
                    ||contact.nickname()==null||contact.nickname().isBlank()
                    ||!Set.of("ONLINE","OFFLINE","BUSY").contains(contact.status())||!usernames.add(contact.username()))
                throw new IllegalArgumentException("Invalid contact profile");
        }
        if(peer!=null&&(contacts.size()!=1||!peer.equals(contacts.get(0).username())))throw new IllegalArgumentException("Wrong contact target");
        if(peer==null&&contacts.size()!=messages.size())throw new IllegalArgumentException("Missing conversation preview");
        var ids=new HashSet<String>();var previewPeers=new HashSet<String>();
        HistoryCursor previous=null;
        for(var entry:messages){
            if(entry==null||entry.type()!=MessageType.PRIVATE_CHAT||!ids.add(entry.messageId()))throw new IllegalArgumentException("Invalid contact history");
            if(peer!=null){
                if(!peer.equals(entry.sender())&&!peer.equals(entry.receiver()))throw new IllegalArgumentException("Wrong private history");
                if(previous!=null&&compare(previous,entry.cursor())>=0)throw new IllegalArgumentException("Unsorted contact history");
                previous=entry.cursor();
            }else{
                String other=usernames.contains(entry.sender())?entry.sender():entry.receiver();
                if(!usernames.contains(other)||!previewPeers.add(other))throw new IllegalArgumentException("Wrong conversation preview");
            }
        }
    }
    private static int compare(HistoryCursor a,HistoryCursor b){int c=Long.compare(a.timestamp(),b.timestamp());return c!=0?c:a.messageId().compareTo(b.messageId());}
    public String getRequestId(){return requestId;}public String getPeer(){return peer;}
    public ErrorCode getCode(){return code;}public boolean isSuccess(){return code==ErrorCode.OK;}public String getMessage(){return message;}
    public List<UserSummary> getContacts(){return Collections.unmodifiableList(contacts);}
    public List<HistoryEntry> getMessages(){return Collections.unmodifiableList(messages);}
}
