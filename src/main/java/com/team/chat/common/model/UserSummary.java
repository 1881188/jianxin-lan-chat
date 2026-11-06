package com.team.chat.common.model;

import java.io.Serial;
import java.io.Serializable;
import java.util.Objects;

/** Public network DTO; excludes passwords and persistence entities. */
public record UserSummary(String username, String nickname, String status,String remark,com.team.chat.common.protocol.FriendState friendship) implements Serializable {
    @Serial private static final long serialVersionUID = 1L;
    public UserSummary {
        Objects.requireNonNull(username, "username");
        Objects.requireNonNull(nickname, "nickname");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(friendship,"friendship");
        if(remark!=null&&(remark.isBlank()||remark.length()>40))throw new IllegalArgumentException("Invalid personal remark");
    }
    public UserSummary(String username,String nickname,String status){this(username,nickname,status,null,com.team.chat.common.protocol.FriendState.NONE);}
    public UserSummary(String username,String nickname,String status,String remark){this(username,nickname,status,remark,com.team.chat.common.protocol.FriendState.NONE);}
    public String displayName(){return remark!=null?remark:nickname.isBlank()?username:nickname;}
    public String getUsername() { return username; }
    public String getNickname() { return nickname; }
    public String getStatus() { return status; }
}
