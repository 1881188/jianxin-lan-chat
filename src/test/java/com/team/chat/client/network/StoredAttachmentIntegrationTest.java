package com.team.chat.client.network;

import com.team.chat.client.file.*;
import com.team.chat.common.exception.DatabaseOperationException;
import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import com.team.chat.database.*;
import com.team.chat.repository.jdbc.*;
import com.team.chat.server.*;
import com.team.chat.server.network.ChatServer;
import com.team.chat.service.*;
import java.net.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(120)
class StoredAttachmentIntegrationTest {
    @TempDir Path directory;DatabaseManager db;ChatServer server;GroupService groups;
    @BeforeEach void setup()throws Exception{
        db=new DatabaseManager(directory.resolve("stored.db"));restart();
        var users=new UserService(new JdbcUserRepository(db),new PasswordHasher());
        for(String name:List.of("alice","bob","carol","outsider"))users.register(name,"test-only",name);
        com.team.chat.TestFriendships.acceptAll(db);
        groups=new GroupService(new JdbcGroupRepository(db),new JdbcUserRepository(db));
    }
    void restart()throws Exception{if(server!=null){server.close();assertTrue(server.awaitTermination(5,TimeUnit.SECONDS));}server=ServerApplication.create(db,InetAddress.getLoopbackAddress(),0,0);server.start();}
    @AfterEach void stop()throws Exception{if(server!=null){server.close();assertTrue(server.awaitTermination(5,TimeUnit.SECONDS));}}
    record Peer(ChatClient client,ClientProbe probe)implements AutoCloseable{public void close(){client.close();}}
    Peer login(String user)throws Exception{
        var client=new ChatClient();var probe=new ClientProbe();client.addListener(probe);client.connect("127.0.0.1",server.tcpPort());probe.awaitState(ClientConnectionState.CONNECTED);
        client.login(user,"test-only");assertTrue(((ResultMessage)probe.await("login").value()).isSuccess());return new Peer(client,probe);
    }
    record Transfer(ClientAttachments client,BlockingQueue<AttachmentUpdate> updates)implements AutoCloseable{public void close(){client.close();}}
    Transfer transfer(Peer peer,String user){
        var queue=new LinkedBlockingQueue<AttachmentUpdate>();return new Transfer(new ClientAttachments(peer.client(),user,u->{assertTrue(SwingUtilities.isEventDispatchThread());queue.add(u);}),queue);
    }
    AttachmentUpdate await(Transfer transfer,AttachmentUpdate.Phase phase)throws Exception{
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(75);
        while(System.nanoTime()<deadline){var item=transfer.updates().poll(1,TimeUnit.SECONDS);if(item==null)continue;
            if(item.phase()==phase)return item;if(item.phase()==AttachmentUpdate.Phase.FAILED||item.phase()==AttachmentUpdate.Phase.CANCELLED)fail(item.detail());}
        fail("Missing phase "+phase);return null;
    }
    AttachmentResultMessage call(Peer peer,AttachmentAction action,AttachmentTarget target,AttachmentReference ref,long offset,byte[] data)throws Exception{
        return peer.client().attachment(new AttachmentRequestMessage("forged-outsider",action,target,ref,offset,data)).get(20,TimeUnit.SECONDS);
    }
    AttachmentReference ref(String name,byte[] bytes)throws Exception{return new AttachmentReference(UUID.randomUUID().toString(),name,bytes.length,HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)));}
    AttachmentReference upload(Peer peer,AttachmentTarget target,byte[] bytes)throws Exception{
        var ref=ref("附件.txt",bytes);assertTrue(call(peer,AttachmentAction.BEGIN,target,ref,0,new byte[0]).isSuccess());
        for(int i=0;i<bytes.length;i+=ProtocolConstants.FILE_CHUNK_SIZE){int end=Math.min(bytes.length,i+ProtocolConstants.FILE_CHUNK_SIZE);assertTrue(call(peer,AttachmentAction.WRITE,target,ref,i,Arrays.copyOfRange(bytes,i,end)).isSuccess());}
        assertTrue(call(peer,AttachmentAction.COMMIT,target,ref,bytes.length,new byte[0]).isSuccess());return ref;
    }
    int count(String table)throws Exception{try(var c=db.openConnection();var s=c.createStatement();var r=s.executeQuery("SELECT COUNT(*) FROM "+table)){r.next();return r.getInt(1);}}
    @Test void offlinePrivateAttachmentPersistsAcrossServerRestartAndDownloadsThroughRealClient()throws Exception{
        byte[] bytes="服务器保存的中文附件\n😀".getBytes(java.nio.charset.StandardCharsets.UTF_8);AttachmentReference reference;
        try(var alice=login("alice");var disk=transfer(alice,"alice")){
            Path source=directory.resolve("中文附件.txt");Files.write(source,bytes);disk.client().upload(new AttachmentTarget(MessageType.PRIVATE_CHAT,"bob",0),source);
            reference=await(disk,AttachmentUpdate.Phase.SAVED).reference();
            assertEquals(1,new JdbcDeliveryStore(db).pending("bob",30,0,0).items().size());
        }
        restart();
        try(var bob=login("bob");var disk=transfer(bob,"bob")){
            var history=new HistoryRequestMessage("fake",MessageType.PRIVATE_CHAT,"alice",0,30,null);bob.client().requestHistory(history);
            var page=(HistoryResultMessage)bob.probe().await("history").value();assertEquals(reference,AttachmentReference.parse(page.getEntries().get(0).content()).orElseThrow());
            Path destination=directory.resolve("收到.txt");disk.client().download(new AttachmentTarget(MessageType.PRIVATE_CHAT,"alice",0),reference,destination);
            assertEquals(destination.toAbsolutePath(),await(disk,AttachmentUpdate.Phase.DOWNLOADED).savedTo());assertArrayEquals(bytes,Files.readAllBytes(destination));
        }
    }
    @Test void groupUploadOnceAllowsIndependentDownloadsAndRevokesDownloadAfterLeaving()throws Exception{
        var group=groups.createGroup("alice","群文件");groups.joinGroup("bob",group.id());groups.joinGroup("carol",group.id());
        var target=new AttachmentTarget(MessageType.GROUP_CHAT,null,group.id());byte[] bytes=new byte[(int)AttachmentReference.MAX_SIZE];new Random(5).nextBytes(bytes);AttachmentReference reference;
        try(var alice=login("alice");var disk=transfer(alice,"alice")){
            Path source=directory.resolve("10MiB.bin");Files.write(source,bytes);disk.client().upload(target,source);reference=await(disk,AttachmentUpdate.Phase.SAVED).reference();
        }
        assertEquals(1,count("attachment"));assertEquals(2,count("message_delivery"));
        try(var bob=login("bob");var disk=transfer(bob,"bob")){
            Path destination=directory.resolve("bob.bin");disk.client().download(target,reference,destination);await(disk,AttachmentUpdate.Phase.DOWNLOADED);assertArrayEquals(bytes,Files.readAllBytes(destination));
            assertTrue(call(bob,AttachmentAction.READ,target,reference,0,new byte[0]).isSuccess());
            groups.leaveGroup("bob",group.id());var denied=call(bob,AttachmentAction.READ,target,reference,ProtocolConstants.FILE_CHUNK_SIZE,new byte[0]);assertEquals(ErrorCode.GROUP_PERMISSION_DENIED,denied.getCode());assertNull(denied.getReference());assertEquals(0,denied.getData().length);
        }
        try(var carol=login("carol");var disk=transfer(carol,"carol")){
            Path destination=directory.resolve("carol.bin");disk.client().download(target,reference,destination);await(disk,AttachmentUpdate.Phase.DOWNLOADED);assertArrayEquals(bytes,Files.readAllBytes(destination));
        }
    }
    @Test void emptyAttachmentsWorkAndPrivateOrGroupFilesCannotBeReadFromAnotherConversation()throws Exception{
        AttachmentReference reference;
        try(var alice=login("alice")){reference=upload(alice,new AttachmentTarget(MessageType.PRIVATE_CHAT,"bob",0),new byte[0]);}
        try(var outsider=login("outsider")){assertEquals(ErrorCode.GROUP_PERMISSION_DENIED,call(outsider,AttachmentAction.READ,new AttachmentTarget(MessageType.PRIVATE_CHAT,"alice",0),reference,0,new byte[0]).getCode());}
        try(var bob=login("bob");var disk=transfer(bob,"bob")){
            assertEquals(ErrorCode.GROUP_PERMISSION_DENIED,call(bob,AttachmentAction.READ,new AttachmentTarget(MessageType.PRIVATE_CHAT,"carol",0),reference,0,new byte[0]).getCode());
            Path destination=directory.resolve("empty.txt");disk.client().download(new AttachmentTarget(MessageType.PRIVATE_CHAT,"alice",0),reference,destination);await(disk,AttachmentUpdate.Phase.DOWNLOADED);assertEquals(0,Files.size(destination));
        }
    }
    @Test void wrongDigestAndDatabaseFailurePublishNoMessageAndLeaveNoReadyBlob()throws Exception{
        var target=new AttachmentTarget(MessageType.PRIVATE_CHAT,"bob",0);
        try(var alice=login("alice")){
            var wrong=new AttachmentReference(UUID.randomUUID().toString(),"bad.txt",3,"0".repeat(64));assertTrue(call(alice,AttachmentAction.BEGIN,target,wrong,0,new byte[0]).isSuccess());
            assertTrue(call(alice,AttachmentAction.WRITE,target,wrong,0,new byte[]{1,2,3}).isSuccess());assertEquals(ErrorCode.FILE_TRANSFER_FAILED,call(alice,AttachmentAction.COMMIT,target,wrong,3,new byte[0]).getCode());assertEquals(0,count("message"));assertEquals(0,count("attachment"));
            try(var c=db.openConnection();var s=c.createStatement()){s.execute("CREATE TRIGGER deny_ready BEFORE UPDATE OF state ON attachment WHEN NEW.state='READY' BEGIN SELECT RAISE(ABORT,'test'); END");}
            var ref=ref("rollback.txt",new byte[0]);assertTrue(call(alice,AttachmentAction.BEGIN,target,ref,0,new byte[0]).isSuccess());
            assertEquals(ErrorCode.DATABASE_ERROR,call(alice,AttachmentAction.COMMIT,target,ref,0,new byte[0]).getCode());
            assertEquals(0,count("message"));assertEquals(0,count("message_delivery"));assertEquals(0,count("attachment"));
            assertFalse(Files.exists(directory.resolve("attachments/stored.db/"+ref.id()+".blob")));
        }
    }
    @Test void aSecondServerCannotRecoverAnActiveUploadAndExistingDownloadDestinationIsNotOverwritten()throws Exception{
        AttachmentReference reference;var target=new AttachmentTarget(MessageType.PRIVATE_CHAT,"bob",0);
        try(var alice=login("alice")){
            reference=ref("exclusive.txt",new byte[0]);assertTrue(call(alice,AttachmentAction.BEGIN,target,reference,0,new byte[0]).isSuccess());
            assertThrows(DatabaseOperationException.class,()->ServerApplication.create(db,InetAddress.getLoopbackAddress(),0,0));
            assertEquals(1,count("attachment"));assertTrue(call(alice,AttachmentAction.COMMIT,target,reference,0,new byte[0]).isSuccess());
        }
        try(var bob=login("bob");var disk=transfer(bob,"bob")){
            Path destination=directory.resolve("exists.txt");Files.writeString(destination,"keep me");disk.client().download(new AttachmentTarget(MessageType.PRIVATE_CHAT,"alice",0),reference,destination);
            AttachmentUpdate failure;do{failure=disk.updates().poll(10,TimeUnit.SECONDS);assertNotNull(failure);}while(failure.phase()!=AttachmentUpdate.Phase.FAILED);
            assertEquals("keep me",Files.readString(destination));
        }
    }
    @Test void corruptedStoredBytesFailDownloadVerificationAndRemoveOnlyTheNewTemporaryFile()throws Exception{
        AttachmentReference reference;
        try(var alice=login("alice")){reference=upload(alice,new AttachmentTarget(MessageType.PRIVATE_CHAT,"bob",0),new byte[]{1,2,3});}
        Files.write(directory.resolve("attachments/stored.db/"+reference.id()+".blob"),new byte[]{4,5,6});
        try(var bob=login("bob");var disk=transfer(bob,"bob")){
            Path destination=directory.resolve("corrupt.txt");disk.client().download(new AttachmentTarget(MessageType.PRIVATE_CHAT,"alice",0),reference,destination);
            AttachmentUpdate result;do{result=disk.updates().poll(10,TimeUnit.SECONDS);assertNotNull(result);}while(result.phase()!=AttachmentUpdate.Phase.FAILED);
            assertFalse(Files.exists(destination));try(var files=Files.list(directory)){assertTrue(files.noneMatch(p->p.getFileName().toString().endsWith(".part")));}
        }
    }
    @Test void cancellingAnUploadWaitingForTheServerAllowsARealRetryWithoutPublishingTheCancelledOne()throws Exception{
        try(var alice=login("alice");var disk=transfer(alice,"alice")){
            Path source=directory.resolve("cancel.txt");Files.write(source,new byte[]{7,8,9});var target=new AttachmentTarget(MessageType.PRIVATE_CHAT,"bob",0);
            try(var c=db.openConnection();var statement=c.createStatement()){
                statement.execute("BEGIN IMMEDIATE");disk.client().upload(target,source);await(disk,AttachmentUpdate.Phase.UPLOADING);disk.client().cancel();await(disk,AttachmentUpdate.Phase.CANCELLED);statement.execute("COMMIT");
            }
            long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);while(disk.client().busy()&&System.nanoTime()<deadline)Thread.sleep(10);assertFalse(disk.client().busy());
            disk.client().upload(target,source);await(disk,AttachmentUpdate.Phase.SAVED);assertEquals(1,count("attachment"));assertEquals(1,count("message"));
        }
    }
    @Test void restartCleansStagingWithoutDeletingAReadyAttachmentOrUnmanagedFile()throws Exception{
        AttachmentReference ready;
        try(var alice=login("alice")){ready=upload(alice,new AttachmentTarget(MessageType.PRIVATE_CHAT,"bob",0),new byte[0]);}
        server.close();assertTrue(server.awaitTermination(5,TimeUnit.SECONDS));
        var staged=ref("staged.txt",new byte[]{1});new JdbcAttachmentStore(db).begin("alice",new AttachmentTarget(MessageType.PRIVATE_CHAT,"bob",0),staged);
        Path root=directory.resolve("attachments/stored.db");Files.write(root.resolve(staged.id()+".part"),new byte[]{1});Files.writeString(root.resolve("keep.txt"),"do not delete");
        restart();assertEquals(1,count("attachment"));assertTrue(Files.exists(root.resolve(ready.id()+".blob")));assertFalse(Files.exists(root.resolve(staged.id()+".part")));assertEquals("do not delete",Files.readString(root.resolve("keep.txt")));
    }
    @Test void typingAnAttachmentTokenCannotPublishAnUnverifiedFile()throws Exception{
        try(var alice=login("alice")){
            alice.client().sendPrivate("bob",ref("forged.txt",new byte[0]).token());
            assertEquals(ErrorCode.INVALID_REQUEST,((ResultMessage)alice.probe().await("error").value()).getCode());assertEquals(0,count("message"));
        }
    }
}
