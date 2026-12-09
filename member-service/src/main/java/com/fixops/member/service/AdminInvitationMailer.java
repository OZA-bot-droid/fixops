package com.fixops.member.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.nio.charset.StandardCharsets;

/** Optional SMTP delivery after invitation commit; no tokens in URLs or logs. */
@Component
public class AdminInvitationMailer {
    private static final Logger log=LoggerFactory.getLogger(AdminInvitationMailer.class);
    private final ObjectProvider<JavaMailSender> senders;
    private final String provider,from;
    public AdminInvitationMailer(ObjectProvider<JavaMailSender> senders,
        @Value("${fixops.verification.email-provider:disabled}") String provider,
        @Value("${fixops.verification.mail-from:}") String from){
        this.senders=senders;this.provider=provider;this.from=from;
    }
    public boolean send(String destination,String token){
        if(!"smtp".equals(provider)||from.isBlank()||token==null||!token.matches("[A-Za-z0-9_-]{43}"))return false;
        try {
            var sender=senders.getIfAvailable();
            if(sender==null)return false;
            var message=sender.createMimeMessage();
            var helper=new MimeMessageHelper(message,false,StandardCharsets.UTF_8.name());
            helper.setFrom(from,"FixOps");
            helper.setTo(destination);
            helper.setSubject("[FixOps] 조직 관리자 초대");
            helper.setText("FixOps 조직 관리자 초대가 도착했습니다.\n초대받은 이메일로 로그인 및 이메일 인증 후 기존 조직 이용하기 화면에서 아래 코드를 입력해 주세요.\n\n초대 코드: "+token+"\n유효기간: 24시간\n\n수락 후 관리자 권한은 별도 활성화 전까지 부여되지 않습니다. 본인이 요청하지 않은 초대는 무시해 주세요.");
            sender.send(message);
            return true;
        }catch(Exception ex){
            // SMTP acceptance is not proof of delivery. Never log recipient or token.
            log.warn("Admin invitation SMTP submission failed: {}",ex.getClass().getSimpleName());
            return false;
        }
    }
}
