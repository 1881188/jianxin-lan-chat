package com.team.chat.client.ui;

import java.awt.Dimension;
import java.awt.geom.Rectangle2D;
import java.util.List;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MessageContentLayoutTest {
    @Test
    void shortChineseMessagesKeepTheirLastCharactersOnTheSameLineAtSupportedScales() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            for (double scale : new double[]{.66, .76, 1., 1.5}) {
                int available = (int) Math.round(670 * scale);
                for (String content : List.of("周末一起去看展吗？", "好呀！看完还可以散散步。", "那就这么说定啦。")) {
                    JTextArea area = layout(content, available, scale);
                    Rectangle2D first = position(area, 0);
                    Rectangle2D end = position(area, content.length());
                    assertEquals(first.getY(), end.getY(), .01,
                            "A short Chinese message must not wrap its final punctuation at scale " + scale);
                    assertTrue(end.getMaxY() <= area.getHeight() - area.getInsets().bottom,
                            "The last line must remain inside the paper's content area");
                    assertTrue(area.getWidth() <= available);
                }
            }
        });
    }

    @Test
    void longChineseMessagesWrapAndGrowVerticallyWithoutClippingTheirLastLine() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            for (double scale : new double[]{.66, .76, 1., 1.5}) {
                int available = (int) Math.round(350 * scale);
                String sentence = "这是一条需要自动换行的中文聊天消息。";
                JTextArea shortMessage = layout("你好！", available, scale);
                JTextArea mediumMessage = layout(sentence.repeat(5), available, scale);
                JTextArea longMessage = layout(sentence.repeat(20), available, scale);
                assertTrue(mediumMessage.getHeight() > shortMessage.getHeight());
                assertTrue(longMessage.getHeight() > mediumMessage.getHeight());
                for (JTextArea area : List.of(mediumMessage, longMessage)) {
                    Rectangle2D first = position(area, 0);
                    Rectangle2D end = position(area, area.getDocument().getLength());
                    assertTrue(end.getY() > first.getY(), "Long messages must wrap at the available width");
                    assertTrue(end.getMaxY() <= area.getHeight() - area.getInsets().bottom,
                            "Wrapped text must not be clipped at scale " + scale);
                    assertTrue(area.getWidth() <= available, "Wrapping must not widen the conversation");
                }
            }
        });
    }

    private static JTextArea layout(String content, int available, double scale) {
        JTextArea area = assertInstanceOf(JTextArea.class, MessageContent.view(content, false, available, scale));
        Dimension measured = area.getPreferredSize();
        area.setSize(measured);
        area.doLayout();
        return area;
    }

    private static Rectangle2D position(JTextArea area, int offset) {
        try {
            return area.modelToView2D(offset);
        } catch (javax.swing.text.BadLocationException impossible) {
            throw new AssertionError("The message offset must resolve to a visible text position", impossible);
        }
    }
}
