package com.incidentplatform.common.security;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.incidentplatform.identity.entity.User;
import lombok.Getter;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.List;

@Getter
public final class UserDetailsImpl implements UserDetails {

    private final Long id;
    private final String username;
    private final String email;
    @JsonIgnore
    private final String password;
    @JsonIgnore
    private final long sessionGeneration;
    private final boolean enabled;
    private final List<SimpleGrantedAuthority> authorities;

    private UserDetailsImpl(User user) {
        id = user.getId();
        username = user.getUsername();
        email = user.getEmail();
        password = user.getPassword();
        sessionGeneration = user.getSessionGeneration();
        enabled = user.isActive();
        authorities = List.of(new SimpleGrantedAuthority(user.legacyAuthority().name()),
                new SimpleGrantedAuthority("PLATFORM_" + user.getPlatformRole().name()));
    }

    public static UserDetailsImpl build(User user) {
        return new UserDetailsImpl(user);
    }
}
