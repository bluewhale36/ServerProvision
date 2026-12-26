package com.example.serverprovision.execution.asset.config;

import com.example.serverprovision.execution.asset.enums.SystemAssetAction;
import com.example.serverprovision.execution.asset.exception.SystemAssetAccessDeniedException;
import com.example.serverprovision.global.security.springsecurity.authorization.RoleGuardInterceptor;
import com.example.serverprovision.global.security.springsecurity.domain.Role;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.Collection;
import java.util.Optional;

/**
 * 시스템 자산의 봉인과 진단 자산의 교체, 되돌리기를 최고 관리자로 막는다. 진단 자산 경로에서 상태를 바꾸는 요청은 교체와
 * 되돌리기뿐이라 경로 전체에 건다. 이력 보존 개수 저장, 다시 확인, 드라이버 페이로드 조립은 등급을 보지 않는다.
 */
@Configuration
public class SystemAssetGuardWebConfig implements WebMvcConfigurer {

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(RoleGuardInterceptor.forMutations(roles -> denial(SystemAssetAction.SEAL, roles)))
                .addPathPatterns("/system/asset/*/seal");
        registry.addInterceptor(RoleGuardInterceptor.forMutations(roles -> denial(SystemAssetAction.REPLACE, roles)))
                .addPathPatterns("/system/diagnostic-asset/**");
    }

    private static Optional<RuntimeException> denial(SystemAssetAction action, Collection<Role> roles) {
        return action.denial(roles, () -> new SystemAssetAccessDeniedException(action));
    }
}
