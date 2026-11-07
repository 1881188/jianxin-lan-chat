package com.team.chat.client.ui;

import java.awt.event.*;
import javax.swing.*;

/** Opens the real UI with its existing in-memory sample gateway, without a server or saved account. */
public final class PostalUiPreview {
    public static void main(String[] args) {
        SwingUtilities.invokeLater(()->{
            ChatWindow window=new ChatWindow(false);
            window.setTitle("见信 / 纸城邮局 · 新版界面预览");
            window.addWindowListener(new WindowAdapter(){public void windowClosed(WindowEvent e){System.exit(0);}});
            window.setVisible(true);
            // Exercise the same action as '进入演示空间', with MockChatGateway only.
            try{
                var field=ChatWindow.class.getDeclaredField("login");field.setAccessible(true);
                ((JButton)field.get(window)).doClick();
            }catch(ReflectiveOperationException e){throw new IllegalStateException("Cannot open local UI preview",e);}
        });
    }
}
