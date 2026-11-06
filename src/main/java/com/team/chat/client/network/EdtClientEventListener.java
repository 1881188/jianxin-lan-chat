package com.team.chat.client.network;

import com.team.chat.common.model.FileMessage;
import com.team.chat.common.model.GroupMessage;
import com.team.chat.common.model.PrivateMessage;
import com.team.chat.common.model.ResultMessage;
import com.team.chat.common.model.UserSummary;
import java.util.List;
import java.util.Objects;
import javax.swing.SwingUtilities;

/**
 * 将来自接收线程或 Mock 的事件异步排入 EDT，避免网络线程操作 Swing。
 * 即使调用者已在 EDT，也排队而不内联执行，保持单一生产线程的事件顺序。
 * 监听器注册/移除和网关生命周期由未来的网关实现负责。
 */
public final class EdtClientEventListener implements ClientEventListener {
    public void onServerEndpoint(String host,int port){SwingUtilities.invokeLater(()->delegate.onServerEndpoint(host,port));}
    public void onReconnectScheduled(int attempt,long delayMillis){SwingUtilities.invokeLater(()->delegate.onReconnectScheduled(attempt,delayMillis));}
    public void onSessionResumed(){SwingUtilities.invokeLater(delegate::onSessionResumed);}
    public void onSessionRecoveryFailed(String reason){SwingUtilities.invokeLater(()->delegate.onSessionRecoveryFailed(reason));}
    public void onHistoryDaysResult(com.team.chat.common.model.HistoryDaysResultMessage result){Objects.requireNonNull(result);SwingUtilities.invokeLater(()->delegate.onHistoryDaysResult(result));}
    public void onFriendResult(com.team.chat.common.model.FriendResultMessage result){Objects.requireNonNull(result);SwingUtilities.invokeLater(()->delegate.onFriendResult(result));}
    public void onContactResult(com.team.chat.common.model.ContactResultMessage result){Objects.requireNonNull(result);SwingUtilities.invokeLater(()->delegate.onContactResult(result));}
    public void onDeliveryPush(com.team.chat.common.model.DeliveryPushMessage message) {
        Objects.requireNonNull(message);SwingUtilities.invokeLater(()->delegate.onDeliveryPush(message));
    }
    public void onDeliverySyncResult(com.team.chat.common.model.DeliverySyncResultMessage result) {
        Objects.requireNonNull(result);SwingUtilities.invokeLater(()->delegate.onDeliverySyncResult(result));
    }
    public void onDeliveryAckResult(com.team.chat.common.model.DeliveryAckResultMessage result) {
        Objects.requireNonNull(result);SwingUtilities.invokeLater(()->delegate.onDeliveryAckResult(result));
    }
    @Override public void onGroupResult(com.team.chat.common.model.GroupResultMessage result) {
        Objects.requireNonNull(result);
        SwingUtilities.invokeLater(() -> delegate.onGroupResult(result));
    }
    @Override public void onFileTransferUpdated(com.team.chat.client.file.FileTransferUpdate update) {
        Objects.requireNonNull(update);
        SwingUtilities.invokeLater(() -> delegate.onFileTransferUpdated(update));
    }
    private final ClientEventListener delegate;

    public EdtClientEventListener(ClientEventListener delegate) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    @Override
    public void onConnectionStateChanged(ClientConnectionState state) {
        Objects.requireNonNull(state, "state");
        SwingUtilities.invokeLater(() -> delegate.onConnectionStateChanged(state));
    }

    @Override public void onPrivateMessageSent(PrivateMessage message) {
        Objects.requireNonNull(message, "message");
        SwingUtilities.invokeLater(() -> delegate.onPrivateMessageSent(message));
    }

    @Override
    public void onRegisterResult(ResultMessage result) {
        Objects.requireNonNull(result, "result");
        SwingUtilities.invokeLater(() -> delegate.onRegisterResult(result));
    }

    @Override public void onHistoryResult(com.team.chat.common.model.HistoryResultMessage result) {
        Objects.requireNonNull(result, "result");
        SwingUtilities.invokeLater(() -> delegate.onHistoryResult(result));
    }

    @Override
    public void onLoginResult(ResultMessage result) {
        Objects.requireNonNull(result, "result");
        SwingUtilities.invokeLater(() -> delegate.onLoginResult(result));
    }

    @Override
    public void onPrivateMessage(PrivateMessage message) {
        Objects.requireNonNull(message, "message");
        SwingUtilities.invokeLater(() -> delegate.onPrivateMessage(message));
    }

    @Override
    public void onGroupMessage(GroupMessage message) {
        Objects.requireNonNull(message, "message");
        SwingUtilities.invokeLater(() -> delegate.onGroupMessage(message));
    }

    @Override
    public void onOnlineUsersChanged(List<UserSummary> users) {
        List<UserSummary> snapshot = List.copyOf(users);
        SwingUtilities.invokeLater(() -> delegate.onOnlineUsersChanged(snapshot));
    }

    @Override
    public void onFileRequest(FileMessage message) {
        Objects.requireNonNull(message, "message");
        SwingUtilities.invokeLater(() -> delegate.onFileRequest(message));
    }

    @Override
    public void onFileProgress(String transferId, long transferred, long total) {
        Objects.requireNonNull(transferId, "transferId");
        SwingUtilities.invokeLater(() -> delegate.onFileProgress(transferId, transferred, total));
    }

    @Override
    public void onError(ResultMessage error) {
        Objects.requireNonNull(error, "error");
        SwingUtilities.invokeLater(() -> delegate.onError(error));
    }

    @Override
    public void onDisconnected(Throwable cause) {
        SwingUtilities.invokeLater(() -> delegate.onDisconnected(cause));
    }
}
