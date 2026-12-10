package com.example.serverprovision.management.bios.config;

import com.example.serverprovision.global.security.springsecurity.authorization.RoleGuardInterceptor;
import com.example.serverprovision.global.security.springsecurity.domain.Role;
import com.example.serverprovision.management.bios.enums.BiosAction;
import com.example.serverprovision.management.bios.exception.BiosAccessDeniedException;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.Collection;
import java.util.Optional;

/**
 * BIOS 펌웨어의 등록, 수정, 순위 변경, 상태 전환을 관리자 이상으로 막는다. 등록은 올리기와 중복 확인 창의 진행, 교체까지
 * 요청이 여럿이라 경로에 건다. 승인과 자료는 판정과 문구가 따로 있어 그 서비스가 본다. 무결성 다시 검증은 누구나 한다.
 * 등록과 수정 화면은 여는 요청부터 막는다. 열어도 제출이 거절될 화면이기 때문이다.
 */
@Configuration
public class BiosEditWebConfig implements WebMvcConfigurer {

    private static final String[] FORM_SCREENS = {
            "/management/bios/new", "/management/bios/*/new", "/management/bios/*/bios/*/edit"};

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(RoleGuardInterceptor.forMutations(BiosEditWebConfig::denial))
                .addPathPatterns("/management/bios/**")
                .excludePathPatterns(
                        "/management/bios/*/bios/*/approval/**",
                        "/management/bios/*/bios/*/materials/**",
                        "/management/bios/*/bios/*/collection/**",
                        "/management/bios/*/bios/*/verify");
        registry.addInterceptor(RoleGuardInterceptor.forEveryRequest(BiosEditWebConfig::denial))
                .addPathPatterns(FORM_SCREENS);
    }

    private static Optional<RuntimeException> denial(Collection<Role> roles) {
        return BiosAction.EDIT.allows(roles) ? Optional.empty() : Optional.of(new BiosAccessDeniedException(BiosAction.EDIT));
    }
}
