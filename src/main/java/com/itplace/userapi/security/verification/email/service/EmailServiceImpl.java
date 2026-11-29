package com.itplace.userapi.security.verification.email.service;

import com.itplace.userapi.security.SecurityCode;
import com.itplace.userapi.security.abuse.AuthenticationAbuseProtectionService;
import com.itplace.userapi.security.abuse.AuthenticationAbuseProtectionService.VerificationChannel;
import com.itplace.userapi.security.exception.DuplicateEmailException;
import com.itplace.userapi.security.exception.EmailVerificationException;
import com.itplace.userapi.security.verification.OtpUtil;
import com.itplace.userapi.security.verification.email.dto.request.EmailConfirmRequest;
import com.itplace.userapi.security.verification.email.dto.request.EmailVerificationRequest;
import com.itplace.userapi.user.repository.UserRepository;
import jakarta.mail.internet.MimeMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.nio.charset.StandardCharsets;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class EmailServiceImpl implements EmailService {
    @Value("${app.mail.from:}")
    private String mailFrom;

    private final JavaMailSender javaMailSender;
    private final StringRedisTemplate redisTemplate;
    private final UserRepository userRepository;
    private final OtpUtil otpUtil;
    private final AuthenticationAbuseProtectionService abuseProtectionService;

    private static final String VERIFIED_PREFIX = "email:verified:";
    private static final long VERIFIED_TTL_SECONDS = 1800;

    @Override
    public void send(EmailVerificationRequest request, String clientAddress) {
        String email = request.getEmail();
        abuseProtectionService.checkVerificationIssue(VerificationChannel.EMAIL, email, clientAddress);

        MimeMessage mimeMessage = javaMailSender.createMimeMessage();

        String code = otpUtil.generateEmailOtp(request.getEmail());

        try {
            MimeMessageHelper mimeMessageHelper = new MimeMessageHelper(
                    mimeMessage, MimeMessageHelper.MULTIPART_MODE_RELATED, "UTF-8");

            if (mailFrom != null && !mailFrom.isBlank()) {
                mimeMessageHelper.setFrom(mailFrom, "IT:PLACE");
            }

            // 메일을 받을 수신자 설정
            mimeMessageHelper.setTo(email); // 파라미터로 받은 이메일 주소 사용
            // 메일의 제목 설정
            mimeMessageHelper.setSubject("[IT:PLACE] 이메일 인증번호 안내");

            String html = new ClassPathResource("mail/verification-email.html")
                    .getContentAsString(StandardCharsets.UTF_8)
                    .replace("{{code}}", code)
                    .replace("{{minutes}}", Long.toString(OtpUtil.EMAIL_OTP_TTL_MINUTES));
            String plain = "IT:PLACE 이메일 인증번호 안내\n인증번호: " + code
                    + "\n잇플레이스 인증 화면에 입력해 주세요."
                    + "\n유효시간: " + OtpUtil.EMAIL_OTP_TTL_MINUTES + "분"
                    + "\n요청하지 않은 메일이라면 무시해 주세요."
                    + "\n문의: support@itplace.click";
            mimeMessageHelper.setText(plain, html);
            mimeMessageHelper.addInline("itplace-brand", new ClassPathResource("mail/itplace-brand.png"));

            javaMailSender.send(mimeMessage);

            log.info("메일 발송 성공!");
        } catch (Exception e) {
            log.error("메일 발송 실패!", e);
            redisTemplate.delete("email:" + email);
            throw new EmailVerificationException(SecurityCode.EMAIL_SEND_FAILURE);
        }
    }

    @Override
    public void confirm(EmailConfirmRequest request, String clientAddress) {
        abuseProtectionService.checkVerificationConfirm(
                VerificationChannel.EMAIL,
                request.getEmail(),
                clientAddress
        );
        if (otpUtil.validateEmailOtp(request.getEmail(), request.getVerificationCode())) {
            log.info("이메일 인증 성공");
            if (userRepository.findByEmail(request.getEmail()).isPresent()) {
                throw new DuplicateEmailException(SecurityCode.DUPLICATE_EMAIL);
            }
            redisTemplate.opsForValue().set(
                    verifiedKey(request.getEmail()), "verified:" + UUID.randomUUID(), VERIFIED_TTL_SECONDS, TimeUnit.SECONDS);
        } else {
            log.info("이메일 인증 실패");
            throw new EmailVerificationException(SecurityCode.EMAIL_VERIFICATION_FAILURE);
        }
    }

    @Override
    public String verifiedGrantIdentity(String email) {
        String value = redisTemplate.opsForValue().get(verifiedKey(email));
        if ("true".equals(value)) return "legacy";
        if (value != null && value.startsWith("verified:") && value.length() > "verified:".length()) {
            return value.substring("verified:".length());
        }
        return null;
    }

    private String verifiedKey(String email) {
        return VERIFIED_PREFIX + email;
    }
}
