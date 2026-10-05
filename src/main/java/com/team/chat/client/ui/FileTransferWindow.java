package com.team.chat.client.ui;

import com.team.chat.client.file.FileTransferUpdate;
import com.team.chat.client.network.ChatGateway;
import java.awt.*;
import java.io.File;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import static com.team.chat.client.ui.ChatTheme.*;

/** Persistent per-login transfer inbox. Hiding it does not cancel an active transfer. */
final class FileTransferWindow extends JDialog {
    private final ChatGateway gateway;
    private final boolean demo;
    private final JTextField peer = input("");
    private final JButton choose = button("＋  选择文件发送", true), accept = button("接受并保存", true),
            reject = button("拒绝", false), cancel = button("取消传输", false);
    private final DefaultListModel<FileTransferUpdate> entries = new DefaultListModel<>();
    private final JList<FileTransferUpdate> list = new JList<>(entries){
        protected void paintComponent(Graphics graphics){
            super.paintComponent(graphics);
            if(entries.isEmpty()){
                Graphics2D g=(Graphics2D)graphics.create();g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
                int x=Math.max(12,getWidth()/2-24);g.setColor(PALE);g.fillRoundRect(x,60,48,48,16,16);
                g.setColor(TEXT);g.setStroke(new BasicStroke(1.6f));g.drawRoundRect(x+16,72,17,23,3,3);g.drawLine(x+20,80,x+29,80);g.drawLine(x+20,86,x+27,86);
                g.setFont(font(Font.PLAIN,13));g.setColor(MUTED);String t="暂无传输记录";g.drawString(t,(getWidth()-g.getFontMetrics().stringWidth(t))/2,140);g.dispose();
            }
        }
    };
    private final JLabel title = label("把文件，安心送到对方手中", 21, TEXT);
    private final JTextArea detail = new JTextArea();
    private final JProgressBar progress = progressBar();
    FileTransferWindow(Window owner, ChatGateway gateway, boolean demo) {
        super(owner, "见信 · 文件传输", ModalityType.MODELESS);
        this.gateway = gateway; this.demo = demo;
        setDefaultCloseOperation(HIDE_ON_CLOSE); setSize(980, 710); setMinimumSize(new Dimension(880, 640)); setLocationRelativeTo(owner);
        JPanel root = PostalArt.scene(new BorderLayout(0, 16),false); root.setBorder(new EmptyBorder(44, 30, 20, 30));
        JPanel heading = PostalArt.sheet(null,false);heading.setLayout(new BoxLayout(heading,BoxLayout.Y_AXIS));heading.setBorder(new EmptyBorder(16,18,18,18));
        heading.add(label("文件传输", 28, TEXT)); gap(heading, 8);
        heading.add(label(demo ? "演示模式 · 文件收发请切换到真实连接" : "私人文件 · 最多 10 MiB · SHA-256 内容校验", 13, MUTED)); gap(heading, 20);
        JPanel compose = clear(new BorderLayout(12, 0));
        compose.add(label("接收账号", 14, TEXT), BorderLayout.WEST); compose.add(peer); compose.add(choose, BorderLayout.EAST);
        compose.setMaximumSize(new Dimension(Integer.MAX_VALUE, 46)); compose.setAlignmentX(0); heading.add(compose); root.add(heading, BorderLayout.NORTH);
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION); list.setBackground(SURFACE); list.setFixedCellHeight(82);
        list.setCellRenderer((view, item, index, selected, focus) -> {
            JPanel row = vertical(selected ? PALE : SURFACE); row.setBorder(new EmptyBorder(14, 16, 10, 12));
            JLabel name = label((item.outgoing() ? "↑  " : "↓  ") + item.name(), 14, TEXT); name.putClientProperty("html.disable", true);
            row.add(name); gap(row, 8);
            JLabel info = label(item.peer() + "  ·  " + item.phase().label(), 12, MUTED); info.putClientProperty("html.disable", true); row.add(info); return row;
        });
        JScrollPane inbox = scroll(list); inbox.setPreferredSize(new Dimension(275, 300));
        JPanel card = card(new BorderLayout(0, 18), SURFACE); card.setBorder(new EmptyBorder(24, 24, 24, 24));
        title.putClientProperty("html.disable", true); card.add(title, BorderLayout.NORTH);
        detail.setOpaque(false);detail.setEditable(false); detail.setLineWrap(true); detail.setWrapStyleWord(true); detail.setFont(font(Font.PLAIN, 14)); detail.setForeground(MUTED); detail.setBackground(SURFACE);
        card.add(scroll(detail), BorderLayout.CENTER);
        JPanel bottom = clearColumn(); progress.setStringPainted(true); progress.setForeground(PURPLE); progress.setBackground(PALE);
        progress.setAlignmentX(0); progress.setMaximumSize(new Dimension(Integer.MAX_VALUE, 26)); bottom.add(progress); gap(bottom, 18);
        JPanel actions = clear(new FlowLayout(FlowLayout.LEFT, 7, 0)); actions.add(accept); actions.add(reject); actions.add(cancel);
        actions.setAlignmentX(0); bottom.add(actions); card.add(bottom, BorderLayout.SOUTH);
        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, inbox, card); split.setBorder(null); split.setDividerSize(12); split.setResizeWeight(0.25); root.add(split);
        split.setUI(new javax.swing.plaf.basic.BasicSplitPaneUI(){public javax.swing.plaf.basic.BasicSplitPaneDivider createDefaultDivider(){return new javax.swing.plaf.basic.BasicSplitPaneDivider(this){public void paint(Graphics g){g.setColor(BACKGROUND);g.fillRect(0,0,getWidth(),getHeight());}};}});
        split.setBorder(null);
        JPanel footer=card(new BorderLayout(),SURFACE);footer.setBorder(new EmptyBorder(10,14,14,14));
        footer.add(label("关闭此窗口不会中断传输。退出登录会取消未完成任务；已有文件不会被覆盖。",12,MUTED));
        root.add(footer,BorderLayout.SOUTH);
        setContentPane(root); list.addListSelectionListener(e -> { if (!e.getValueIsAdjusting()) render(); });
        choose.addActionListener(e -> send()); accept.addActionListener(e -> accept());
        reject.addActionListener(e -> { var item = list.getSelectedValue(); if (item != null) gateway.rejectFile(item.id()); });
        cancel.addActionListener(e -> { var item = list.getSelectedValue(); if (item != null) gateway.cancelFile(item.id()); }); render();
    }
    void showFor(String selectedPeer) { if (selectedPeer != null && !hasActive()) peer.setText(selectedPeer); setVisible(true); toFront(); }
    void update(FileTransferUpdate value) {
        int found = -1;
        for (int i = 0; i < entries.size(); i++) if (entries.get(i).id().equals(value.id())) { found = i; break; }
        if (found >= 0) entries.set(found, value);
        else { entries.add(0, value); if (entries.size() > 50) entries.remove(entries.size() - 1); list.setSelectedIndex(0); }
        render();
    }
    private boolean hasActive() { for (int i = 0; i < entries.size(); i++) if (!entries.get(i).phase().terminal()) return true; return false; }
    private void render() {
        var item = list.getSelectedValue(); boolean incoming = item != null && !item.outgoing() && item.phase() == FileTransferUpdate.Phase.REQUESTED;
        choose.setEnabled(!demo && !hasActive()); peer.setEnabled(!hasActive()); accept.setEnabled(incoming); reject.setEnabled(incoming);
        cancel.setEnabled(item != null && !item.phase().terminal());
        if (item == null) {
            title.setText("把文件，安心送到对方手中"); detail.setText("选择接收账号和文件，等待对方接受。\n\n收到文件后，可自行选择保存位置。文件校验完成且服务器确认后，才会显示传输完成。\n\n" + (demo ? "当前为演示模式，不会模拟成功或发送文件。" : "目前暂无传输记录。"));
            progress.setValue(0); progress.setString("等待文件"); return;
        }
        title.setText(item.phase().label());
        detail.setText(item.name() + "\n\n" + (item.outgoing() ? "发送给：" : "来自：") + item.peer()
                + String.format("\n大小：%,d 字节\n已处理：%,d 字节", item.total(), item.transferred())
                + "\n\n" + item.detail() + (item.savedTo() == null ? "" : "\n\n保存位置：\n" + item.savedTo()));
        detail.setCaretPosition(0);
        int percent = item.total() == 0 ? (item.phase() == FileTransferUpdate.Phase.COMPLETED ? 100 : 0) : (int) (100 * item.transferred() / item.total());
        progress.setValue(percent); progress.setString(item.phase() == FileTransferUpdate.Phase.COMPLETED ? "已完成 · 校验通过" : percent + "% · " + item.phase().label());
    }
    private void send() {
        if (peer.getText().isBlank()) { JOptionPane.showMessageDialog(this, "请填写接收人的账号"); return; }
        JFileChooser chooser = new JFileChooser(); chooser.setDialogTitle("选择发送文件（不超过 10 MiB）");
        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) gateway.requestFile(peer.getText().strip(), chooser.getSelectedFile().toPath());
    }
    private void accept() {
        var item = list.getSelectedValue(); if (item == null) return;
        JFileChooser chooser = new JFileChooser(); chooser.setDialogTitle("选择保存位置（不会覆盖已有文件）"); chooser.setSelectedFile(new File(item.name()));
        if (chooser.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) gateway.acceptFile(item.id(), chooser.getSelectedFile().toPath());
    }
}
