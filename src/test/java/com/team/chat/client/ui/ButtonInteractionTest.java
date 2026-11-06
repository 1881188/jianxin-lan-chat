package com.team.chat.client.ui;
import java.awt.event.*;
import javax.swing.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class ButtonInteractionTest {
    @Test void mouseClearsPersistentKeyboardFrameAndHoverWithoutRemovingTabAccess()throws Exception {
        SwingUtilities.invokeAndWait(()->{
            var button=new JButton(){public boolean hasFocus(){return true;}};ButtonInteraction.install(button);assertTrue(button.isFocusable());assertFalse(button.isRequestFocusEnabled());
            var keyboard=new FocusEvent(button,FocusEvent.FOCUS_GAINED,false,null,FocusEvent.Cause.TRAVERSAL_FORWARD);for(var listener:button.getFocusListeners())listener.focusGained(keyboard);assertTrue(ButtonInteraction.showFocus(button));
            var mouse=new MouseEvent(button,MouseEvent.MOUSE_PRESSED,0,0,2,2,1,false);for(var listener:button.getMouseListeners())listener.mousePressed(mouse);assertFalse(ButtonInteraction.showFocus(button));
            button.getModel().setRollover(true);var exit=new MouseEvent(button,MouseEvent.MOUSE_EXITED,0,0,-1,-1,0,false);for(var listener:button.getMouseListeners())listener.mouseExited(exit);assertFalse(button.getModel().isRollover());
        });
    }
}
