package com.team.chat.client.file;

import com.team.chat.client.network.ChatGateway;
import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import javax.swing.SwingUtilities;

/** One bounded disk job per login; chunks await replies away from EDT and never resend automatically. */
public final class ClientAttachments implements AutoCloseable {
    private final ChatGateway gateway;private final String self;private final Consumer<AttachmentUpdate> listener;
    private final ExecutorService disk=Executors.newSingleThreadExecutor(r->{var t=new Thread(r,"chat-attachment-disk");t.setDaemon(true);return t;});
    private final AtomicBoolean busy=new AtomicBoolean();
    private final Map<String,AttachmentUpdate> updates=new LinkedHashMap<>();
    private final Set<String> confirmed=new LinkedHashSet<>();
    private volatile Future<?> task;private volatile boolean closed,cancelRequested,connectionInterrupted;private volatile AttachmentReference active;private volatile Thread worker;
    public ClientAttachments(ChatGateway gateway,String self,Consumer<AttachmentUpdate> listener){this.gateway=gateway;this.self=self;this.listener=listener;}
    public synchronized AttachmentUpdate state(String id){return updates.get(id);}
    /** Only call for a trusted server echo; ordinary clients cannot publish canonical attachment tokens. */
    public void confirmed(AttachmentReference reference){
        AttachmentUpdate previous;
        synchronized(this){confirmed.add(reference.id());while(confirmed.size()>500)confirmed.remove(confirmed.iterator().next());previous=updates.get(reference.id());}
        if(previous!=null&&previous.upload())publish(previous);
    }
    public boolean active(String id){var ref=active;return busy.get()&&ref!=null&&ref.id().equals(id);}
    public boolean busy(){return busy.get();}
    public void cancel(){cancelRequested=true;var running=worker;if(running!=null)running.interrupt();}
    public void connectionLost(){if(busy.get()){connectionInterrupted=true;cancel();}}
    public void upload(AttachmentTarget target,Path source){start(target,null,source,true);}
    public void download(AttachmentTarget target,AttachmentReference reference,Path destination){start(target,reference,destination,false);}
    private void start(AttachmentTarget target,AttachmentReference reference,Path path,boolean upload){
        if(closed||!busy.compareAndSet(false,true))throw new IllegalStateException("请等待当前附件操作完成，或先取消它");
        cancelRequested=false;connectionInterrupted=false;
        try{task=disk.submit(()->run(target,reference,path,upload));}catch(RejectedExecutionException unavailable){busy.set(false);throw unavailable;}
    }
    private void check()throws InterruptedIOException{if(closed||cancelRequested||Thread.currentThread().isInterrupted())throw new InterruptedIOException("附件操作已取消");}
    private AttachmentResultMessage exchange(AttachmentAction action,AttachmentTarget target,AttachmentReference reference,long offset,byte[] data)throws Exception{
        check();var request=new AttachmentRequestMessage(self,action,target,reference,offset,data);
        var result=gateway.attachment(request).get(20,TimeUnit.SECONDS);check();
        if(!result.isSuccess())throw new IOException(result.getMessage());
        if(result.getAction()!=action||!reference.equals(result.getReference())||!request.getMessageId().equals(result.getRequestId()))throw new IOException("附件响应不一致");
        return result;
    }
    private void run(AttachmentTarget target,AttachmentReference original,Path path,boolean upload){
        AttachmentReference reference=original;long started=System.currentTimeMillis(),done=0,lastProgress=0;boolean saved=false;worker=Thread.currentThread();
        try{
            check();
            if(upload){
                publish(new AttachmentUpdate(target,null,true,AttachmentUpdate.Phase.PREPARING,0,"正在准备文件并计算 SHA-256",null,started));
                var file=LocalFileTransfer.prepare(path,()->closed||cancelRequested,ignored->{});
                reference=new AttachmentReference(UUID.randomUUID().toString(),file.metadata().name(),file.metadata().size(),file.metadata().sha256());active=reference;
                publish(new AttachmentUpdate(target,reference,true,AttachmentUpdate.Phase.UPLOADING,0,"正在上传到服务器；对方无需在线",null,started));
                var begin=exchange(AttachmentAction.BEGIN,target,reference,0,new byte[0]);
                if(begin.getOffset()!=0||begin.isComplete())throw new IOException("附件上传起点不一致");
                try(var in=Files.newInputStream(file.source(),LinkOption.NOFOLLOW_LINKS)){
                    byte[] buffer=new byte[ProtocolConstants.FILE_CHUNK_SIZE];int n;
                    while((n=in.readNBytes(buffer,0,buffer.length))>0){
                        check();var result=exchange(AttachmentAction.WRITE,target,reference,done,Arrays.copyOf(buffer,n));
                        if(result.getOffset()!=done+n||result.isComplete())throw new IOException("服务器未确认此附件分片");done+=n;
                        if(System.nanoTime()-lastProgress>=TimeUnit.MILLISECONDS.toNanos(120)){lastProgress=System.nanoTime();publish(new AttachmentUpdate(target,reference,true,AttachmentUpdate.Phase.UPLOADING,done,"上传到服务器中",null,started));}
                    }
                }
                if(done!=reference.size())throw new IOException("源文件已变化，请重新选择");
                var result=exchange(AttachmentAction.COMMIT,target,reference,done,new byte[0]);
                if(!result.isComplete()||result.getOffset()!=done)throw new IOException("服务器尚未确认保存附件");saved=true;
                publish(new AttachmentUpdate(target,reference,true,AttachmentUpdate.Phase.SAVED,done,"服务器已保存，对方可稍后下载；不代表对方已下载",null,started));
            }else{
                active=reference;publish(new AttachmentUpdate(target,reference,false,AttachmentUpdate.Phase.DOWNLOADING,0,"正在下载附件",null,started));
                try(var receiver=new LocalFileTransfer.Receiver(new LocalFileTransfer.Metadata(reference.name(),reference.size(),reference.sha256()),path,reference.id())){
                    int index=0;
                    do{
                        var result=exchange(AttachmentAction.READ,target,reference,done,new byte[0]);byte[] bytes=result.getData();
                        if(result.getOffset()!=done||bytes.length!=Math.min(ProtocolConstants.FILE_CHUNK_SIZE,reference.size()-done)
                                ||result.isComplete()!=(done+bytes.length==reference.size()))throw new IOException("下载附件分片不一致");
                        if(bytes.length>0)receiver.accept(index++,bytes);done+=bytes.length;
                        if(System.nanoTime()-lastProgress>=TimeUnit.MILLISECONDS.toNanos(120)){lastProgress=System.nanoTime();publish(new AttachmentUpdate(target,reference,false,AttachmentUpdate.Phase.DOWNLOADING,done,"下载并校验中",null,started));}
                        if(result.isComplete())break;
                    }while(done<reference.size());
                    check();Path result=receiver.finish();publish(new AttachmentUpdate(target,reference,false,AttachmentUpdate.Phase.DOWNLOADED,done,"已校验 SHA-256 并保存到所选位置",result,started));
                }
            }
        }catch(Exception failure){
            Throwable cause=failure instanceof ExecutionException&&failure.getCause()!=null?failure.getCause():failure;
            boolean cancelled=closed||cancelRequested||Thread.currentThread().isInterrupted()||cause instanceof InterruptedException||cause instanceof InterruptedIOException;
            String detail=cancelled?"已取消；未完成的下载临时文件会清理":cause.getMessage()==null?"操作未完成，请查看聊天记录后再决定是否重试":cause.getMessage();
            if(connectionInterrupted)detail="连接中断，未完成的附件不会自动重传；请查看聊天记录后再决定是否重试";
            publish(new AttachmentUpdate(target,reference,upload,cancelled&&!connectionInterrupted?AttachmentUpdate.Phase.CANCELLED:AttachmentUpdate.Phase.FAILED,done,detail,null,started));
        }finally{
            if(upload&&!saved&&reference!=null)try{gateway.attachment(new AttachmentRequestMessage(self,AttachmentAction.CANCEL,target,reference,0,new byte[0]));}catch(RuntimeException ignored){}
            worker=null;active=null;Thread.interrupted();busy.set(false);
        }
    }
    private void publish(AttachmentUpdate update){
        synchronized(this){if(update.reference()!=null){
            if(update.upload()&&confirmed.contains(update.reference().id()))update=new AttachmentUpdate(update.target(),update.reference(),true,AttachmentUpdate.Phase.SAVED,update.reference().size(),"服务器已保存附件，对方可稍后下载",null,update.started());
            updates.put(update.reference().id(),update);while(updates.size()>500)updates.remove(updates.keySet().iterator().next());}}
        var event=update;SwingUtilities.invokeLater(()->{if(!closed)listener.accept(event);});
    }
    public void close(){closed=true;cancel();disk.shutdownNow();}
}
