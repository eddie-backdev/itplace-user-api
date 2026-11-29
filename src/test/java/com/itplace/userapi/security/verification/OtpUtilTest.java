package com.itplace.userapi.security.verification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;
import java.time.Duration;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OtpUtilTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    @Test
    void validateEmailOtpReturnsTrueOnlyWhenAtomicRedisValidationConsumesCode() {
        when(redisTemplate.execute(
                org.mockito.ArgumentMatchers.<RedisScript<Long>>any(),
                anyList(),
                any(),
                any(),
                any()
        )).thenReturn(1L, 0L);
        OtpUtil otpUtil = new OtpUtil(redisTemplate);

        assertThat(otpUtil.validateEmailOtp("hong@example.com", "123456")).isTrue();
        assertThat(otpUtil.validateEmailOtp("hong@example.com", "123456")).isFalse();
    }

    @Test
    void generatedEmailOtpKeepsSixDigitsAndUsesConfiguredTtl() {
        @SuppressWarnings("unchecked")
        ValueOperations<String, String> values = org.mockito.Mockito.mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(values);
        OtpUtil otpUtil = new OtpUtil(redisTemplate);

        String code = otpUtil.generateEmailOtp("hong@example.com");

        assertThat(code).matches("\\d{6}");
        verify(values).set("email:hong@example.com", code, Duration.ofMinutes(OtpUtil.EMAIL_OTP_TTL_MINUTES));
    }
}
