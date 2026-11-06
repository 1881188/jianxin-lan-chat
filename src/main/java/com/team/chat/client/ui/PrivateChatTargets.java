package com.team.chat.client.ui;

import com.team.chat.common.model.UserSummary;
import java.util.List;
import java.util.Map;

/** Opens a local target without requiring a prior online event; registration remains server-validated. */
final class PrivateChatTargets {
    private PrivateChatTargets() { }

    static UserSummary open(String input, String self, List<UserSummary> online, Map<String,UserSummary> contacts) {
        String username=normalize(input,self);
        UserSummary current=online.stream().filter(user->user.username().equals(username)).findFirst().orElse(null);
        UserSummary known=contacts.get(username);
        UserSummary target=current!=null?current:new UserSummary(username,known==null?username:known.nickname(),"OFFLINE");
        contacts.put(username,target);
        return target;
    }
    static String normalize(String input,String self){
        String username=input==null?"":input.strip();
        if(username.isBlank()||username.length()>100)
            throw new IllegalArgumentException("请输入对方的完整账号（1–100 个字符）");
        if(username.equals(self))throw new IllegalArgumentException("请输入其他用户的账号");
        return username;
    }
}
