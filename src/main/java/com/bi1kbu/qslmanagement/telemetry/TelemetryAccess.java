package com.bi1kbu.qslmanagement.telemetry;

import java.util.HashSet;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;
import run.halo.app.core.extension.User;
import run.halo.app.core.user.service.RoleService;
import run.halo.app.extension.ReactiveExtensionClient;

@Component
public class TelemetryAccess {
    private final ReactiveExtensionClient client;
    private final RoleService roles;

    public TelemetryAccess(ReactiveExtensionClient client, RoleService roles) {
        this.client = client;
        this.roles = roles;
    }

    public record Actor(String username) { }

    public Mono<Actor> currentActor() {
        return ReactiveSecurityContextHolder.getContext()
            .mapNotNull(context -> context.getAuthentication())
            .filter(auth -> auth.isAuthenticated() && !(auth instanceof AnonymousAuthenticationToken))
            .map(auth -> new Actor(auth.getName()))
            .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.UNAUTHORIZED, "请先登录")));
    }

    // 即使普通角色被授予了菜单和路由权限，也须在执行时核对当前账号及超级管理员身份。
    public Mono<Actor> requireSuperuser(Actor actor) {
        return client.fetch(User.class, actor.username())
            .filter(user -> user.getMetadata().getDeletionTimestamp() == null
                && user.getSpec() != null && !Boolean.TRUE.equals(user.getSpec().getDisabled()))
            .flatMap(user -> roles.getRolesByUsername(actor.username()).collectList())
            .flatMap(names -> names.contains("super-role") ? Mono.just(true)
                : roles.listDependenciesFlux(new HashSet<>(names))
                    .any(role -> "super-role".equals(role.getMetadata().getName())))
            .filter(Boolean::booleanValue)
            .map(allowed -> actor)
            .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.FORBIDDEN, "仅超级管理员可以管理遥测")));
    }
}
