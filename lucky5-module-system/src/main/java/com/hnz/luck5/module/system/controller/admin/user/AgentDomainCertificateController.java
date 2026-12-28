package com.hnz.luck5.module.system.controller.admin.user;

import com.hnz.luck5.framework.tenant.core.aop.TenantIgnore;
import com.hnz.luck5.module.system.service.user.AgentDomainService;
import jakarta.annotation.security.PermitAll;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/system/agent-domain")
@RequiredArgsConstructor
@Slf4j
public class AgentDomainCertificateController {

    private final AgentDomainService agentDomainService;

    @PermitAll
    @TenantIgnore
    @GetMapping("/certificate")
    public ResponseEntity<Void> permitCertificate(@RequestParam(name = "domain", required = false) String domain) {
        try {
            return agentDomainService.canIssueCertificate(domain)
                    ? ResponseEntity.noContent().build() : ResponseEntity.notFound().build();
        } catch (RuntimeException ex) {
            // Caddy uses the HTTP status as authorization, independent of the application's error envelope.
            log.warn("Agent domain certificate permission lookup failed", ex);
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
        }
    }
}
