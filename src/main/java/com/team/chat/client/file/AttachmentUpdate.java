package com.team.chat.client.file;

import com.team.chat.common.model.*;
import java.nio.file.Path;

public record AttachmentUpdate(AttachmentTarget target,AttachmentReference reference,boolean upload,Phase phase,long done,
        String detail,Path savedTo,long started){
    public enum Phase {
        PREPARING("准备附件"),UPLOADING("正在上传"),SAVED("服务器已保存"),DOWNLOADING("正在下载"),DOWNLOADED("下载完成 · 校验通过"),FAILED("操作未完成"),CANCELLED("已取消");
        private final String label;Phase(String label){this.label=label;}public String label(){return label;}
        public boolean active(){return this==PREPARING||this==UPLOADING||this==DOWNLOADING;}
    }
}
