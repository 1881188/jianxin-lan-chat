package com.team.chat.client.network;

import com.team.chat.common.model.FileMessage;
import com.team.chat.common.model.GroupMessage;
import com.team.chat.common.model.PrivateMessage;
import com.team.chat.common.model.ResultMessage;
import com.team.chat.common.model.UserSummary;
import java.util.List;

/**
 * 真实网关与 Mock 的统一回调；通知 UI 前必须切换到 Swing EDT。
 * 回调应快速返回，不执行网络或文件 I/O。
 * 注册、登录和 ERROR 均使用 A 提供的 ResultMessage。
 */
public interface ClientEventListener {
    default void onServerEndpoint(String host,int port){}
    default void onReconnectScheduled(int attempt,long delayMillis){}
    default void onSessionResumed(){}
    default void onSessionRecoveryFailed(String reason){}
    default void onHistoryDaysResult(com.team.chat.common.model.HistoryDaysResultMessage result){}
    default void onFriendResult(com.team.chat.common.model.FriendResultMessage result){}
    default void onContactResult(com.team.chat.common.model.ContactResultMessage result){}
    default void onDeliveryPush(com.team.chat.common.model.DeliveryPushMessage message) { }
    default void onDeliverySyncResult(com.team.chat.common.model.DeliverySyncResultMessage result) { }
    default void onDeliveryAckResult(com.team.chat.common.model.DeliveryAckResultMessage result) { }
    default void onGroupResult(com.team.chat.common.model.GroupResultMessage result) { }
    /** Local file state snapshot. COMPLETED requires the server's final acknowledgement. */
    default void onFileTransferUpdated(com.team.chat.client.file.FileTransferUpdate update) { }
    /** Independent, correlated history page on EDT; never a realtime chat event. */
    default void onHistoryResult(com.team.chat.common.model.HistoryResultMessage result) { }
    /** Local connection events, not new wire messages; default preserves stage 0 consumers. */
    default void onConnectionStateChanged(ClientConnectionState state) { }

    /** Local send completion: bytes written, not a server delivery acknowledgement. */
    default void onPrivateMessageSent(PrivateMessage message) { }

    void onRegisterResult(ResultMessage result);

    void onLoginResult(ResultMessage result);

    void onPrivateMessage(PrivateMessage message);

    void onGroupMessage(GroupMessage message);

    /** users 为本次事件的稳定只读快照。 */
    void onOnlineUsersChanged(List<UserSummary> users);

    void onFileRequest(FileMessage message);

    /** 进度单位为字节；最终成功以 onFileTransferUpdated 的 COMPLETED 为准。 */
    void onFileProgress(String transferId, long transferred, long total);

    void onError(ResultMessage error);

    /** 主动正常断开时 cause 可为 null；界面不得直接展示异常堆栈。 */
    void onDisconnected(Throwable cause);
}
