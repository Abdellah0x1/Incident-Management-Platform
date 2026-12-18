package com.incidentplatform.common.security;

import com.incidentplatform.common.utils.JwtUtils;
import com.incidentplatform.identity.entity.User;
import com.incidentplatform.identity.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class UserDetailsServiceImpl implements UserDetailsService {

    private final UserRepository userRepository;

    public UserDetailsImpl loadSession(JwtUtils.Session session) {
        return userRepository.findById(session.userId())
                .filter(User::isActive)
                .filter(user -> user.getSessionGeneration() == session.generation())
                .map(UserDetailsImpl::build)
                .orElseThrow(() -> new UsernameNotFoundException("Invalid session"));
    }

    @Override
    public UserDetails loadUserByUsername(String email) {
        return userRepository.findByEmail(email)
                .map(UserDetailsImpl::build)
                .orElseThrow(() -> new UsernameNotFoundException("Unknown account"));
    }
}
