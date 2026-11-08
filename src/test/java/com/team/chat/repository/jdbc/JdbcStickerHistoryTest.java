package com.team.chat.repository.jdbc;

import com.team.chat.client.sticker.StickerCatalog;
import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import com.team.chat.database.*;
import com.team.chat.service.*;
import java.nio.file.Path;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.*;

/** Keep database history/calendar kinds aligned with C's actual whole-token renderer. */
class JdbcStickerHistoryTest {
    @TempDir Path directory;
    private JdbcHistoryQuery query;
    private long groupId;
    private final List<String> stickers = new ArrayList<>();
    private final List<String> text = List.of("ordinary text", "[表情包·纸狐1·hello]",
            "文字 [表情包·纸狐1·在呢]", "[表情包·纸城1·见信啦]多余文字", "[表情包·未知99·在呢]");

    private void setup(boolean group) throws Exception {
        var database = new DatabaseManager(directory.resolve("sticker-history.db"));
        new SchemaInitializer(database).initialize();
        var users = new JdbcUserRepository(database);
        for (String user : List.of("alice", "bob")) users.save(new User(null, user, "hash", "salt", user, 1));
        var groups = new GroupService(new JdbcGroupRepository(database), users);
        groupId = groups.createGroup("alice", "sticker history").id(); groups.joinGroup("bob", groupId);
        query = new JdbcHistoryQuery(database);
        StickerCatalog.AVAILABLE.forEach(sticker -> stickers.add(sticker.token()));
        StickerCatalog.ALL.forEach(sticker -> stickers.add("[表情包·小企鹅1·" + sticker.label() + "]"));
        for (String value : stickers) assertTrue(StickerCatalog.parse(value).isPresent());
        for (String value : text) assertTrue(StickerCatalog.parse(value).isEmpty());
        var messages = new MessageService(new JdbcMessageRepository(database));
        for (String value : stickers) save(messages, group, value, "2026-11-06T12:00:00Z");
        for (String value : text) save(messages, group, value, "2026-11-07T12:00:00Z");
    }

    private void save(MessageService messages, boolean group, String value, String time) throws Exception {
        String id = UUID.randomUUID().toString(); long timestamp = Instant.parse(time).toEpochMilli();
        if (group) messages.saveGroup(new GroupMessage(id, "alice", groupId, value, timestamp, 1));
        else messages.savePrivate(new PrivateMessage(id, "alice", "bob", value, timestamp, 1, "PENDING"));
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void knownWholeTokensAreStickersAndUnknownOrMixedContentIsText(boolean group) throws Exception {
        setup(group);
        var actualStickers = history(group, HistoryFilter.Kind.STICKERS);
        assertEquals(new HashSet<>(stickers), new HashSet<>(actualStickers));
        assertEquals(stickers.size(), actualStickers.size());
        var actualText = history(group, HistoryFilter.Kind.TEXT);
        assertEquals(new HashSet<>(text), new HashSet<>(actualText));
        assertEquals(text.size(), actualText.size());
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void calendarUsesExactlyTheSameClassificationAsHistory(boolean group) throws Exception {
        setup(group);
        long[] stickerDays = days(group, HistoryFilter.Kind.STICKERS);
        assertEquals(stickers.size(), stickerDays[5]); assertEquals(0, stickerDays[6]);
        assertEquals(stickers.size(), Arrays.stream(stickerDays).sum());
        long[] textDays = days(group, HistoryFilter.Kind.TEXT);
        assertEquals(0, textDays[5]); assertEquals(text.size(), textDays[6]);
        assertEquals(text.size(), Arrays.stream(textDays).sum());
    }

    private List<String> history(boolean group, HistoryFilter.Kind kind) throws Exception {
        var filter = new HistoryFilter(0, Long.MAX_VALUE, "", kind);
        var request = new HistoryRequestMessage("forged", group ? MessageType.GROUP_CHAT : MessageType.PRIVATE_CHAT,
                group ? null : "alice", group ? groupId : 0, 100, null, filter, null);
        return query.query("bob", request).entries().stream().map(HistoryEntry::content).toList();
    }
    private long[] days(boolean group, HistoryFilter.Kind kind) throws Exception {
        var request = new HistoryDaysRequestMessage("forged", group ? MessageType.GROUP_CHAT : MessageType.PRIVATE_CHAT,
                group ? null : "alice", group ? groupId : 0, "2026-11", "UTC", "", kind);
        return query.days("bob", request);
    }
}
