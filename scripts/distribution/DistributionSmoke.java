import com.team.chat.client.ui.ChatWindow;
import com.team.chat.common.model.*;
import com.team.chat.common.protocol.MessageType;
import java.awt.*;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.io.*;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.sql.*;
import java.time.*;
import java.util.UUID;
import java.util.jar.JarFile;
import java.util.regex.Pattern;
import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;

/** Exercises only an extracted, empty package using its own runtime and JARs. */
public final class DistributionSmoke {
    public static void main(String[] args) {
        try { run(args); System.exit(0); }
        catch (Throwable failure) { failure.printStackTrace(); System.exit(1); }
    }

    private static void run(String[] args) throws Exception {
        Path root = Path.of(args[0]).toAbsolutePath().normalize();
        Path db = root.resolve("data/chat.db");
        if (Files.exists(db)) throw new IllegalArgumentException("Smoke test requires a fresh extracted package");
        Path log = root.resolve("smoke-server.log");
        Process server = new ProcessBuilder("powershell.exe", "-NoLogo", "-NoProfile", "-ExecutionPolicy", "Bypass",
                "-File", root.resolve("scripts/launch.ps1").toString(), "-Mode", "Server",
                "-BindAddress", "127.0.0.1", "-TcpPort", "0", "-UdpPort", "0")
                // Deliberately start elsewhere: the launcher must select its own package directory.
                .directory(root.getParent().toFile()).redirectErrorStream(true).redirectOutput(log.toFile()).start();
        try {
            int port = awaitPort(server, log);
            String password = UUID.randomUUID().toString();
            try (Socket socket = new Socket("127.0.0.1", port)) {
                socket.setSoTimeout(10000);
                ObjectOutputStream output = new ObjectOutputStream(socket.getOutputStream());
                output.flush();
                ObjectInputStream input = new ObjectInputStream(socket.getInputStream());
                output.writeObject(new RegisterMessage("package_smoke", password, "Package Smoke")); output.flush();
                result(input, MessageType.REGISTER_RESULT);
                output.writeObject(new LoginMessage("package_smoke", password)); output.flush();
                result(input, MessageType.LOGIN_RESULT);
            }
            if (!Files.readString(log, StandardCharsets.UTF_8).contains(db.toString())) {
                throw new AssertionError("Server did not select the extracted package database");
            }
            try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + db);
                 Statement statement = connection.createStatement()) {
                try (ResultSet rows = statement.executeQuery("SELECT count(*) FROM sqlite_master WHERE type='table' AND name <> 'sqlite_sequence'")) {
                    if (!rows.next() || rows.getInt(1) != 12) throw new AssertionError("Incomplete fresh database schema");
                }
                try (ResultSet rows = statement.executeQuery("SELECT password_hash FROM user WHERE username='package_smoke'")) {
                    if (!rows.next() || rows.getString(1).equals(password)) throw new AssertionError("Registration was not persisted correctly");
                }
            }
            int images = 0;
            try (JarFile jar = new JarFile(root.resolve("app/java-chat-system.jar").toFile())) {
                var entries = jar.entries();
                while (entries.hasMoreElements()) {
                    var entry = entries.nextElement();
                    if (entry.getName().endsWith(".png")) {
                        try (var stream = jar.getInputStream(entry)) {
                            if (ImageIO.read(stream) == null) throw new AssertionError("Unreadable image: " + entry.getName());
                        }
                        images++;
                    }
                }
            }
            if (images == 0) throw new AssertionError("No artwork in application JAR");
            if (GraphicsEnvironment.isHeadless()) throw new AssertionError("Desktop smoke test needs a display");
            SwingUtilities.invokeAndWait(() -> {
                ChatWindow window = new ChatWindow(true);
                try {
                    var content = window.getContentPane();
                    ((CardLayout)content.getLayout()).show(content, "main");
                    layout(window);
                    BufferedImage image = new BufferedImage(window.getWidth(), window.getHeight(), BufferedImage.TYPE_INT_RGB);
                    Graphics2D graphics = image.createGraphics();
                    try { content.printAll(graphics); } finally { graphics.dispose(); }
                } finally { window.dispatchEvent(new WindowEvent(window, WindowEvent.WINDOW_CLOSING)); }
            });
            System.out.println("PASS: extracted launcher selected its own directory; random TCP/UDP server started; registration/login persisted; 12 tables; "
                    + images + " images; Swing real-mode workspace constructed and painted with bundled Java.");
        } finally {
            var children = server.descendants().filter(child -> child.info().command().orElse("")
                    .toLowerCase(java.util.Locale.ROOT).endsWith("java.exe")).toList();
            // Only processes created by this smoke-test launcher may be terminated.
            for (var child : children) child.destroy();
            if (!server.waitFor(10, java.util.concurrent.TimeUnit.SECONDS)) server.destroy();
            for (var child : children) if (child.isAlive()) child.destroyForcibly();
            if (!server.waitFor(5, java.util.concurrent.TimeUnit.SECONDS)) server.destroyForcibly();
        }
    }

    private static int awaitPort(Process server, Path log) throws Exception {
        var pattern = Pattern.compile("TCP listening on 127\\.0\\.0\\.1:(\\d+)");
        Instant deadline = Instant.now().plusSeconds(25);
        while (Instant.now().isBefore(deadline)) {
            String text = Files.exists(log) ? Files.readString(log, StandardCharsets.UTF_8) : "";
            var match = pattern.matcher(text);
            if (match.find()) return Integer.parseInt(match.group(1));
            if (!server.isAlive()) throw new AssertionError("Packaged server exited: " + text);
            Thread.sleep(100);
        }
        throw new AssertionError("Packaged server timed out: " + Files.readString(log, StandardCharsets.UTF_8));
    }

    private static void result(ObjectInputStream input, MessageType type) throws Exception {
        for (int i = 0; i < 10; i++) {
            Object message = input.readObject();
            if (message instanceof ResultMessage result) {
                if (result.getType() == MessageType.ERROR || !result.isSuccess()) throw new AssertionError(result.getMessage());
                if (result.getType() == type) return;
            }
        }
        throw new AssertionError("Missing authentication result: " + type);
    }

    private static void layout(Container container) {
        container.doLayout();
        for (Component child : container.getComponents()) if (child instanceof Container nested) layout(nested);
    }
}
