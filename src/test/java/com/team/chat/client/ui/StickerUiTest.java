package com.team.chat.client.ui;

import com.team.chat.client.sticker.StickerCatalog;
import javax.swing.*;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class StickerUiTest {
    @Test void selectionRemovalAndAcknowledgementKeepUnsentText() throws Exception {
        SwingUtilities.invokeAndWait(()->{
            JTextArea text=new JTextArea("还没发的草稿");
            var composer=new StickerComposer(text);
            var hello=StickerCatalog.ALL.get(0);var laugh=StickerCatalog.ALL.get(1);
            composer.select(hello);assertEquals(hello.token(),composer.content());
            composer.acknowledge(laugh.token());assertEquals(hello.token(),composer.content());
            composer.acknowledge(hello.token());assertEquals("还没发的草稿",composer.content());
            composer.select(laugh);composer.clearSticker();assertEquals("还没发的草稿",composer.content());
            text.setText("新草稿");composer.acknowledge("还没发的草稿");assertEquals("新草稿",composer.content());
        });
    }
    @Test void onlyWholeKnownTokensBecomeImages() {
        var token=StickerCatalog.ALL.get(0).token();
        assertTrue(StickerCatalog.parse(token).isPresent());
        assertTrue(StickerCatalog.parse("看看 "+token).isEmpty());
        assertTrue(StickerCatalog.parse("[表情包·小企鹅99·在呢]").isEmpty());
        assertInstanceOf(JLabel.class,MessageContent.view(token,true,300));
        assertInstanceOf(JTextArea.class,MessageContent.view("https://example.invalid/image.png",false,300));
    }
    @Test void packagedAtlasHasSixSquareCellsAndRealTransparency() throws Exception {
        try(var in=getClass().getResourceAsStream("/com/team/chat/client/stickers/fox-v1.png")){
            assertNotNull(in);var image=ImageIO.read(in);
            assertEquals(image.getWidth()/3,image.getHeight()/2);
            assertTrue(image.getColorModel().hasAlpha());assertEquals(0,image.getRGB(0,0)>>>24);
            for(var sticker:StickerCatalog.ALL)assertEquals(156,StickerAssets.icon(sticker.cell(),156).getIconWidth());
        }
    }
    @Test void legacyMessagesKeepTheirOriginalStickerPack() {
        var old=StickerCatalog.parse("[表情包·小企鹅1·在呢]").orElseThrow();
        var current=StickerCatalog.ALL.get(0);
        assertNotEquals(old.pack(),current.pack());
        assertEquals("[表情包·小企鹅1·在呢]",old.token());
        assertEquals("[表情包·纸狐1·在呢]",current.token());
        assertInstanceOf(JLabel.class,MessageContent.view(old.token(),false,300));
        assertNotNull(getClass().getResource("/com/team/chat/client/stickers/penguin-v1.png"));
    }
}
