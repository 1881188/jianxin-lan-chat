package com.team.chat.client.ui;

import com.team.chat.client.network.MockChatGateway;
import com.team.chat.common.model.GroupMessage;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import javax.swing.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/** Unread state must remain visible even when row text needs truncation. */
class GroupUnreadBadgeLayoutTest {
    @Test void unreadDotRemainsInsideActualScrollingViewportAtMinimumWindowSize() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            try (var gateway = new MockChatGateway()) {
                var window = new GroupChatWindow(null, gateway, "alice", true);
                try {
                    GroupConversationStore store = field(window, "store", GroupConversationStore.class);
                    @SuppressWarnings("unchecked")
                    JList<GroupConversationStore.Conversation> list = field(window, "groups", JList.class);
                    @SuppressWarnings("unchecked")
                    DefaultListModel<GroupConversationStore.Conversation> model = field(window, "model", DefaultListModel.class);
                    for(int i=0;i<12;i++){
                        var group=store.open(81+i,"这是一个很长的群聊名称以检查滚动条和未读红点是否会互相遮挡"+i);
                        store.receive(new GroupMessage("bob",81+i,"收到一条很长的群消息摘要。".repeat(12)),99L,true,"alice");
                        model.addElement(group);
                    }
                    for(double scale:new double[]{2.0/3,.75,1}){
                        window.setSize((int)Math.round(1536*scale)+16,(int)Math.round(1024*scale)+39);
                        layoutTree(window);
                        JViewport viewport=(JViewport)list.getParent();
                        JScrollPane scroll=(JScrollPane)viewport.getParent();
                        assertTrue(scroll.getVerticalScrollBar().isVisible(),"Exercise real scrolling sidebar");
                        Rectangle cell=list.getCellBounds(0,0);
                        JPanel row=(JPanel)list.getCellRenderer().getListCellRendererComponent(list,model.firstElement(),0,false,false);
                        row.setSize(cell.getSize());layoutTree(row);
                        JLabel badge=findBadge(row);assertNotNull(badge);
                        Rectangle badgeBounds=SwingUtilities.convertRectangle(badge.getParent(),badge.getBounds(),row);
                        badgeBounds.translate(cell.x,cell.y);
                        assertTrue(viewport.getViewRect().contains(badgeBounds),
                                ()->"Unread dot outside viewport: list="+list.getSize()+", view="+viewport.getViewRect()+", dot="+badgeBounds);
                        BufferedImage image=new BufferedImage(viewport.getWidth(),viewport.getHeight(),BufferedImage.TYPE_INT_RGB);
                        Graphics2D graphics=image.createGraphics();
                        graphics.setClip(0,0,image.getWidth(),image.getHeight());
                        // Paint the actual cell at its viewport-relative position without requiring
                        // a visible native window/peer in the test runner.
                        graphics.translate(cell.x-viewport.getViewPosition().x,cell.y-viewport.getViewPosition().y);
                        row.printAll(graphics);graphics.dispose();
                        Point centre=SwingUtilities.convertPoint(badge,badge.getWidth()/2,badge.getHeight()/2,row);
                        centre.translate(cell.x-viewport.getViewPosition().x,cell.y-viewport.getViewPosition().y);
                        assertEquals(0xA63832,image.getRGB(centre.x,centre.y)&0xFFFFFF,"Actual viewport must display the red dot");
                    }
                }catch(ReflectiveOperationException error){throw new AssertionError(error);}
                finally{window.dispose();}
            }
        });
    }

    @Test void longGroupNameDoesNotPushUnreadDotOutsideTheVisibleRow() throws Exception {
        checkRows("这是一个用于检查未读提示不会被长群名挤出侧边栏的四十字以内群聊名称", "你好");
    }

    @Test void longMessagePreviewDoesNotPushUnreadDotOutsideTheVisibleRow() throws Exception {
        checkRows("测试群", "这是一条很长的群消息摘要，应当截断文字而保留右侧未读红点。".repeat(8));
    }

    @Test void ordinaryUnreadDotIsVisibleOnBothSelectedAndUnselectedPaper() throws Exception {
        checkRows("测试群", "你好");
    }

    private void checkRows(String title, String preview) throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            try (var gateway = new MockChatGateway()) {
                var window = new GroupChatWindow(null, gateway, "alice", true);
                try {
                    GroupConversationStore store = field(window, "store", GroupConversationStore.class);
                    var conversation = store.open(81, title);
                    // Incoming message in a different, non-visible conversation creates unread state.
                    assertTrue(store.receive(new GroupMessage("bob", 81, preview), 82L, true, "alice"));
                    assertTrue(store.unread(81));
                    Field scaleField = GroupChatWindow.class.getDeclaredField("uiScale");
                    scaleField.setAccessible(true);
                    Method renderer = GroupChatWindow.class.getDeclaredMethod("groupRow", GroupConversationStore.Conversation.class, int.class, boolean.class);
                    renderer.setAccessible(true);
                    // The smallest supported window, the usual laptop window, and full design size.
                    for (double scale : new double[]{2.0 / 3, .75, 1.0}) {
                        scaleField.setDouble(window, scale);
                        for (boolean selected : new boolean[]{false, true}) {
                            JPanel row = (JPanel) renderer.invoke(window, conversation, 0, selected);
                            // Reserve scrollbar width, as in the real sidebar viewport.
                            row.setSize((int)Math.round(343 * scale), (int)Math.round(111 * scale));
                            layoutTree(row);
                            JLabel badge = findBadge(row);
                            assertNotNull(badge, "An incoming message must produce an unread icon");
                            Rectangle visibleBadge = SwingUtilities.convertRectangle(badge.getParent(), badge.getBounds(), row);
                            assertTrue(new Rectangle(0, 0, row.getWidth(), row.getHeight()).contains(visibleBadge),
                                    () -> "Unread icon clipped: scale=" + scale + ", selected=" + selected + ", badge=" + visibleBadge + ", row=" + row.getSize());
                            BufferedImage image = new BufferedImage(row.getWidth(), row.getHeight(), BufferedImage.TYPE_INT_RGB);
                            Graphics2D graphics = image.createGraphics();
                            graphics.setColor(new Color(0x203557));graphics.fillRect(0, 0, image.getWidth(), image.getHeight());
                            row.printAll(graphics);graphics.dispose();
                            Point centre = SwingUtilities.convertPoint(badge, badge.getWidth()/2, badge.getHeight()/2, row);
                            assertEquals(0xA63832, image.getRGB(centre.x, centre.y) & 0xFFFFFF,
                                    "The red centre must actually be painted, including on selected paper");
                        }
                    }
                } catch (ReflectiveOperationException error) {
                    throw new AssertionError(error);
                } finally { window.dispose(); }
            }
        });
    }

    private static <T> T field(Object instance, String name, Class<T> type) throws ReflectiveOperationException {
        Field field = instance.getClass().getDeclaredField(name);field.setAccessible(true);return type.cast(field.get(instance));
    }

    private static void layoutTree(Container parent) {
        parent.doLayout();
        for (Component child : parent.getComponents()) if (child instanceof Container container) layoutTree(container);
    }

    private static JLabel findBadge(Container parent) {
        for (Component child : parent.getComponents()) {
            if (child instanceof JLabel label && label.getIcon() instanceof UnreadDot) return label;
            if (child instanceof Container container) { JLabel found = findBadge(container);if(found != null)return found; }
        }
        return null;
    }
}
