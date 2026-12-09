package com.liugh.service.impl;
import java.io.File;
import java.util.List;

import javax.mail.MessagingException;
import javax.mail.internet.MimeMessage;

import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import ch.qos.logback.classic.Logger;

@Service
public class MailServiceImpl {
	private final Logger logger = (Logger) LoggerFactory.getLogger(this.getClass());
    @Autowired
    private JavaMailSender sender;
    @Value("${spring.mail.username}")
    private String from;
    
    public MailServiceImpl(){
    	
    }
    
    /**
     * 发送纯文本的简单邮件
     * @param to
     * @param subject
     * @param content
     */
    @Async("mailExecutor")
    public void sendSimpleMail(String to, String subject, String content){
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(to);
        message.setSubject(subject);
        message.setText(content);
        try {
            sender.send(message);
            logger.info("简单邮件已经发送。");
        } catch (Exception e) {
            logger.error("发送简单邮件时发生异常！", e);
            throw e;
        }
    }

    /** Synchronous delivery is used for login codes so the challenge is not returned on send failure. */
    public void sendLoginVerificationMail(String to, String code) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(to);
        message.setSubject("SMS Portal登录验证码");
        message.setText("你的登录验证码是：" + code + "。验证码5分钟内有效，请勿向他人透露。");
        sender.send(message);
        logger.info("管理员登录验证码邮件已发送。");
    }
    /**
     * 发送html格式的邮件
     * @param to
     * @param subject
     * @param content
     */
    @Async("mailExecutor")
    public void sendHtmlMail(String to, String subject, String content){
        MimeMessage message = sender.createMimeMessage();
        try {
            //true表示需要创建一个multipart message
            MimeMessageHelper helper = new MimeMessageHelper(message, true);
            helper.setFrom(from);
            helper.setTo(to);
            helper.setSubject(subject);
            helper.setText(content, true);
            sender.send(message);
            logger.info("html邮件已经发送。");
        } catch (MessagingException e) {
            logger.error("发送html邮件时发生异常！", e);
        }
    }
    /**
     * 发送带附件的邮件
     * @param to
     * @param subject
     * @param content
     * @param filePath
     */
    @Async("mailExecutor")
    public void sendAttachmentsMail(String to, String subject, String content, String filePath){
        MimeMessage message = sender.createMimeMessage();
        try {
            //true表示需要创建一个multipart message
            MimeMessageHelper helper = new MimeMessageHelper(message, true);
            helper.setFrom(from);
            helper.setTo(to);
            helper.setSubject(subject);
            helper.setText(content, true);
            FileSystemResource file = new FileSystemResource(new File(filePath));
            String fileName = filePath.substring(filePath.lastIndexOf(File.separator));
            helper.addAttachment(fileName, file);
            sender.send(message);
            logger.info("带附件的邮件已经发送。");
        } catch (MessagingException e) {
            logger.error("发送带附件的邮件时发生异常！", e);
        }
    }
    /**
     * 发送嵌入静态资源（一般是图片）的邮件
     * @param to
     * @param subject
     * @param content 邮件内容，需要包括一个静态资源的id，比如：<img src=\"cid:rscId01\" >
     * @param rscPath 静态资源路径和文件名
     * @param rscId 静态资源id
     */
    public void sendInlineResourceMail(String to, String subject, String content, String rscPath, String rscId){
        MimeMessage message = sender.createMimeMessage();
        try {
            //true表示需要创建一个multipart message
            MimeMessageHelper helper = new MimeMessageHelper(message, true);
            helper.setFrom(from);
            helper.setTo(to);
            helper.setSubject(subject);
            helper.setText(content, true);
            FileSystemResource res = new FileSystemResource(new File(rscPath));
            helper.addInline(rscId, res);
            sender.send(message);
            logger.info("嵌入静态资源的邮件已经发送。");
        } catch (MessagingException e) {
            logger.error("发送嵌入静态资源的邮件时发生异常！", e);
        }
    }
    
    public String generateHtml(List<String[]> contentList) {
        StringBuilder stb = new StringBuilder();
        stb.append("<!DOCTYPE html>\n")
            .append("<html lang=\"zh\">\n")
            .append(this.generateHtmlHead())
            .append(this.generateHtmlBody(contentList))
            .append("</html>");
        return stb.toString();
      }

      /**
       * 生成html head标签里面的内容
       * @return
       */
      public String generateHtmlHead() {
        return "<head>\n"
            + "    <meta charset=\"UTF-8\">\n"
            + "    <title>title</title>\n"
            + "    <meta name=\"description\" content=\"html table\">\n"
            + "</head>";
      }

      /**
       * 生成body标签里面的内容
       * @param contentList 第一行数据默认作为表头字段
       * @return
       */
      public String generateHtmlBody(List<String[]> contentList) {
        StringBuilder stb = new StringBuilder();
        stb.append("<body>\n")
            // 指定样式
            .append("<table style=\"border-width: 1px;border-collapse: collapse;margin: 0 auto;width: 100%;\">\n");
        for (int i = 0; i < contentList.size(); i++) {
          if (i == 0) {
            // 生成表头
            stb.append("    <tr>\n");
            String[] tableHead = contentList.get(0);
            for (int j = 0; j < tableHead.length; j++) {
              stb.append("        <th style=\"border-width:1px;padding:8px;border-style:solid;background-color:#dedede;\">").append(tableHead[j]).append("</th>\n");
            }
            stb.append("    </tr>\n");
          } else {
            // 生成数据
            stb.append("    <tr>\n");
            String[] tableData = contentList.get(i);
            for (int j = 0; j < tableData.length; j++) {
              stb.append("        <td style=\"border-width:1px;padding:8px;border-style:solid;\">").append(tableData[j]).append("</td>\n");
            }
            stb.append("    </tr>\n");
          }
        }
        stb.append("</table>\n")
            .append("</body>");
        return stb.toString();
      }    
}
