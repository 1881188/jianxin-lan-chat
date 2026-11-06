package com.team.chat.server.handler;

import com.team.chat.common.exception.*;
import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import com.team.chat.repository.jdbc.JdbcAttachmentStore;
import com.team.chat.server.network.ClientSession;
import com.team.chat.server.session.SessionManager;
import java.io.*;
import java.nio.*;
import java.nio.channels.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;

/** Bounded server-side stored attachments. Client names never become server paths. */
public final class AttachmentMessageHandler implements MessageHandler<AttachmentRequestMessage>,AutoCloseable {
    private static final class Upload {
        final ClientSession session;final String owner;final AttachmentTarget target;final AttachmentReference reference;
        final OutputStream output;final MessageDigest digest;final long started=System.nanoTime();
        volatile long touched=started;long count;
        Upload(ClientSession session,String owner,AttachmentTarget target,AttachmentReference reference,OutputStream output)throws NoSuchAlgorithmException{
            this.session=session;this.owner=owner;this.target=target;this.reference=reference;this.output=output;digest=MessageDigest.getInstance("SHA-256");
        }
    }
    private final SessionManager sessions;private final JdbcAttachmentStore store;private final Path root;
    private final Map<String,Upload> uploads=new ConcurrentHashMap<>();
    private final Set<ClientSession> observed=ConcurrentHashMap.newKeySet();
    private final Object admission=new Object();private final FileChannel lockChannel;private final FileLock storageLock;
    private volatile boolean closed;
    public AttachmentMessageHandler(SessionManager sessions,JdbcAttachmentStore store,Path root)throws DatabaseOperationException{
        this.sessions=sessions;this.store=store;this.root=root.toAbsolutePath().normalize();
        FileChannel channel=null;FileLock lock=null;
        try{
            Files.createDirectories(this.root);if(!Files.isDirectory(this.root,LinkOption.NOFOLLOW_LINKS))throw new IOException("Invalid storage directory");
            channel=FileChannel.open(this.root.resolve(".server.lock"),StandardOpenOption.CREATE,StandardOpenOption.WRITE);
            lock=channel.tryLock();if(lock==null)throw new IOException("Attachment storage is already in use");
            purge(store.recover(),Set.of());
        }catch(Exception failure){
            try{if(lock!=null)lock.release();if(channel!=null)channel.close();}catch(IOException cleanup){failure.addSuppressed(cleanup);}
            throw new DatabaseOperationException("Unable to initialize exclusive attachment storage",failure);
        }
        lockChannel=channel;storageLock=lock;
    }
    private Path path(String id,String suffix){return root.resolve(UUID.fromString(id).toString()+suffix);}
    private void purge(Set<String> ready,Set<String> active)throws IOException{
        try(var files=Files.list(root)){
            for(Path file:files.toList()){
                String name=file.getFileName().toString();
                if(!name.matches("[0-9a-f-]{36}\\.(part|blob)"))continue;
                String id=name.substring(0,36);try{if(!UUID.fromString(id).toString().equals(id))continue;}catch(IllegalArgumentException invalid){continue;}
                if(!active.contains(id)&&(!name.endsWith(".blob")||!ready.contains(id)))Files.deleteIfExists(file);
            }
        }
    }
    public void handle(ClientSession session,AttachmentRequestMessage request)throws NetworkException{
        String actor=session.username().orElse(null);
        if(closed||actor==null||sessions.find(actor).orElse(null)!=session){reply(session,AttachmentResultMessage.failure(request,ErrorCode.NOT_AUTHENTICATED,"请重新登录后操作附件"));return;}
        try{
            request.validateFields();AttachmentResultMessage result=switch(request.getAction()){
                case BEGIN -> begin(session,actor,request);
                case WRITE -> write(session,request);
                case COMMIT -> commit(session,actor,request);
                case READ -> read(actor,request);
                case CANCEL -> {Upload upload=requireUpload(session,request);drop(upload);yield success(request,request.getReference(),0,false,new byte[0]);}
            };
            reply(session,result);
        }catch(GroupPermissionException denied){reply(session,AttachmentResultMessage.failure(request,ErrorCode.GROUP_PERMISSION_DENIED,"附件不可用，或你没有此会话的下载权限"));}
        catch(DatabaseOperationException failure){reply(session,AttachmentResultMessage.failure(request,ErrorCode.DATABASE_ERROR,"附件状态未确认，请查看聊天记录后再决定是否重试"));}
        catch(IllegalArgumentException invalid){reply(session,AttachmentResultMessage.failure(request,invalid instanceof FriendRequiredException?ErrorCode.FRIEND_REQUIRED:ErrorCode.INVALID_REQUEST,
                invalid instanceof FriendRequiredException?"请先成为好友，再发送私聊附件":"附件参数、顺序或存储配额不允许此次操作"));}
        catch(IOException|NoSuchAlgorithmException failure){reply(session,AttachmentResultMessage.failure(request,ErrorCode.FILE_TRANSFER_FAILED,"附件操作失败，请检查文件后重试"));}
    }
    private AttachmentResultMessage begin(ClientSession session,String actor,AttachmentRequestMessage request)throws DatabaseOperationException,GroupPermissionException,IOException,NoSuchAlgorithmException{
        var ref=request.getReference();
        synchronized(admission){
            if(closed)throw new IOException("Storage closed");
            if(uploads.size()>=32||uploads.values().stream().anyMatch(u->u.owner.equals(actor)))throw new IllegalArgumentException("Active upload limit");
            purge(store.readyIds(),Set.copyOf(uploads.keySet()));store.begin(actor,request.getTarget(),ref);
            try{
                var upload=new Upload(session,actor,request.getTarget(),ref,Files.newOutputStream(path(ref.id(),".part"),StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS));
                uploads.put(ref.id(),upload);
                if(observed.add(session))session.onClose(()->{observed.remove(session);uploads.values().stream().filter(u->u.session==session).toList().forEach(this::drop);});
                if(session.isClosed()){drop(upload);throw new IOException("Uploader disconnected");}
            }catch(IOException|NoSuchAlgorithmException failure){store.discard(actor,ref.id());Files.deleteIfExists(path(ref.id(),".part"));throw failure;}
        }
        return success(request,ref,0,false,new byte[0]);
    }
    private Upload requireUpload(ClientSession session,AttachmentRequestMessage request){
        var upload=uploads.get(request.getReference().id());
        if(upload==null||upload.session!=session||!upload.reference.equals(request.getReference())||!upload.target.equals(request.getTarget()))throw new IllegalArgumentException("Unknown upload");return upload;
    }
    private AttachmentResultMessage write(ClientSession session,AttachmentRequestMessage request)throws IOException{
        var upload=requireUpload(session,request);
        synchronized(upload){
            if(uploads.get(upload.reference.id())!=upload||upload.count!=request.getOffset())throw new IllegalArgumentException("Wrong offset");
            byte[] bytes=request.getData();int expected=(int)Math.min(ProtocolConstants.FILE_CHUNK_SIZE,upload.reference.size()-upload.count);
            if(bytes.length!=expected)throw new IllegalArgumentException("Short attachment chunk");
            try{upload.output.write(bytes);upload.digest.update(bytes);upload.count+=bytes.length;upload.touched=System.nanoTime();}
            catch(IOException failure){drop(upload);throw failure;}
            return success(request,upload.reference,upload.count,false,new byte[0]);
        }
    }
    private AttachmentResultMessage commit(ClientSession session,String actor,AttachmentRequestMessage request)throws IOException,DatabaseOperationException,GroupPermissionException{
        Upload upload=requireUpload(session,request);JdbcAttachmentStore.Publication publication;
        synchronized(upload){
            if(upload.count!=upload.reference.size()||!HexFormat.of().formatHex(upload.digest.digest()).equals(upload.reference.sha256())){drop(upload);throw new IOException("Digest mismatch");}
            upload.output.close();
            synchronized(admission){
                if(closed||uploads.get(upload.reference.id())!=upload)throw new IOException("Upload no longer active");
                Files.move(path(upload.reference.id(),".part"),path(upload.reference.id(),".blob"));
                try{publication=store.publish(actor,upload.target,upload.reference);}
                catch(DatabaseOperationException|GroupPermissionException|RuntimeException failure){Files.deleteIfExists(path(upload.reference.id(),".blob"));drop(upload);throw failure;}
                uploads.remove(upload.reference.id(),upload);
            }
        }
        for(var item:publication.deliveries()){
            var receiver=sessions.find(item.recipient()).orElse(null);
            if(receiver!=null)try{receiver.send(new DeliveryPushMessage(item));}catch(IOException failure){receiver.close();}
        }
        try{session.send(publication.message());}catch(IOException failure){session.close();throw failure;}
        return success(request,upload.reference,upload.count,true,new byte[0]);
    }
    private AttachmentResultMessage read(String actor,AttachmentRequestMessage request)throws DatabaseOperationException,GroupPermissionException,IOException{
        var stored=store.authorize(actor,request.getTarget(),request.getReference().id(),true);var ref=stored.reference();
        if(!ref.equals(request.getReference()))throw new IllegalArgumentException("Attachment metadata mismatch");
        Path file=path(ref.id(),".blob");if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)||Files.size(file)!=ref.size())throw new IOException("Stored file unavailable");
        byte[] bytes=new byte[(int)Math.min(ProtocolConstants.FILE_CHUNK_SIZE,ref.size()-request.getOffset())];
        try(var channel=Files.newByteChannel(file,StandardOpenOption.READ,LinkOption.NOFOLLOW_LINKS)){
            channel.position(request.getOffset());ByteBuffer buffer=ByteBuffer.wrap(bytes);while(buffer.hasRemaining())if(channel.read(buffer)<0)throw new EOFException("Truncated attachment");
        }
        return success(request,ref,request.getOffset(),request.getOffset()+bytes.length==ref.size(),bytes);
    }
    private static AttachmentResultMessage success(AttachmentRequestMessage request,AttachmentReference ref,long offset,boolean complete,byte[] data){
        return new AttachmentResultMessage(request.getMessageId(),request.getAction(),ErrorCode.OK,complete?"附件操作完成":"附件处理中",ref,offset,complete,data);
    }
    private static void reply(ClientSession session,AttachmentResultMessage result)throws NetworkException{
        try{session.send(result);}catch(IOException failure){session.close();throw new NetworkException("Attachment response failed",failure);}
    }
    private void drop(Upload upload){
        synchronized(upload){
            if(uploads.get(upload.reference.id())!=upload)return;
            try{upload.output.close();Files.deleteIfExists(path(upload.reference.id(),".part"));store.discard(upload.owner,upload.reference.id());}
            catch(IOException|DatabaseOperationException failure){System.getLogger(getClass().getName()).log(System.Logger.Level.WARNING,"Attachment staging cleanup deferred until restart");}
            finally{uploads.remove(upload.reference.id(),upload);}
        }
    }
    public void sweep(){long now=System.nanoTime();for(var u:List.copyOf(uploads.values()))if(now-u.touched>TimeUnit.SECONDS.toNanos(60)||now-u.started>TimeUnit.MINUTES.toNanos(10))drop(u);}
    public void close(){synchronized(admission){if(closed)return;closed=true;}uploads.values().stream().toList().forEach(this::drop);
        try{storageLock.release();lockChannel.close();}catch(IOException ignored){} }
}
