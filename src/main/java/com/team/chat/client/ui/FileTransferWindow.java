package com.team.chat.client.ui;

import com.team.chat.client.file.LocalFileTransfer;
import java.awt.*;
import java.io.InterruptedIOException;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import static com.team.chat.client.ui.ChatTheme.*;

/** Explicit local-only preview until A/B agree and implement the file transfer state machine. */
final class FileTransferWindow extends JDialog {
    private final JButton choose = button("选择文件", true), copy = button("选择保存位置并预演", false), cancel = button("取消操作", false);
    private final JLabel name = label("选择一份文件，开始准备", 22, TEXT), size = label("支持普通文件 · 本机预演上限 100 MiB", 13, MUTED);
    private final JTextArea detail = new JTextArea("文件传输协议仍待 A/B 确认，本窗口不会发送网络消息。\n\n你可以先验证文件选择、分片写入、进度与 SHA-256 校验。\n预演成功后，文件保存在你选择的本机位置。");
    private final JLabel status = label("等待选择文件", 13, MUTED);
    private final JProgressBar progress = new JProgressBar(0, 100);
    private final AtomicBoolean cancelled = new AtomicBoolean();
    private LocalFileTransfer.Prepared prepared;
    private boolean busy, released;
    FileTransferWindow(Window owner) {
        super(owner, "紫笺 · 文件传输准备", ModalityType.MODELESS);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE); setSize(740, 550); setMinimumSize(new Dimension(650, 510)); setLocationRelativeTo(owner);
        JPanel root = vertical(BACKGROUND); root.setBorder(new EmptyBorder(30, 32, 26, 32));
        root.add(label("文件传输", 27, TEXT)); gap(root, 10);
        root.add(label("本机预演 · 不连接服务器，不代表远程传输成功", 13, MUTED)); gap(root, 30);
        root.add(name); gap(root, 9); root.add(size); gap(root, 20);
        detail.setEditable(false); detail.setFont(font(Font.PLAIN, 13)); detail.setForeground(TEXT); detail.setBackground(SURFACE);
        detail.setLineWrap(true); detail.setWrapStyleWord(true); detail.setBorder(new EmptyBorder(16, 16, 16, 16));
        JScrollPane information = scroll(detail); information.setAlignmentX(0); information.setPreferredSize(new Dimension(650, 170)); root.add(information); gap(root, 18);
        progress.setStringPainted(true); progress.setString("尚未开始"); progress.setForeground(PURPLE); progress.setBackground(PALE);
        progress.setAlignmentX(0); progress.setMaximumSize(new Dimension(Integer.MAX_VALUE, 25)); root.add(progress); gap(root, 10); root.add(status); gap(root, 20);
        JPanel actions = panel(new FlowLayout(FlowLayout.LEFT, 8, 0), BACKGROUND); actions.add(choose); actions.add(copy); actions.add(cancel);
        actions.setAlignmentX(0); actions.setMaximumSize(new Dimension(Integer.MAX_VALUE, 45)); root.add(actions); setContentPane(root);
        choose.addActionListener(e -> select()); copy.addActionListener(e -> preview()); cancel.addActionListener(e -> { cancelled.set(true); status.setText("正在取消并清理临时文件…"); cancel.setEnabled(false); });
        updateButtons();
    }
    private void updateButtons() { choose.setEnabled(!busy); copy.setEnabled(!busy && prepared != null); cancel.setEnabled(busy); }
    private void select() {
        JFileChooser chooser = new JFileChooser(); chooser.setDialogTitle("选择准备发送的文件"); chooser.setFileSelectionMode(JFileChooser.FILES_ONLY);
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        prepared = null; Path source = chooser.getSelectedFile().toPath();
        work(true, source);
    }
    private void preview() {
        JFileChooser chooser = new JFileChooser(); chooser.setDialogTitle("选择本机预演的保存位置（不覆盖已有文件）");
        chooser.setSelectedFile(new java.io.File("接收副本-" + prepared.metadata().name()));
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        work(false, chooser.getSelectedFile().toPath());
    }
    private void work(boolean preparing, Path path) {
        busy = true; cancelled.set(false); progress.setValue(0); progress.setString(preparing ? "计算校验值…" : "正在准备临时文件…"); updateButtons();
        new SwingWorker<Object, LocalFileTransfer.Progress>() {
            @Override protected Object doInBackground() throws Exception {
                return preparing ? LocalFileTransfer.prepare(path, cancelled::get, this::publish)
                        : LocalFileTransfer.preview(prepared, path, cancelled::get, this::publish);
            }
            @Override protected void process(List<LocalFileTransfer.Progress> updates) {
                if (released) return;
                var update = updates.get(updates.size() - 1); int percent = update.total() == 0 ? 0 : (int) (100 * update.done() / update.total());
                progress.setValue(percent); progress.setString(percent + "%"); status.setText(update.phase());
            }
            @Override protected void done() {
                busy = false; if (released) return;
                try {
                    Object result = get();
                    if (preparing) {
                        prepared = (LocalFileTransfer.Prepared) result; name.setText(prepared.metadata().name());
                        size.setText(String.format("%,d 字节 · 32 KiB 分片 · SHA-256", prepared.metadata().size()));
                        detail.setText("源文件：" + prepared.source() + "\n\nSHA-256：\n" + prepared.metadata().sha256() + "\n\n接下来可选择一个新的本机目标文件进行实际分片读写预演。");
                        status.setText("文件准备完成；尚未发送给任何人");
                    } else { detail.append("\n\n已校验并保存本机副本：\n" + result); status.setText("本机预演成功，文件内容校验一致（非网络传输）"); }
                    progress.setValue(100); progress.setString("完成");
                } catch (InterruptedException failure) { Thread.currentThread().interrupt(); status.setText("操作中断"); }
                catch (ExecutionException failure) {
                    Throwable cause = failure.getCause(); status.setText(cause instanceof InterruptedIOException ? "已取消，临时文件已清理" : "操作失败：" + cause.getMessage());
                    status.setToolTipText(status.getText()); progress.setString("未完成");
                    if (preparing) prepared = null;
                }
                updateButtons();
            }
        }.execute();
    }
    @Override public void dispose() { released = true; cancelled.set(true); super.dispose(); }
}
