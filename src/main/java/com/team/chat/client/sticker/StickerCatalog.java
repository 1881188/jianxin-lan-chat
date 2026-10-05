package com.team.chat.client.sticker;

import java.util.List;
import java.util.Optional;

/** Versioned, built-in sticker identities carried as ordinary chat text; no remote image loading. */
public final class StickerCatalog {
    public record Sticker(String id, String label, int cell, String pack) {
        public Sticker(String id,String label,int cell){this(id,label,cell,"纸狐1");}
        public String token() { return "[表情包·" + pack + "·" + label + "]"; }
    }
    public static final List<Sticker> ALL = List.of(new Sticker("hello","在呢",0),
            new Sticker("laugh","笑不活了",1),new Sticker("meh","无语了",2),
            new Sticker("like","稳了",3),new Sticker("sleep","已躺平",4),new Sticker("confused","啊？",5));
    public static final Sticker GREETING=new Sticker("postal-hello","见信啦",0,"纸城1");
    public static final List<Sticker> AVAILABLE=java.util.stream.Stream.concat(java.util.stream.Stream.of(GREETING),ALL.stream()).toList();
    private static final List<Sticker> LEGACY = ALL.stream().map(s->new Sticker(s.id(),s.label(),s.cell(),"小企鹅1")).toList();
    private StickerCatalog() { }
    public static Optional<Sticker> parse(String text) { return java.util.stream.Stream.concat(AVAILABLE.stream(),LEGACY.stream()).filter(s -> s.token().equals(text)).findFirst(); }
    public static String summary(String text) { return parse(text).map(s -> "[表情] " + s.label()).orElse(text); }
}
