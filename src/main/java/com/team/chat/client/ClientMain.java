package com.team.chat.client;

import com.team.chat.client.ui.ChatWindow;
import javax.swing.SwingUtilities;
import java.util.Arrays;

/** Swing entry point. Demo is explicit by default; --real selects the network client. */
public final class ClientMain {
    private ClientMain() { }
    public static void main(String[] args) {
        boolean real = Arrays.asList(args).contains("--real");
        SwingUtilities.invokeLater(() -> new ChatWindow(real).setVisible(true));
    }
}
