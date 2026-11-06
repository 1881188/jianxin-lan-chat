package com.team.chat.common;

import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import java.io.*;
import java.util.*;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import static org.junit.jupiter.api.Assertions.*;

class ProtocolSerializationTest {
    static Stream<ChatMessage> messages() {
        var messages = new ArrayList<ChatMessage>(List.of(
                new RegisterMessage("alice", "test-only", "小明"),
                new LoginMessage("alice", "test-only"),
                new ResultMessage(MessageType.REGISTER_RESULT, true, ErrorCode.OK, "注册成功"),
                new ResultMessage(MessageType.LOGIN_RESULT, false, ErrorCode.AUTHENTICATION_FAILED, "登录失败"),
                new ResultMessage(MessageType.ERROR, false, ErrorCode.INVALID_REQUEST, "请求错误"),
                new OnlineUsersMessage(List.of(new UserSummary("alice", "小明", "ONLINE"))),
                new PrivateMessage("alice", "bob", "你好，Bob 👋"),
                new GroupMessage("alice", 1L, "群聊测试"),
                new SystemMessage(MessageType.HEARTBEAT, "alice"),
                new SystemMessage(MessageType.LOGOUT, "alice")));
        for (var type : List.of(MessageType.FILE_REQUEST, MessageType.FILE_ACCEPT, MessageType.FILE_REJECT,
                MessageType.FILE_DATA, MessageType.FILE_COMPLETE)) {
            byte[] data = type == MessageType.FILE_DATA ? new byte[ProtocolConstants.FILE_CHUNK_SIZE] : new byte[0];
            if (data.length > 0) { data[0] = 1; data[data.length - 1] = 127; }
            messages.add(new FileMessage(type, "alice", "bob", UUID.randomUUID().toString(),
                    "测试.txt", 32768, "a".repeat(64), 0, data));
        }
        messages.add(new FileAbortMessage("alice", UUID.randomUUID().toString(), "cancelled"));
        messages.add(new FileStatusMessage(UUID.randomUUID().toString(), "alice", "bob",
                FileTransferStatus.COMPLETED, ErrorCode.OK, "saved"));
        var history = new HistoryRequestMessage("alice", MessageType.PRIVATE_CHAT, "bob", 0, 30, null);
        messages.add(history);
        messages.add(new SessionTokenMessage("alice","a".repeat(43),1));
        var resume=new ResumeRequestMessage("alice","a".repeat(43));messages.add(resume);
        messages.add(new ResumeResultMessage(resume.getMessageId(),ErrorCode.OK,"restored","alice",1));
        var calendar=new HistoryDaysRequestMessage("alice",MessageType.PRIVATE_CHAT,"bob",0,"2026-11","Asia/Shanghai","文件",HistoryFilter.Kind.FILES);
        messages.add(calendar);messages.add(new HistoryDaysResultMessage(calendar,ErrorCode.OK,"ok",new long[30]));
        messages.add(new HistoryResultMessage(history.getMessageId(), MessageType.PRIVATE_CHAT, "bob", 0,
                ErrorCode.OK, "empty", List.of(), false, null));
        for (var action : GroupAction.values()) {
            long id = action == GroupAction.CREATE || action == GroupAction.LIST_MINE ? 0 : 1;
            var request = new GroupRequestMessage("alice", action, id, action == GroupAction.CREATE ? "新群" : null,action==GroupAction.MARK_READ?1:0);
            messages.add(request);
            messages.add(new GroupResultMessage(request.getMessageId(), action, id, ErrorCode.GROUP_PERMISSION_DENIED,
                    "denied", List.of(), List.of()));
        }
        var delivery = new DeliveryItem(1, "bob", new PrivateMessage("alice", "bob", "离线消息"));
        var sync = new DeliverySyncRequestMessage("bob", 30, 0, 0);
        var ack = new DeliveryAckMessage("bob", new long[]{1});
        messages.addAll(List.of(new DeliveryPushMessage(delivery), sync,
                new DeliverySyncResultMessage(sync.getMessageId(), ErrorCode.OK, "ok", 0, 1, 1, List.of(delivery), false),
                ack, new DeliveryAckResultMessage(ack.getMessageId(), ErrorCode.OK, "ok", new long[]{1})));
        var contact=new ContactRequestMessage("alice","bob");messages.add(contact);
        for(var action:FriendAction.values()){
            var request=new FriendRequestMessage("alice",action,action==FriendAction.SEND?"bob":null,action==FriendAction.ACCEPT||action==FriendAction.REJECT?UUID.randomUUID().toString():null);
            messages.add(request);messages.add(new FriendResultMessage(request,ErrorCode.INVALID_REQUEST,"denied",List.of()));
        }
        messages.add(new ContactResultMessage(contact.getMessageId(),"bob",ErrorCode.OK,"ok",List.of(new UserSummary("bob","小红","OFFLINE")),List.of()));
        var reference=new AttachmentReference(UUID.randomUUID().toString(),"附件.txt",1,"a".repeat(64));
        for(var action:AttachmentAction.values()){
            var request=new AttachmentRequestMessage("alice",action,new AttachmentTarget(MessageType.PRIVATE_CHAT,"bob",0),reference,action==AttachmentAction.COMMIT?1:0,action==AttachmentAction.WRITE?new byte[]{1}:new byte[0]);
            messages.add(request);messages.add(AttachmentResultMessage.failure(request,ErrorCode.INVALID_REQUEST,"denied"));
        }
        return messages.stream();
    }

    private static ChatMessage roundTrip(ChatMessage original) throws Exception {
        var bytes = new ByteArrayOutputStream();
        try (var out = new ObjectOutputStream(bytes)) { out.writeObject(original); }
        try (var in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            return (ChatMessage) in.readObject();
        }
    }

    @ParameterizedTest
    @MethodSource("messages")
    void preservesEnvelopeAndPayload(ChatMessage original) throws Exception {
        ChatMessage copy = roundTrip(original);
        assertNotSame(original, copy);
        assertEquals(original.getClass(), copy.getClass());
        assertEquals(original.getMessageId(), copy.getMessageId());
        assertEquals(original.getType(), copy.getType());
        assertEquals(original.getSender(), copy.getSender());
        assertEquals(original.getTimestamp(), copy.getTimestamp());
        assertEquals(1, copy.getProtocolVersion());
        UUID.fromString(copy.getMessageId());
        if (original instanceof RegisterMessage a) {
            var b = (RegisterMessage) copy;
            assertEquals(a.getUsername(), b.getUsername());
            assertEquals(a.getPassword(), b.getPassword());
            assertEquals(a.getNickname(), b.getNickname());
        } else if (original instanceof LoginMessage a) {
            var b = (LoginMessage) copy;
            assertEquals(a.getUsername(), b.getUsername());
            assertEquals(a.getPassword(), b.getPassword());
        } else if (original instanceof ResultMessage a) {
            var b = (ResultMessage) copy;
            assertEquals(a.isSuccess(), b.isSuccess());
            assertEquals(a.getCode(), b.getCode());
            assertEquals(a.getMessage(), b.getMessage());
        } else if (original instanceof OnlineUsersMessage a) {
            assertEquals(a.getUsers(), ((OnlineUsersMessage) copy).getUsers());
        } else if (original instanceof PrivateMessage a) {
            var b = (PrivateMessage) copy;
            assertEquals(a.getReceiver(), b.getReceiver());
            assertEquals(a.getContent(), b.getContent());
            assertEquals(a.getDeliveryStatus(), b.getDeliveryStatus());
        } else if (original instanceof GroupMessage a) {
            var b = (GroupMessage) copy;
            assertEquals(a.getGroupId(), b.getGroupId());
            assertEquals(a.getContent(), b.getContent());
        } else if (original instanceof FileMessage a) {
            var b = (FileMessage) copy;
            assertEquals(a.getReceiver(), b.getReceiver());
            assertEquals(a.getTransferId(), b.getTransferId());
            assertEquals(a.getFileName(), b.getFileName());
            assertEquals(a.getFileSize(), b.getFileSize());
            assertEquals(a.getFileHash(), b.getFileHash());
            assertEquals(a.getChunkIndex(), b.getChunkIndex());
            assertArrayEquals(a.getData(), b.getData());
        }
    }

    @Test
    void fixturesCoverEveryV1MessageType() {
        var actual = EnumSet.noneOf(MessageType.class);
        messages().forEach(message -> actual.add(message.getType()));
        assertEquals(EnumSet.allOf(MessageType.class), actual);
    }

    @Test
    void senderReplacementPreservesMessageIdentity() throws Exception {
        var input = new PrivateMessage("spoofed", "bob", "hello");
        var authenticated = (PrivateMessage) roundTrip(input.withSender("alice"));
        assertEquals("alice", authenticated.getSender());
        assertEquals("spoofed", input.getSender());
        assertEquals(input.getMessageId(), authenticated.getMessageId());
        assertEquals(input.getTimestamp(), authenticated.getTimestamp());
        assertEquals(input.getReceiver(), authenticated.getReceiver());
        assertEquals(input.getContent(), authenticated.getContent());
        assertEquals(input.getDeliveryStatus(), authenticated.getDeliveryStatus());
    }

    @Test
    void onlineListCannotBeChangedByCaller() throws Exception {
        var users = new ArrayList<>(List.of(new UserSummary("alice", "Alice", "ONLINE")));
        var message = new OnlineUsersMessage(users);
        users.clear();
        var copy = (OnlineUsersMessage) roundTrip(message);
        assertEquals(1, copy.getUsers().size());
        assertThrows(UnsupportedOperationException.class, () -> copy.getUsers().clear());
    }

    @Test
    void fileDataIsDefensivelyCopiedAndSizeBounded() {
        byte[] bytes = {1, 2, 3};
        var message = new FileMessage(MessageType.FILE_DATA, "alice", "bob", UUID.randomUUID().toString(),
                "test.txt", 3, "", 0, bytes);
        bytes[0] = 99;
        message.getData()[1] = 99;
        assertArrayEquals(new byte[]{1, 2, 3}, message.getData());
        assertThrows(IllegalArgumentException.class, () -> new FileMessage(MessageType.FILE_DATA,
                "alice", "bob", UUID.randomUUID().toString(), "test.txt", 32769, "", 0, new byte[32769]));
    }

    @Test
    void rejectsMismatchedMessageKindsAndResultCodes() {
        assertThrows(IllegalArgumentException.class, () -> new SystemMessage(MessageType.ERROR, "SERVER"));
        assertThrows(IllegalArgumentException.class, () -> new ResultMessage(MessageType.PRIVATE_CHAT, true, ErrorCode.OK, ""));
        assertThrows(IllegalArgumentException.class, () -> new ResultMessage(MessageType.ERROR, true, ErrorCode.OK, ""));
        assertThrows(IllegalArgumentException.class, () -> new ResultMessage(MessageType.LOGIN_RESULT, false, ErrorCode.OK, ""));
        assertThrows(IllegalArgumentException.class, () -> new ResultMessage(MessageType.LOGIN_RESULT, true, ErrorCode.INTERNAL_ERROR, ""));
    }
}
