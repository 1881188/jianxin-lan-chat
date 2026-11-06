package com.team.chat.client.network;

import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import com.team.chat.database.*;
import com.team.chat.repository.jdbc.*;
import com.team.chat.server.*;
import com.team.chat.server.network.ChatServer;
import com.team.chat.service.*;
import java.net.*;
import java.nio.file.Path;
import java.time.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(30)
class ProductionHistoryCalendarTest {
    @TempDir Path directory;DatabaseManager db;ChatServer server;JdbcMessageRepository records;JdbcHistoryQuery query;GroupService groups;
    @BeforeEach void setup()throws Exception {
        db=new DatabaseManager(directory.resolve("calendar.db"));server=ServerApplication.create(db,InetAddress.getLoopbackAddress(),0,0);
        var users=new JdbcUserRepository(db);var auth=new UserService(users,new PasswordHasher());for(String name:List.of("alice","bob","carol"))auth.register(name,"test-only",name);
        records=new JdbcMessageRepository(db);query=new JdbcHistoryQuery(db);groups=new GroupService(new JdbcGroupRepository(db),users);server.start();
    }
    @AfterEach void stop()throws Exception {server.close();assertTrue(server.awaitTermination(5,TimeUnit.SECONDS));}
    long time(String value){return Instant.parse(value).toEpochMilli();}
    void save(String sender,String receiver,Long group,String content,long timestamp)throws Exception {records.save(new MessageRecord(UUID.randomUUID().toString(),sender,receiver,group,group==null?"PRIVATE_CHAT":"GROUP_CHAT",content,timestamp,false));}
    HistoryDaysRequestMessage request(String month,String zone,HistoryFilter.Kind kind,String keyword){return new HistoryDaysRequestMessage("carol",MessageType.PRIVATE_CHAT,"bob",0,month,zone,keyword,kind);}
    @Test void realProtocolCountsAllMatchingDaysBeyondRecentPageAndUsesSessionIdentity()throws Exception {
        for(int i=0;i<45;i++)save("bob","alice",null,"旧记录",time("2026-10-01T18:00:00Z"));
        save("alice","bob",null,"月底",time("2026-10-31T15:59:59Z"));save("alice","bob",null,"下个月",time("2026-10-31T16:00:00Z"));
        save("carol","bob",null,"不能泄露",time("2026-10-15T00:00:00Z"));
        try(var alice=new ChatClient()){
            var probe=new ClientProbe();alice.addListener(probe);alice.connect("127.0.0.1",server.tcpPort());probe.awaitState(ClientConnectionState.CONNECTED);alice.login("alice","test-only");assertTrue(((ResultMessage)probe.await("login").value()).isSuccess());
            var request=request("2026-10","Asia/Shanghai",HistoryFilter.Kind.ALL,"");alice.requestHistoryDays(request);var result=(HistoryDaysResultMessage)probe.await("history-days").value();
            assertEquals(request.getMessageId(),result.getRequestId());assertTrue(result.isSuccess());assertEquals(31,result.getDayCounts().length);
            assertEquals(45,result.getDayCounts()[1]);assertEquals(1,result.getDayCounts()[30]);assertEquals(46,Arrays.stream(result.getDayCounts()).sum());
        }
    }
    @Test void timeZoneDayBoundariesIncludeDstChangeAndLeapDay()throws Exception {
        save("alice","bob",null,"before local midnight",time("2026-11-01T03:59:59Z"));
        save("alice","bob",null,"first 1:30",time("2026-11-01T05:30:00Z"));save("bob","alice",null,"second 1:30",time("2026-11-01T06:30:00Z"));
        save("alice","bob",null,"last second",time("2026-11-02T04:59:59Z"));save("alice","bob",null,"next midnight",time("2026-11-02T05:00:00Z"));
        var counts=query.days("alice",request("2026-11","America/New_York",HistoryFilter.Kind.ALL,""));assertEquals(3,counts[0]);assertEquals(1,counts[1]);assertEquals(4,Arrays.stream(counts).sum());
        save("alice","bob",null,"leap",time("2024-02-29T12:00:00Z"));var leap=query.days("alice",request("2024-02","UTC",HistoryFilter.Kind.ALL,""));assertEquals(29,leap.length);assertEquals(1,leap[28]);
    }
    @Test void filteredDaysMatchMessageQueriesIncludingRealFileNames()throws Exception {
        com.team.chat.TestFriendships.acceptAll(db);var store=new JdbcAttachmentStore(db);var target=new AttachmentTarget(MessageType.PRIVATE_CHAT,"bob",0);
        var ref=new AttachmentReference(UUID.randomUUID().toString(),"课程作业_完成.txt",0,"e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855");store.begin("alice",target,ref);store.publish("alice",target,ref);
        save("alice","bob",null,"[表情包·纸狐1·hello]",System.currentTimeMillis());save("alice","bob",null,"课程作业普通文字",System.currentTimeMillis());
        String month=YearMonth.now(ZoneOffset.UTC).toString();
        var file=request(month,"UTC",HistoryFilter.Kind.FILES,"作业_");assertEquals(1,Arrays.stream(query.days("alice",file)).sum());
        assertEquals(1,Arrays.stream(query.days("alice",request(month,"UTC",HistoryFilter.Kind.STICKERS,""))).sum());
        assertEquals(1,Arrays.stream(query.days("alice",request(month,"UTC",HistoryFilter.Kind.TEXT,"作业"))).sum());
        assertEquals(0,Arrays.stream(query.days("alice",request(month,"UTC",HistoryFilter.Kind.FILES,"missing"))).sum());
    }
    @Test void nonmembersAndFormerMembersCannotReadGroupCalendar()throws Exception {
        var group=groups.createGroup("alice","日期权限");groups.joinGroup("bob",group.id());save("alice",null,group.id(),"群记录",time("2026-11-06T03:00:00Z"));
        var request=new HistoryDaysRequestMessage("alice",MessageType.GROUP_CHAT,null,group.id(),"2026-11","Asia/Shanghai","",HistoryFilter.Kind.ALL);
        assertEquals(1,Arrays.stream(query.days("bob",request)).sum());assertThrows(com.team.chat.common.exception.GroupPermissionException.class,()->query.days("carol",request));
        groups.leaveGroup("bob",group.id());assertThrows(com.team.chat.common.exception.GroupPermissionException.class,()->query.days("bob",request));
        try(var client=new ChatClient()){
            var probe=new ClientProbe();client.addListener(probe);client.connect("127.0.0.1",server.tcpPort());probe.awaitState(ClientConnectionState.CONNECTED);client.login("carol","test-only");assertTrue(((ResultMessage)probe.await("login").value()).isSuccess());
            client.requestHistoryDays(request);var denied=(HistoryDaysResultMessage)probe.await("history-days").value();assertEquals(ErrorCode.GROUP_PERMISSION_DENIED,denied.getCode());assertEquals(0,denied.getDayCounts().length);
        }
    }
}
