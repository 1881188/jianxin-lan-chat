package com.team.chat.server;

import com.team.chat.common.exception.DatabaseOperationException;
import com.team.chat.common.exception.GroupPermissionException;
import com.team.chat.common.model.ChatGroup;
import com.team.chat.database.DatabaseManager;
import com.team.chat.database.SchemaInitializer;
import com.team.chat.repository.jdbc.JdbcGroupRepository;
import com.team.chat.repository.jdbc.JdbcUserRepository;
import com.team.chat.service.GroupService;
import java.util.List;

/** Explicit local setup tool; never creates accounts or runs as part of normal startup. */
public final class FixedGroupSetupMain {
    public static final String GROUP_NAME = "阶段二测试群";
    public static final List<String> MEMBERS = List.of("alice_test", "bob_test", "carol_test");
    private FixedGroupSetupMain() { }

    public static ChatGroup initialize(DatabaseManager database)
            throws DatabaseOperationException, GroupPermissionException {
        new SchemaInitializer(database).initialize();
        var service = new GroupService(new JdbcGroupRepository(database), new JdbcUserRepository(database));
        return service.ensureFixedGroup(GROUP_NAME, MEMBERS.get(0), MEMBERS.subList(1, MEMBERS.size()));
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 0) throw new IllegalArgumentException("Usage: FixedGroupSetupMain (no arguments)");
        var database = new DatabaseManager();
        System.out.println("SQLite database: " + database.databasePath());
        try {
            ChatGroup group = initialize(database);
            System.out.println("Fixed group ready. Group ID: " + group.id());
            System.out.println("Group name: " + group.name());
            System.out.println("Members: " + String.join(", ", MEMBERS));
            System.out.println("Open 群聊空间 -> 打开群会话 on each client and enter this group ID.");
        } catch (GroupPermissionException missingUser) {
            System.err.println("初始化未完成：请先在真实客户端注册 alice_test、bob_test、carol_test，再运行本工具。");
            throw missingUser;
        }
    }
}
