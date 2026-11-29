package com.itplace.userapi.security.verification.email.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.doThrow;
import static org.mockito.ArgumentMatchers.any;

import com.itplace.userapi.security.abuse.AuthenticationAbuseProtectionService;
import com.itplace.userapi.security.abuse.AuthenticationAbuseProtectionService.VerificationChannel;
import com.itplace.userapi.security.exception.EmailVerificationException;
import com.itplace.userapi.security.verification.OtpUtil;
import com.itplace.userapi.security.verification.email.dto.request.EmailConfirmRequest;
import com.itplace.userapi.security.verification.email.dto.request.EmailVerificationRequest;
import com.itplace.userapi.user.repository.UserRepository;
import java.util.Optional;
import java.util.Properties;
import java.io.ByteArrayOutputStream;
import java.io.ByteArrayInputStream;
import java.util.concurrent.TimeUnit;
import jakarta.mail.Message;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.Multipart;
import jakarta.mail.BodyPart;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.MailSendException;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class EmailServiceImplTest {

    @Mock
    private JavaMailSender javaMailSender;

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    @Mock
    private UserRepository userRepository;

    @Mock
    private OtpUtil otpUtil;

    @Mock
    private AuthenticationAbuseProtectionService abuseProtectionService;

    @InjectMocks
    private EmailServiceImpl emailService;

    @Test
    void confirmMarksEmailVerifiedAfterOtpValidation() {
        EmailConfirmRequest request = confirmRequest();
        when(otpUtil.validateEmailOtp("hong@example.com", "123456")).thenReturn(true);
        when(userRepository.findByEmail("hong@example.com")).thenReturn(Optional.empty());
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);

        emailService.confirm(request, "127.0.0.1");

        verify(abuseProtectionService).checkVerificationConfirm(
                VerificationChannel.EMAIL,
                "hong@example.com",
                "127.0.0.1"
        );
        org.mockito.ArgumentCaptor<String> grant = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(valueOperations).set(eq("email:verified:hong@example.com"), grant.capture(), eq(1800L), eq(TimeUnit.SECONDS));
        assertThat(grant.getValue()).startsWith("verified:");
    }

    @Test
    void confirmRejectsInvalidOtpWithoutCreatingVerifiedMarker() {
        EmailConfirmRequest request = confirmRequest();
        when(otpUtil.validateEmailOtp("hong@example.com", "123456")).thenReturn(false);

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> emailService.confirm(request, "127.0.0.1"))
                .isInstanceOf(EmailVerificationException.class);

        verify(userRepository, never()).findByEmail("hong@example.com");
        verify(valueOperations, never()).set(
                eq("email:verified:hong@example.com"), any(), eq(1800L), eq(TimeUnit.SECONDS));
    }

    @Test
    void confirmRejectsAlreadyRegisteredEmailWithoutCreatingVerifiedMarker() {
        EmailConfirmRequest request = confirmRequest();
        when(otpUtil.validateEmailOtp("hong@example.com", "123456")).thenReturn(true);
        when(userRepository.findByEmail("hong@example.com"))
                .thenReturn(Optional.of(com.itplace.userapi.user.entity.User.builder().id(1L).build()));

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> emailService.confirm(request, "127.0.0.1"))
                .isInstanceOf(com.itplace.userapi.security.exception.DuplicateEmailException.class);

        verify(valueOperations, never()).set(
                eq("email:verified:hong@example.com"), any(), eq(1800L), eq(TimeUnit.SECONDS));
    }

    @Test
    void emailProviderFailureDeletesOtpAndDoesNotCreateVerifiedMarker() {
        EmailVerificationRequest request = new EmailVerificationRequest();
        request.setEmail("hong@example.com");
        MimeMessage message = new MimeMessage(Session.getInstance(new Properties()));
        when(javaMailSender.createMimeMessage()).thenReturn(message);
        when(otpUtil.generateEmailOtp("hong@example.com")).thenReturn("123456");
        doThrow(new MailSendException("mail provider unavailable")).when(javaMailSender).send(message);

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> emailService.send(request, "127.0.0.1"))
                .isInstanceOf(EmailVerificationException.class);

        verify(redisTemplate).delete("email:hong@example.com");
        verify(redisTemplate, never()).opsForValue();
    }

    @Test
    void sendSerializesConfiguredFromAlternativeBodiesAndInlineBrand() throws Exception {
        EmailVerificationRequest request = new EmailVerificationRequest();
        request.setEmail("recipient@example.com");
        MimeMessage message = new MimeMessage(Session.getInstance(new Properties()));
        ReflectionTestUtils.setField(emailService, "mailFrom", "verified-sender@example.com");
        when(javaMailSender.createMimeMessage()).thenReturn(message);
        when(otpUtil.generateEmailOtp("recipient@example.com")).thenReturn("001234");

        emailService.send(request, "127.0.0.1");

        assertThat(message.getRecipients(Message.RecipientType.TO)[0].toString())
                .isEqualTo("recipient@example.com");
        ByteArrayOutputStream serialized = new ByteArrayOutputStream();
        message.writeTo(serialized);
        MimeMessage parsed = new MimeMessage(Session.getInstance(new Properties()),
                new ByteArrayInputStream(serialized.toByteArray()));
        InternetAddress from = (InternetAddress) parsed.getFrom()[0];
        assertThat(from.getAddress()).isEqualTo("verified-sender@example.com");
        assertThat(from.getPersonal()).isEqualTo("IT:PLACE");
        assertThat(parsed.getSubject()).isEqualTo("[IT:PLACE] 이메일 인증번호 안내");
        assertThat(parsed.getSubject()).doesNotContain("001234");
        assertThat(parsed.getContentType()).startsWith("multipart/related");
        Multipart related = (Multipart) parsed.getContent();
        assertThat(related.getCount()).isEqualTo(2);
        BodyPart body = related.getBodyPart(0);
        assertThat(body.isMimeType("multipart/alternative")).isTrue();
        Multipart alternatives = (Multipart) body.getContent();
        assertThat(alternatives.getCount()).isEqualTo(2);

        BodyPart plain = alternatives.getBodyPart(0);
        BodyPart html = alternatives.getBodyPart(1);
        assertThat(plain.isMimeType("text/plain")).isTrue();
        assertThat(html.isMimeType("text/html")).isTrue();
        assertThat((String) plain.getContent()).contains("001234", "3분", "인증 화면", "support@itplace.click", "IT:PLACE");
        assertThat((String) html.getContent()).contains(">001234<", "3분", "IT:PLACE", "cid:itplace-brand")
                .doesNotContain("{{code}}", "{{minutes}}");

        BodyPart logo = related.getBodyPart(1);
        assertThat(logo.isMimeType("image/png")).isTrue();
        assertThat(logo.getDisposition()).isEqualToIgnoringCase("inline");
        assertThat(logo.getHeader("Content-ID")).containsExactly("<itplace-brand>");
        verify(javaMailSender).send(message);
    }

    @Test
    void sendLeavesMimeFromUnsetWhenNoExplicitSenderIsConfigured() throws Exception {
        EmailVerificationRequest request = new EmailVerificationRequest();
        request.setEmail("recipient@example.com");
        jakarta.mail.internet.MimeMessage message = new jakarta.mail.internet.MimeMessage(
                jakarta.mail.Session.getInstance(new java.util.Properties()));
        when(javaMailSender.createMimeMessage()).thenReturn(message);
        when(otpUtil.generateEmailOtp("recipient@example.com")).thenReturn("123456");

        emailService.send(request, "127.0.0.1");

        assertThat(message.getFrom()).isNull();
        verify(javaMailSender).send(message);
    }

    @Test
    void verifiedGrantIdentityAcceptsLegacyTrueAndNonceMarkers() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get("email:verified:hong@example.com"))
                .thenReturn("true", "verified:nonce-123");

        assertThat(emailService.verifiedGrantIdentity("hong@example.com")).isEqualTo("legacy");
        assertThat(emailService.verifiedGrantIdentity("hong@example.com")).isEqualTo("nonce-123");
    }

    private EmailConfirmRequest confirmRequest() {
        EmailConfirmRequest request = new EmailConfirmRequest();
        request.setEmail("hong@example.com");
        request.setVerificationCode("123456");
        return request;
    }
}
