package com.team.chat.client.file;

import java.nio.file.Path;

/** Local UI snapshot; never serialized or sent to the server. */
public record FileTransferUpdate(String id, String peer, String name, boolean outgoing,
        Phase phase, long transferred, long total, String detail, Path savedTo) {
    public enum Phase {
        PREPARING("准备文件"), REQUESTED("等待接收"), TRANSFERRING("传输中"), VERIFYING("等待最终确认"),
        COMPLETED("传输完成"), REJECTED("已拒绝"), FAILED("未完成");
        private final String label;
        Phase(String label) { this.label = label; }
        public String label() { return label; }
        public boolean terminal() { return this == COMPLETED || this == REJECTED || this == FAILED; }
    }
}
