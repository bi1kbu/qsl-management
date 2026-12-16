package com.bi1kbu.qslmanagement.telemetry;

import org.springframework.http.HttpStatus;
import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatcher;
import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatchers;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;
import run.halo.app.security.AdditionalWebFilter;

// 原生模型接口不能绕开参与确认、审计与修订检查。2.x 仅注册以下两个共享模型。
@Component
public class TelemetryStorageGuard implements AdditionalWebFilter {
    private static final String PREFIX = "/apis/" + TelemetrySettings.GROUP + "/v1alpha1/";
    private final ServerWebExchangeMatcher storage = ServerWebExchangeMatchers.pathMatchers(
        PREFIX + "telemetrysettings/**", PREFIX + "telemetryreportlogs/**");

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        return storage.matches(exchange).flatMap(match -> {
            if (!match.isMatch()) {
                return chain.filter(exchange);
            }
            exchange.getResponse().setStatusCode(HttpStatus.FORBIDDEN);
            return exchange.getResponse().setComplete();
        });
    }
}
