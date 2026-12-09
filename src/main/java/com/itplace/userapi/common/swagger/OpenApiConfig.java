package com.itplace.userapi.common.swagger;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI openAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("itPlace User API")
                        .description("itPlace 사용자 API 명세서입니다. 통신사 멤버십 혜택, 지도, 사용자 계정 및 추천 기능을 제공합니다. 일반 JSON 응답은 ApiResponse 형식을 사용하며 SSE 스트림과 일부 인증 응답은 별도 형식입니다. 실제 경로별 인증·권한과 CSRF 요구사항은 SecurityConfig 및 정적 swagger.yml을 기준으로 확인하세요.")
                        .version("1.0.0"))
                .addServersItem(new Server().url("http://localhost:8080").description("로컬 테스트 서버"))
                .addServersItem(new Server().url("https://userapi.itplace.click").description("User API host"))
                .components(new Components()
                        .addSecuritySchemes("cookieAuth", new SecurityScheme()
                                .type(SecurityScheme.Type.APIKEY)
                                .in(SecurityScheme.In.COOKIE)
                                .name("access")
                                .description("로그인 후 발급되는 JWT 액세스 토큰 쿠키")));
    }
}
