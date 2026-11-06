package com.team.chat.common.exception;
/** An authenticated user needs the other person's accepted friendship for a new private send. */
public final class FriendRequiredException extends IllegalArgumentException {
    public FriendRequiredException(){super("请先发送好友申请，待对方同意后再私聊");}
}
