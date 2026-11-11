package com.team.chat.client.ui;

import com.team.chat.common.model.*;
import java.awt.*;
import java.awt.event.WindowEvent;
import java.lang.reflect.Field;
import java.time.*;
import java.util.*;
import java.util.List;
import javax.swing.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

class PrivateSidebarLayoutTest {
    @Test void timeStaysInsideViewportWithShortAndLongContactsAndUnreadDots() throws Exception {
        check(false);
    }

    @Test void timeStaysInsideViewportWhenScrollingSearchingAndResizing() throws Exception {
        check(true);
    }

    private void check(boolean scrolling) throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            ChatWindow window=new ChatWindow(true);
            try {
                DefaultListModel<UserSummary> people=field(window,"people");
                JList<UserSummary> list=field(window,"userList");
                Map<String,UserSummary> known=field(window,"knownContacts");
                Map<String,LinkedHashMap<String,PrivateMessage>> history=field(window,"history");
                Map<String,Integer> unread=field(window,"unread");
                JTextField search=field(window,"search");
                JPanel root=field(window,"root");((CardLayout)root.getLayout()).show(root,"main");
                if(scrolling)search.setText("contact");
                int count=scrolling?14:2;
                for(int i=0;i<count;i++){
                    String account="contact_"+i;
                    var person=new UserSummary(account,i==0?"小红":"一位昵称或备注很长的联系人需要保留右侧完整时间"+i,"OFFLINE");
                    known.put(account,person);people.addElement(person);
                    long time=LocalDate.now().minusDays(i%3).atTime(15,48).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
                    var message=new PrivateMessage(UUID.randomUUID().toString(),"alice",account,"一条较长的消息预览".repeat(20),time,1,"PENDING");
                    var records=new LinkedHashMap<String,PrivateMessage>();records.put(message.getMessageId(),message);history.put(account,records);
                }
                for(double scale:new double[]{2./3,.75,.8,.9,1,1.25}){
                    window.setSize((int)Math.round(1536*scale)+16,(int)Math.round(1024*scale)+39);
                    layout(window);
                    JViewport viewport=(JViewport)list.getParent();
                    JScrollPane scroll=(JScrollPane)viewport.getParent();
                    assertEquals(scrolling,scroll.getVerticalScrollBar().isVisible());
                    if(scrolling)viewport.setViewPosition(new Point(0,list.getCellBounds(4,4).y));
                    for(boolean dots:new boolean[]{false,true}){
                        unread.clear();if(dots)for(var person:Collections.list(people.elements()))unread.put(person.username(),1);
                        for(int index:scrolling?new int[]{4,5,6}:new int[]{0,1})for(boolean selected:new boolean[]{false,true}){
                            Rectangle cell=list.getCellBounds(index,index);
                            JPanel row=(JPanel)list.getCellRenderer().getListCellRendererComponent(list,people.get(index),index,selected,false);
                            row.setSize(cell.getSize());layout(row);
                            JLabel time=labels(row).stream().filter(l->l.getText()!=null&&l.getText().matches("15:48|昨天|星期.*|周.*")).findFirst().orElseThrow();
                            Rectangle bounds=SwingUtilities.convertRectangle(time.getParent(),time.getBounds(),row);
                            Rectangle visible=new Rectangle(viewport.getViewPosition().x-cell.x,0,viewport.getExtentSize().width,row.getHeight());
                            assertTrue(visible.contains(bounds),()->"Time clipped: scale="+scale+", dots="+dots+", row="+row.getSize()+", visible="+visible+", time="+bounds);
                            assertTrue(time.getWidth()>=time.getPreferredSize().width,"Entire timestamp and unread dot must fit");
                            for(Component sibling:time.getParent().getComponents())if(sibling!=time)
                                assertFalse(time.getBounds().intersects(sibling.getBounds()),"Nickname must truncate before time");
                            // Paint the actual constrained cell, including selected paper and its unread icon.
                            var image=new java.awt.image.BufferedImage(row.getWidth(),row.getHeight(),java.awt.image.BufferedImage.TYPE_INT_RGB);
                            Graphics2D graphics=image.createGraphics();row.printAll(graphics);graphics.dispose();
                            if(dots){
                                Insets insets=time.getInsets();
                                int x=bounds.x+insets.left+time.getIcon().getIconWidth()/2;
                                int y=bounds.y+time.getHeight()/2;
                                assertEquals(0xA63832,image.getRGB(x,y)&0xFFFFFF,"Unread dot must remain painted beside time");
                            }
                        }
                    }
                }
            } finally {window.dispatchEvent(new WindowEvent(window,WindowEvent.WINDOW_CLOSING));}
        });
    }
    @SuppressWarnings("unchecked") private static <T>T field(Object target,String name){try{Field f=target.getClass().getDeclaredField(name);f.setAccessible(true);return (T)f.get(target);}catch(ReflectiveOperationException e){throw new AssertionError(e);}}
    private static void layout(Container parent){parent.doLayout();for(Component child:parent.getComponents())if(child instanceof Container nested)layout(nested);}
    private static List<JLabel> labels(Container parent){var result=new ArrayList<JLabel>();for(Component child:parent.getComponents()){if(child instanceof JLabel label)result.add(label);if(child instanceof Container nested)result.addAll(labels(nested));}return result;}
}
