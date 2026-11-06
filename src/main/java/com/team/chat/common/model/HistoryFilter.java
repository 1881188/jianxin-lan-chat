package com.team.chat.common.model;

import java.io.Serializable;

public record HistoryFilter(long fromInclusive,long toExclusive,String keyword,Kind kind)implements Serializable {
    private static final long serialVersionUID=1L;
    public enum Kind{ALL,TEXT,FILES,STICKERS}
    public HistoryFilter{
        if(fromInclusive<0||toExclusive<=fromInclusive||keyword==null||keyword.length()>100||kind==null)throw new IllegalArgumentException("Invalid history filter");
    }
    public static HistoryFilter all(){return new HistoryFilter(0,Long.MAX_VALUE,"",Kind.ALL);}
    public boolean isAll(){return fromInclusive==0&&toExclusive==Long.MAX_VALUE&&keyword.isEmpty()&&kind==Kind.ALL;}
}
