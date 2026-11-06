package com.team.chat.client.ui;

import java.awt.EventQueue;
import java.awt.event.*;
import javax.swing.*;

/** Pointer hover is temporary; keyboard traversal retains an accessible focus indication. */
final class ButtonInteraction {
    private static final String KEYBOARD="chat.keyboardFocus";
    private ButtonInteraction(){}
    static void install(AbstractButton button){
        button.setRequestFocusEnabled(false);button.setFocusPainted(false);button.putClientProperty(KEYBOARD,false);
        button.addMouseListener(new MouseAdapter(){
            public void mouseEntered(MouseEvent e){pointer();}
            public void mousePressed(MouseEvent e){pointer();}
            public void mouseExited(MouseEvent e){button.getModel().setRollover(false);button.repaint();}
            private void pointer(){button.putClientProperty(KEYBOARD,false);button.repaint();}
        });
        button.addFocusListener(new FocusAdapter(){
            public void focusGained(FocusEvent e){
                boolean keyboard=switch(e.getCause()){case TRAVERSAL_FORWARD,TRAVERSAL_BACKWARD,TRAVERSAL_UP,TRAVERSAL_DOWN -> true;default -> EventQueue.getCurrentEvent() instanceof KeyEvent;};
                button.putClientProperty(KEYBOARD,keyboard);button.repaint();
            }
            public void focusLost(FocusEvent e){button.putClientProperty(KEYBOARD,false);button.getModel().setRollover(false);button.repaint();}
        });
        button.addKeyListener(new KeyAdapter(){public void keyPressed(KeyEvent e){button.putClientProperty(KEYBOARD,true);button.repaint();}});
        button.addActionListener(e->{button.getModel().setRollover(false);button.repaint();});
    }
    static boolean showFocus(AbstractButton button){return button.hasFocus()&&Boolean.TRUE.equals(button.getClientProperty(KEYBOARD));}
}
