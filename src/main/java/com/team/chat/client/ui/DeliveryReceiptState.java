package com.team.chat.client.ui;

import com.team.chat.common.model.*;

/** Per-connection evidence: legacy DELIVERED alone never proves application acknowledgement. */
final class DeliveryReceiptState {
    private boolean applicationConfirmations;

    boolean observe(ChatMessage message) {
        boolean supported = message instanceof DeliveryPushMessage
                || message instanceof DeliverySyncResultMessage result && result.isSuccess()
                || message instanceof DeliveryAckResultMessage result && result.isSuccess();
        if (!supported || applicationConfirmations) return false;
        applicationConfirmations = true;
        return true;
    }

    String label(PrivateMessage message, boolean saved, boolean demo) {
        if (demo) return "演示消息";
        if ("DELIVERED".equals(message.getDeliveryStatus()))
            return applicationConfirmations ? "接收端已确认 · 不代表已读" : "服务端标记已送达 · 不代表已读";
        return saved ? "服务器已保存，等待接收端确认" : "请求已写出，等待服务器保存";
    }

    void clear() { applicationConfirmations = false; }
}
