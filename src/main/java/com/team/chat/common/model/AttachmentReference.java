package com.team.chat.common.model;

import java.io.Serializable;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Public metadata embedded in a conversation. Never carries a server filesystem path. */
public record AttachmentReference(String id,String name,long size,String sha256) implements Serializable {
    private static final long serialVersionUID=1L;
    public static final long MAX_SIZE=10L*1024*1024;
    public AttachmentReference{
        if(!UUID.fromString(id).toString().equals(id))throw new IllegalArgumentException("Invalid attachment ID");
        if(name==null||name.isBlank()||name.length()>255||name.equals(".")||name.equals("..")
                ||name.matches(".*[\\p{Cntrl}<>:\"/\\\\|?*].*")||size<0||size>MAX_SIZE
                ||sha256==null||!sha256.matches("[0-9a-f]{64}"))throw new IllegalArgumentException("Invalid attachment metadata");
    }
    public String token(){return "[附件1|"+id+"|"+size+"|"+sha256+"|"+Base64.getUrlEncoder().withoutPadding().encodeToString(name.getBytes(StandardCharsets.UTF_8))+"]";}
    public static Optional<AttachmentReference> parse(String text){
        if(text==null||text.length()>1600||!text.startsWith("[附件1|")||!text.endsWith("]"))return Optional.empty();
        try{
            var fields=text.substring(1,text.length()-1).split("\\|",-1);if(fields.length!=5)return Optional.empty();
            var result=new AttachmentReference(fields[1],new String(Base64.getUrlDecoder().decode(fields[4]),StandardCharsets.UTF_8),Long.parseLong(fields[2]),fields[3]);
            return result.token().equals(text)?Optional.of(result):Optional.empty();
        }catch(RuntimeException invalid){return Optional.empty();}
    }
}
