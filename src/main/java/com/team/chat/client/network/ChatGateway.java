package com.team.chat.client.network;

import java.nio.file.Path;

/**
 * Swing 界面访问客户端的唯一操作入口；真实客户端与 Mock 实现共用此契约。
 * 连接、发送、文件读取及资源清理不得在 EDT 中等待 I/O。
 * 业务结果通过 {@link ClientEventListener} 在 EDT 中异步通知。
 */
public interface ChatGateway extends AutoCloseable {
    default void cancelReconnect(){logout();}
    default void requestHistoryDays(com.team.chat.common.model.HistoryDaysRequestMessage request){throw new UnsupportedOperationException("当前版本尚未支持日历记录，请统一更新");}
    default void cancelHistoryDays(String id){}
    default void requestFriend(com.team.chat.common.model.FriendRequestMessage request){throw new UnsupportedOperationException("此网关尚未支持好友申请");}
    default void cancelFriend(String id){}
    default java.util.concurrent.CompletableFuture<com.team.chat.common.model.AttachmentResultMessage> attachment(com.team.chat.common.model.AttachmentRequestMessage request){
        return java.util.concurrent.CompletableFuture.failedFuture(new UnsupportedOperationException("此模式不支持真实附件，请使用新版真实连接"));
    }
    default void requestContacts(com.team.chat.common.model.ContactRequestMessage request){throw new UnsupportedOperationException("联系人资料尚未接线");}
    default void cancelContacts(String requestId){}
    default void requestDeliverySync(com.team.chat.common.model.DeliverySyncRequestMessage request) { throw new UnsupportedOperationException("离线投递尚未接线"); }
    default void acknowledgeDelivery(com.team.chat.common.model.DeliveryAckMessage request) { throw new UnsupportedOperationException("离线投递尚未接线"); }
    default void cancelDelivery(String requestId) { }
    /** Abort an overloaded receiver; do not acknowledge discarded deliveries. */
    default void abortDelivery() { logout(); }
    /** 使用公共 UDP 发现协议寻找服务器并建立连接。 */
    void discoverAndConnect();

    /** 使用手动指定的服务器地址连接，作为发现失败时的回退入口。 */
    void connect(String host, int port);

    /** 密码只用于请求，不得写入日志或长期保存在界面状态中。 */
    void register(String username, String password, String nickname);

    void login(String username, String password);

    void sendPrivate(String receiver, String content);

    void sendGroup(long groupId, String content);

    /** Register the request ID in the UI before invoking this asynchronous operation. */
    default void requestGroup(com.team.chat.common.model.GroupRequestMessage request) {
        throw new UnsupportedOperationException("此网关尚未支持群管理");
    }
    /** Cancels response handling only; a server-side write may already have completed. */
    default void cancelGroup(String requestId) { }

    /** Caller constructs the request first, registering its ID before this asynchronous operation. */
    default void requestHistory(com.team.chat.common.model.HistoryRequestMessage request) {
        throw new UnsupportedOperationException("此网关尚未支持历史查询");
    }

    /** Cancels local response handling only; the server may already be processing the request. */
    default void cancelHistory(String requestId) { }

    void requestFile(String receiver, Path file);

    void acceptFile(String transferId, Path saveTo);

    void rejectFile(String transferId);

    default void cancelFile(String transferId) { }

    /** 发起退出；关闭窗口时还应调用继承自 AutoCloseable 的 close。 */
    void logout();

    /** 实现应避免重复注册同一个监听器。 */
    void addListener(ClientEventListener listener);

    void removeListener(ClientEventListener listener);
}
