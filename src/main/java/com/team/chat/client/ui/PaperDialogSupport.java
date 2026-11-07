package com.team.chat.client.ui;

import java.awt.*;
import java.awt.event.*;
import java.util.*;
import javax.swing.*;

/** Shared backdrop for the modeless paper dialogs. Networking and EDT callbacks keep running. */
final class PaperDialogSupport {
    private static final Map<RootPaneContainer,Backdrop> BACKDROPS=new WeakHashMap<>();
    private PaperDialogSupport() { }
    static void install(JDialog dialog) {
        dialog.getRootPane().registerKeyboardAction(e->dialog.dispatchEvent(new WindowEvent(dialog,WindowEvent.WINDOW_CLOSING)),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE,0),JComponent.WHEN_IN_FOCUSED_WINDOW);
        dialog.addComponentListener(new ComponentAdapter(){
            public void componentShown(ComponentEvent event){show(dialog);}
            public void componentHidden(ComponentEvent event){hide(dialog);}
        });
        dialog.addWindowListener(new WindowAdapter(){public void windowClosed(WindowEvent event){hide(dialog);}});
    }
    private static void show(JDialog dialog) {
        if(!(dialog.getOwner() instanceof RootPaneContainer owner))return;
        Backdrop state=BACKDROPS.computeIfAbsent(owner,key->new Backdrop(key.getGlassPane()));
        if(!state.dialogs.add(dialog))return;
        owner.setGlassPane(state.shade);state.shade.setVisible(true);
    }
    private static void hide(JDialog dialog) {
        if(!(dialog.getOwner() instanceof RootPaneContainer owner))return;
        Backdrop state=BACKDROPS.get(owner);if(state==null)return;
        state.dialogs.remove(dialog);
        if(state.dialogs.isEmpty()){
            if(owner.getGlassPane()==state.shade){owner.setGlassPane(state.previous);state.previous.setVisible(state.wasVisible);}
            BACKDROPS.remove(owner);
        }
    }
    private static final class Backdrop {
        final Component previous;final boolean wasVisible;
        final Set<JDialog> dialogs=Collections.newSetFromMap(new IdentityHashMap<>());
        final JComponent shade=new JComponent(){
            protected void paintComponent(Graphics graphics){graphics.setColor(new Color(18,20,35,80));graphics.fillRect(0,0,getWidth(),getHeight());}
            @Override public boolean contains(int x,int y){return false;}
        };
        Backdrop(Component previous){this.previous=previous;wasVisible=previous.isVisible();shade.setOpaque(false);}
    }
}
