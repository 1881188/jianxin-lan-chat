package com.team.chat.client.ui;

import com.team.chat.client.file.AttachmentUpdate;
import com.team.chat.client.network.MockChatGateway;
import com.team.chat.client.sticker.StickerCatalog;
import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import java.awt.*;
import java.awt.event.WindowEvent;
import java.lang.reflect.*;
import java.time.*;
import java.util.*;
import java.util.List;
import javax.swing.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

class ConversationRenderingTest {
    private static final long TODAY=LocalDate.now().atTime(8,23).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
    private static final long YESTERDAY=LocalDate.now().minusDays(1).atTime(8,23).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();

    @Test void privateDatesDoNotPushIncomingAvatarsToTheMiddleAtDifferentScales() throws Exception {
        edt(()->{try(var chat=new PrivateFixture()){
            chat.add(privateMessage("bob","alice","昨天的文字",YESTERDAY));
            chat.add(privateMessage("alice","bob","今天的回复",TODAY));
            chat.add(privateMessage("bob","alice","今天收到的文字",TODAY+60000));
            for(double scale:new double[]{2./3,.75,1}){
                set(chat.window,"workspaceScale",scale);call(chat.window,"renderMessages",false);
                layoutRows(chat.messages,chat.scroll,scale);
                assertEquals(2,dates(chat.messages).size());
                for(var row:rows(chat.messages)){
                    assertEquals(chat.messages.getInsets().left,row.getX(),1,"Date separators must not shift whole message rows");
                    assertEquals(chat.messages.getWidth()-chat.messages.getInsets().left-chat.messages.getInsets().right,row.getWidth(),1);
                }
            }
        }});
    }

    @Test void privateStickersShowTheirOwnTimeForBothDirectionsIncludingToday() throws Exception {
        edt(()->{try(var chat=new PrivateFixture()){
            var incoming=privateMessage("bob","alice",StickerCatalog.ALL.get(0).token(),TODAY);
            var outgoing=privateMessage("alice","bob",StickerCatalog.ALL.get(1).token(),TODAY+60000);
            chat.add(incoming);chat.add(outgoing);call(chat.window,"renderMessages",false);
            assertEquals(List.of(MessageDates.day(TODAY)),dates(chat.messages));
            assertTrue(labels(row(chat.messages,incoming.getMessageId())).contains("08:23"));
            assertTrue(labels(row(chat.messages,outgoing.getMessageId())).contains("08:24"));
        }});
    }

    @Test void groupDatesSeparateDaysAndRowsKeepTheirFullWidth() throws Exception {
        edt(()->{try(var group=new GroupFixture()){
            group.add(new GroupMessage(id(),"bob",81,"昨天的群消息",YESTERDAY,1));
            group.add(new GroupMessage(id(),"alice",81,StickerCatalog.ALL.get(0).token(),TODAY,1));
            for(double scale:new double[]{2./3,.75,1}){
                set(group.window,"uiScale",scale);call(group.window,"render",false);
                layoutRows(group.messages,group.scroll,scale);
                assertEquals(List.of(MessageDates.day(YESTERDAY),MessageDates.day(TODAY)),dates(group.messages));
                for(var row:rows(group.messages))assertEquals(group.messages.getInsets().left,row.getX(),1);
                assertTrue(labels(group.messages).stream().anyMatch(text->text.contains("08:23")));
            }
        }});
    }

    @Test void privateUploadReturnsFromOlderSliceAndIgnoresItsLatePageResult() throws Exception {
        edt(()->{try(var chat=new PrivateFixture()){
            var old=privateMessage("bob","alice","旧记录",YESTERDAY);chat.add(old);
            chat.browse.seed(List.of(entry(old)));
            var request=new HistoryRequestMessage("alice",MessageType.PRIVATE_CHAT,"bob",0,30,null);
            set(chat.window,"pageHistory",request);
            var ref=reference();var update=upload(new AttachmentTarget(MessageType.PRIVATE_CHAT,"bob",0),ref);
            call(chat.window,"attachmentUpdated",update);
            assertFalse(chat.browse.browsing(),"Own upload must be visible in the live conversation");
            assertNull(field(chat.window,"pageHistory"));assertNotNull(row(chat.messages,ref.id()));
            chat.window.onHistoryResult(new HistoryResultMessage(request.getMessageId(),MessageType.PRIVATE_CHAT,"bob",0,ErrorCode.OK,"ok",List.of(entry(old)),false,null));
            assertFalse(chat.browse.browsing());assertNotNull(row(chat.messages,ref.id()));
            call(chat.window,"attachmentUpdated",update);
            chat.window.onPrivateMessage(new PrivateMessage(ref.id(),"alice","bob",ref.token(),TODAY+10000,1,"PENDING"));
            assertEquals(1,rows(chat.messages).stream().filter(r->ref.id().equals(r.getClientProperty("messageId"))).count());
        }});
    }

    @Test void groupUploadReturnsFromOlderSliceAndKeepsOneCardAfterEcho() throws Exception {
        edt(()->{try(var group=new GroupFixture()){
            var old=new GroupMessage(id(),"bob",81,"旧群消息",YESTERDAY,1);group.add(old);
            group.browse.seed(List.of(new HistoryEntry(old.getMessageId(),MessageType.GROUP_CHAT,"bob",null,81,old.getContent(),YESTERDAY)));
            var request=new HistoryRequestMessage("alice",MessageType.GROUP_CHAT,null,81,30,null);set(group.window,"pageHistory",request);
            var ref=reference();var update=upload(new AttachmentTarget(MessageType.GROUP_CHAT,null,81),ref);
            group.window.attachmentUpdated(update);
            assertFalse(group.browse.browsing());assertNull(field(group.window,"pageHistory"));assertNotNull(row(group.messages,ref.id()));
            group.window.attachmentUpdated(update);
            group.window.onGroupMessage(new GroupMessage(ref.id(),"alice",81,ref.token(),TODAY+10000,1));
            assertEquals(1,rows(group.messages).stream().filter(r->ref.id().equals(r.getClientProperty("messageId"))).count());
        }});
    }

    @Test void passiveIncomingMessagesAndDownloadsDoNotInterruptHistoryBrowsing() throws Exception {
        edt(()->{try(var chat=new PrivateFixture();var group=new GroupFixture()){
            var old=privateMessage("bob","alice","旧私聊",YESTERDAY);chat.add(old);chat.browse.seed(List.of(entry(old)));
            chat.window.onPrivateMessage(privateMessage("bob","alice","新的私聊",TODAY));
            assertTrue(chat.browse.browsing());
            var ref=reference();call(chat.window,"attachmentUpdated",new AttachmentUpdate(new AttachmentTarget(MessageType.PRIVATE_CHAT,"bob",0),ref,false,AttachmentUpdate.Phase.DOWNLOADED,12,"ok",null,TODAY));
            assertTrue(chat.browse.browsing());
            group.browse.seed(List.of(new HistoryEntry(id(),MessageType.GROUP_CHAT,"bob",null,81,"旧群聊",YESTERDAY)));
            group.window.onGroupMessage(new GroupMessage("bob",81,"新的群聊"));assertTrue(group.browse.browsing());
            assertEquals("旧群聊",group.browse.entries().get(0).content());
        }});
    }

    private static final class PrivateFixture implements AutoCloseable {
        final ChatWindow window=new ChatWindow(false);
        final JPanel messages=field(window,"messages");final JScrollPane scroll=field(window,"messageScroll");
        final ConversationBrowse browse=field(window,"browse");
        PrivateFixture() throws Exception {set(window,"currentUser","alice");set(window,"selected","bob");}
        void add(PrivateMessage message){Map<String,LinkedHashMap<String,PrivateMessage>> history=field(window,"history");history.computeIfAbsent("bob",key->new LinkedHashMap<>()).put(message.getMessageId(),message);}
        public void close(){window.dispatchEvent(new WindowEvent(window,WindowEvent.WINDOW_CLOSING));}
    }
    private static final class GroupFixture implements AutoCloseable {
        final MockChatGateway gateway=new MockChatGateway();final GroupChatWindow window=new GroupChatWindow(null,gateway,"alice",true);
        final GroupConversationStore store=field(window,"store");final JPanel messages=field(window,"messages");
        final JScrollPane scroll=field(window,"messageScroll");final ConversationBrowse browse=field(window,"browse");
        GroupFixture() throws Exception {set(window,"selected",store.open(81,"测试群"));Map<Long,GroupSummary> memberships=field(window,"memberships");memberships.put(81L,new GroupSummary(81,"测试群","alice"));}
        void add(GroupMessage message){store.receive(message,81L,true,"alice");}
        public void close(){window.dispose();gateway.close();}
    }
    private static void layoutRows(JPanel messages,JScrollPane scroll,double scale){
        scroll.setSize((int)(996*scale),400);layout(scroll);
        messages.setSize(scroll.getViewport().getExtentSize().width,Math.max(600,messages.getPreferredSize().height));layout(messages);
    }
    private static void layout(Container parent){parent.doLayout();for(Component child:parent.getComponents())if(child instanceof Container nested)layout(nested);}
    private static List<JComponent> rows(JPanel messages){return Arrays.stream(messages.getComponents()).filter(c->c instanceof JComponent r&&r.getClientProperty("messageId")!=null).map(c->(JComponent)c).toList();}
    private static JComponent row(JPanel messages,String id){return rows(messages).stream().filter(r->id.equals(r.getClientProperty("messageId"))).findFirst().orElse(null);}
    private static List<String> dates(Container parent){return labels(parent).stream().filter(text->text.matches("\\d{4}-\\d{2}-\\d{2}")).toList();}
    private static List<String> labels(Container parent){var found=new ArrayList<String>();for(Component child:parent.getComponents()){if(child instanceof JLabel label&&label.getText()!=null)found.add(label.getText());if(child instanceof Container nested)found.addAll(labels(nested));}return found;}
    private static PrivateMessage privateMessage(String sender,String receiver,String content,long time){return new PrivateMessage(id(),sender,receiver,content,time,1,"PENDING");}
    private static HistoryEntry entry(PrivateMessage message){return new HistoryEntry(message.getMessageId(),MessageType.PRIVATE_CHAT,message.getSender(),message.getReceiver(),0,message.getContent(),message.getTimestamp());}
    private static AttachmentReference reference(){return new AttachmentReference(id(),"课程说明.txt",12,"0".repeat(64));}
    private static AttachmentUpdate upload(AttachmentTarget target,AttachmentReference ref){return new AttachmentUpdate(target,ref,true,AttachmentUpdate.Phase.UPLOADING,0,"uploading",null,TODAY);}
    private static String id(){return UUID.randomUUID().toString();}
    @SuppressWarnings("unchecked") private static <T>T field(Object target,String name){try{Field field=target.getClass().getDeclaredField(name);field.setAccessible(true);return (T)field.get(target);}catch(ReflectiveOperationException e){throw new AssertionError(e);}}
    private static void set(Object target,String name,Object value)throws Exception{Field field=target.getClass().getDeclaredField(name);field.setAccessible(true);field.set(target,value);}
    private static void call(Object target,String name,Object...args)throws Exception{Method method=Arrays.stream(target.getClass().getDeclaredMethods()).filter(m->m.getName().equals(name)&&m.getParameterCount()==args.length).findFirst().orElseThrow();method.setAccessible(true);method.invoke(target,args);}
    @FunctionalInterface private interface CheckedRunnable{void run()throws Exception;}
    private static void edt(CheckedRunnable task)throws Exception{assumeFalse(GraphicsEnvironment.isHeadless());SwingUtilities.invokeAndWait(()->{try{task.run();}catch(Exception error){throw new AssertionError(error);}});}
}
