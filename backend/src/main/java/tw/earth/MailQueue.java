package tw.earth;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
class MailQueue {
    private final JdbcTemplate db;
    private final ObjectProvider<JavaMailSender> mail;
    private final String from;

    MailQueue(JdbcTemplate db, ObjectProvider<JavaMailSender> mail, @Value("${MAIL_FROM:}") String from) {
        this.db = db;
        this.mail = mail;
        this.from = from;
    }

    boolean configured() {
        return !from.isBlank() && mail.getIfAvailable() != null;
    }

    @Scheduled(fixedDelayString="${MAIL_INTERVAL_MS:5000}")
    void dispatch() {
        var sender = mail.getIfAvailable();
        if (sender == null || from.isBlank()) return;
        for (var notice : db.queryForList("SELECT * FROM notices WHERE state IN ('pending','retry') ORDER BY state='retry',id LIMIT 20")) {
            var message = new SimpleMailMessage();
            message.setFrom(from);
            message.setTo((String) notice.get("email"));
            message.setSubject("訂單 #" + notice.get("order_id") + "｜轉帳資訊");
            message.setText((String) notice.get("body"));
            try {
                sender.send(message);
                db.update("UPDATE notices SET state='sent' WHERE id=? AND state IN ('pending','retry')", notice.get("id"));
            } catch (org.springframework.mail.MailException failure) {
                db.update("UPDATE notices SET state='retry' WHERE id=? AND state='pending'", notice.get("id"));
                org.slf4j.LoggerFactory.getLogger(MailQueue.class)
                    .warn("SMTP 寄送失敗，稍後重試。通知編號 {}，錯誤類型 {}", notice.get("id"), failure.getClass().getSimpleName());
            }
        }
    }
}
