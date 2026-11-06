package com.team.chat.client.ui;

import com.team.chat.client.file.*;
import com.team.chat.common.model.*;
import java.awt.*;
import java.io.File;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import static com.team.chat.client.ui.ChatTheme.*;

/** Actual focusable controls inside chat; metadata is plain text and filenames never select server paths. */
final class AttachmentCards {
    private AttachmentCards(){}
    static JComponent view(String content,boolean own,int available,double scale,ClientAttachments attachments,AttachmentTarget target){
        var reference=AttachmentReference.parse(content);if(reference.isEmpty())return MessageContent.view(content,own,available,scale);
        var ref=reference.get();int width=Math.max(180,Math.min(available,(int)(430*scale)));
        JPanel card=card(new BorderLayout(0,8),own?PALE:SURFACE);card.setBorder(new EmptyBorder(14,18,14,18));
        JTextArea name=new JTextArea("附件 · "+ref.name());name.setEditable(false);name.setOpaque(false);name.setLineWrap(true);name.setWrapStyleWord(true);
        name.setForeground(TEXT);name.setFont(font(Font.BOLD,Math.max(13,(int)(19*scale))));name.setSize(width-36,Short.MAX_VALUE);card.add(name,BorderLayout.NORTH);
        var update=attachments==null?null:attachments.state(ref.id());String status=update==null?"服务器附件 · 可稍后下载":update.phase().label();
        JPanel details=clearColumn();details.add(label(String.format("%,d 字节 · %s",ref.size(),status),11,MUTED));
        if(update!=null&&update.phase().active())details.add(label(String.format("已处理 %,d 字节",update.done()),11,MUTED));
        if(update!=null)details.setToolTipText(update.detail()+(update.savedTo()==null?"":" · "+update.savedTo()));card.add(details);
        JButton action=button(update!=null&&update.phase()==AttachmentUpdate.Phase.DOWNLOADED?"另存为":"下载",false);
        if(attachments==null){action.setEnabled(false);action.setToolTipText("请从新版真实聊天窗口下载附件");}
        else if(attachments.active(ref.id())&&update!=null&&update.phase().active()){action.setText("取消");action.addActionListener(e->attachments.cancel());}
        else if(update!=null&&update.upload()&&(update.phase()==AttachmentUpdate.Phase.FAILED||update.phase()==AttachmentUpdate.Phase.CANCELLED)){
            action.setText("未上传成功");action.setEnabled(false);action.setToolTipText("查看聊天记录确认结果后，可重新选择文件发送");
        }else action.addActionListener(e->chooseDownload(action,attachments,target,ref));
        JPanel buttons=clear(new FlowLayout(FlowLayout.RIGHT,0,0));buttons.add(action);card.add(buttons,BorderLayout.SOUTH);
        card.setPreferredSize(new Dimension(width,card.getPreferredSize().height));card.setMaximumSize(card.getPreferredSize());card.setAlignmentX(0);
        return card;
    }
    static void chooseUpload(Component parent,ClientAttachments attachments,AttachmentTarget target){
        if(attachments==null){JOptionPane.showMessageDialog(parent,"请使用新版真实连接发送附件");return;}
        var chooser=new JFileChooser();chooser.setDialogTitle("选择附件（不超过 10 MiB，对方无需在线）");
        if(chooser.showOpenDialog(parent)==JFileChooser.APPROVE_OPTION)try{attachments.upload(target,chooser.getSelectedFile().toPath());}
        catch(RuntimeException failure){JOptionPane.showMessageDialog(parent,failure.getMessage());}
    }
    static void chooseDownload(Component parent,ClientAttachments attachments,AttachmentTarget target,AttachmentReference reference){
        if(attachments==null)return;var chooser=new JFileChooser();chooser.setDialogTitle("下载并另存为（不会覆盖已有文件）");chooser.setSelectedFile(new File(reference.name()));
        if(chooser.showSaveDialog(parent)==JFileChooser.APPROVE_OPTION)try{attachments.download(target,reference,chooser.getSelectedFile().toPath());}
        catch(RuntimeException failure){JOptionPane.showMessageDialog(parent,failure.getMessage());}
    }
}
