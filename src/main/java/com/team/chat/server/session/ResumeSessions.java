package com.team.chat.server.session;

import com.team.chat.common.exception.*;
import com.team.chat.common.model.*;
import com.team.chat.common.protocol.ErrorCode;
import com.team.chat.server.network.ClientSession;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/** Server-lifetime credentials. Only digests stay here; a restart intentionally requires password login. */
public final class ResumeSessions {
    private static final int MAX_CREDENTIALS=1024;
    private static final class Entry {
        final UserSummary user;final byte[] digest;ClientSession owner;long until;
        Entry(UserSummary user,byte[] digest,ClientSession owner,long until){this.user=user;this.digest=digest;this.owner=owner;this.until=until;}
    }
    private final LinkedHashMap<String,Entry> entries=new LinkedHashMap<>();
    private final SessionManager sessions;private final long ttlNanos;private final LongSupplier clock;private final SecureRandom random=new SecureRandom();
    public ResumeSessions(SessionManager sessions){this(sessions,TimeUnit.MINUTES.toNanos(30),System::nanoTime);}
    public ResumeSessions(SessionManager sessions,long ttlNanos,LongSupplier clock){if(ttlNanos<=0)throw new IllegalArgumentException();this.sessions=sessions;this.ttlNanos=ttlNanos;this.clock=clock;}
    private void prune(){long now=clock.getAsLong();entries.values().removeIf(entry->now-entry.until>=0);}
    private long expiry(){return System.currentTimeMillis()+TimeUnit.NANOSECONDS.toMillis(ttlNanos);}
    public synchronized SessionTokenMessage issue(UserSummary user,ClientSession owner){
        if(!owner.username().filter(user.username()::equals).isPresent()||sessions.find(user.username()).filter(current->current!=owner).isPresent())throw new IllegalStateException("Not the authenticated session");prune();
        if(!entries.containsKey(user.username())&&entries.size()>=MAX_CREDENTIALS){
            var iterator=entries.entrySet().iterator();while(iterator.hasNext())if(iterator.next().getValue().owner.isClosed()){iterator.remove();break;}
            if(entries.size()>=MAX_CREDENTIALS)throw new IllegalStateException("Recovery capacity reached");
        }
        byte[] bytes=new byte[32];random.nextBytes(bytes);String token=Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);Arrays.fill(bytes,(byte)0);
        entries.put(user.username(),new Entry(user,digest(token),owner,clock.getAsLong()+ttlNanos));return new SessionTokenMessage(user.username(),token,expiry());
    }
    public synchronized boolean resume(ResumeRequestMessage request,ClientSession candidate)throws DuplicateLoginException,IOException {
        request.validateFields();prune();var entry=entries.get(request.getUsername());
        if(candidate.username().isPresent()||entry==null||!MessageDigest.isEqual(entry.digest,digest(request.getToken())))return false;
        // Only this token's prior connection can be replaced; a new password login cannot be displaced.
        sessions.bindAndSendResumeResult(entry.user,candidate,entry.owner,new ResumeResultMessage(request.getMessageId(),ErrorCode.OK,"连接与登录已恢复",entry.user.username(),expiry()));
        entry.owner=candidate;entry.until=clock.getAsLong()+ttlNanos;return true;
    }
    public synchronized void revoke(ClientSession session){session.username().ifPresent(user->{var entry=entries.get(user);if(entry!=null&&entry.owner==session)entries.remove(user);});}
    private static byte[] digest(String value){try{return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.US_ASCII));}catch(NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}}
}
