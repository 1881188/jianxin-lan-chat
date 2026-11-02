package com.team.chat.repository.jdbc;

import com.team.chat.common.exception.*;
import com.team.chat.common.model.*;
import com.team.chat.database.*;
import com.team.chat.service.GroupService;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(20)
class JdbcGroupMessageStoreTest {
    @TempDir Path directory;
    DatabaseManager db; GroupService groups; JdbcGroupMessageStore store; JdbcMessageRepository messages;
    @BeforeEach void setup() throws Exception {
        db = new DatabaseManager(directory.resolve("group-send.db"));new SchemaInitializer(db).initialize();
        var users=new JdbcUserRepository(db);
        for(String u:List.of("alice","bob","outsider")) users.save(new User(null,u,"hash","salt",u,1));
        groups=new GroupService(new JdbcGroupRepository(db),users);store=new JdbcGroupMessageStore(db);messages=new JdbcMessageRepository(db);
    }
    long joinedGroup() throws Exception {
        long id=groups.createGroup("alice","g").id();groups.joinGroup("bob",id);return id;
    }
    @Test void committedSnapshotAndLaterLeaveHaveExplicitOrdering() throws Exception {
        long id=joinedGroup();var before=new GroupMessage("bob",id,"before");
        var snapshot=store.saveForMember(before);assertEquals(List.of("alice","bob"),snapshot);
        groups.leaveGroup("bob",id);
        assertEquals(List.of("alice","bob"),snapshot);
        assertTrue(messages.findById(before.getMessageId()).isPresent());
        var after=new GroupMessage("bob",id,"after");
        assertThrows(GroupPermissionException.class,()->store.saveForMember(after));
        assertFalse(messages.findById(after.getMessageId()).isPresent());
        assertEquals(List.of("alice"),store.saveForMember(new GroupMessage("alice",id,"new snapshot")));
        assertThrows(UnsupportedOperationException.class,()->snapshot.clear());
    }
    @Test void disbandDeletesCommittedHistoryAndRejectsLaterSend() throws Exception {
        long id=joinedGroup();var before=new GroupMessage("bob",id,"before");store.saveForMember(before);
        groups.disbandGroup("alice",id);assertFalse(messages.findById(before.getMessageId()).isPresent());
        assertThrows(GroupPermissionException.class,()->store.saveForMember(new GroupMessage("alice",id,"after")));
        assertTrue(messages.findAll().isEmpty());
    }
    @Test void failedInsertRollsBackAndWriterCanBeReused() throws Exception {
        long id=joinedGroup();
        try(var c=db.openConnection();var s=c.createStatement()){
            s.execute("CREATE TRIGGER fail_message BEFORE INSERT ON message BEGIN SELECT RAISE(ABORT,'injected'); END");
        }
        assertThrows(DatabaseOperationException.class,()->store.saveForMember(new GroupMessage("bob",id,"bad")));
        assertTrue(messages.findAll().isEmpty());
        try(var c=db.openConnection();var s=c.createStatement()){s.execute("DROP TRIGGER fail_message");}
        store.saveForMember(new GroupMessage("bob",id,"good"));assertEquals(1,messages.findAll().size());
    }
    @Test void duplicateMessageDoesNotCreateSecondCommit() throws Exception {
        long id=joinedGroup();var message=new GroupMessage("alice",id,"once");store.saveForMember(message);
        assertThrows(DatabaseOperationException.class,()->store.saveForMember(message));assertEquals(1,messages.findAll().size());
    }
    @Test void concurrentSendAndLeaveAcrossRepositoryInstancesNeverSavesUnauthorizedLaterMessage() throws Exception {
        race(false);
    }
    @Test void concurrentSendAndDisbandNeverProducesForeignKeyFailureOrResurrectsGroup() throws Exception {
        race(true);
    }
    void race(boolean disband) throws Exception {
        var pool=Executors.newFixedThreadPool(2);
        try {
            for(int i=0;i<10;i++) {
                long id=joinedGroup();var message=new GroupMessage("bob",id,"race");var start=new CountDownLatch(1);
                var send=pool.submit(()->{
                    start.await();
                    try { return new JdbcGroupMessageStore(new DatabaseManager(db.databasePath())).saveForMember(message); }
                    catch(GroupPermissionException expected){ return List.<String>of(); }
                });
                var mutation=pool.submit(()->{
                    start.await();var other=new GroupService(new JdbcGroupRepository(new DatabaseManager(db.databasePath())),new JdbcUserRepository(db));
                    if(disband)other.disbandGroup("alice",id);else other.leaveGroup("bob",id);return null;
                });
                start.countDown();var snapshot=send.get(5,TimeUnit.SECONDS);mutation.get(5,TimeUnit.SECONDS);
                assertTrue(snapshot.isEmpty()||snapshot.equals(List.of("alice","bob")));
                if(disband)assertFalse(messages.findById(message.getMessageId()).isPresent());
                else assertEquals(!snapshot.isEmpty(),messages.findById(message.getMessageId()).isPresent());
                assertThrows(GroupPermissionException.class,()->store.saveForMember(new GroupMessage("bob",id,"after")));
                if(!disband)groups.disbandGroup("alice",id);
            }
        } finally {pool.shutdownNow();}
        try(var c=db.openConnection();var s=c.createStatement();var r=s.executeQuery("PRAGMA foreign_key_check")){assertFalse(r.next());}
    }
}
