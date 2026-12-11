package com.example.serverprovision.management.board.config;

import com.example.serverprovision.global.security.springsecurity.authorization.RoleGuardInterceptor;
import com.example.serverprovision.global.security.springsecurity.domain.Role;
import com.example.serverprovision.management.board.enums.BoardAction;
import com.example.serverprovision.management.board.exception.BoardAccessDeniedException;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.Collection;
import java.util.Optional;

/**
 * 메인보드의 등록, 수정, 상태 전환을 관리자 이상으로 막는다. 지원 승인은 최고 관리자 판정이 따로 있어 그 서비스가 본다.
 * PXE 부팅 때의 자동 등록은 이 경로를 지나지 않는다. 등록과 수정 화면은 여는 요청부터 막는다.
 */
@Configuration
public class BoardEditWebConfig implements WebMvcConfigurer {

    private static final String[] FORM_SCREENS = {"/management/board/new", "/management/board/*/edit"};

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(RoleGuardInterceptor.forMutations(BoardEditWebConfig::denial))
                .addPathPatterns("/management/board/**")
                .excludePathPatterns("/management/board/*/support/**");
        registry.addInterceptor(RoleGuardInterceptor.forEveryRequest(BoardEditWebConfig::denial))
                .addPathPatterns(FORM_SCREENS);
    }

    private static Optional<RuntimeException> denial(Collection<Role> roles) {
        return BoardAction.EDIT.allows(roles) ? Optional.empty() : Optional.of(new BoardAccessDeniedException(BoardAction.EDIT));
    }
}
