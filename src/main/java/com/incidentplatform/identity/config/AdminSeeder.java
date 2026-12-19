package com.incidentplatform.identity.config;

import com.incidentplatform.identity.dto.requests.RegisterRequest;
import com.incidentplatform.identity.entity.PlatformRole;
import com.incidentplatform.identity.entity.ROLE;
import com.incidentplatform.identity.entity.User;
import com.incidentplatform.identity.repository.UserRepository;
import jakarta.validation.Validator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import static java.nio.charset.StandardCharsets.UTF_8;

@Component
@Profile("!test")
@ConditionalOnProperty(name = "app.bootstrap.enabled", havingValue = "true")
@RequiredArgsConstructor
@Slf4j
public class AdminSeeder implements ApplicationRunner {

    private final UserRepository users;
    private final PasswordEncoder encoder;
    private final Validator validator;
    private final JdbcTemplate sql;

    @Value("${app.bootstrap.username:}")
    private String username;
    @Value("${app.bootstrap.email:}")
    private String email;
    @Value("${app.bootstrap.password:}")
    private String password;

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        // Serialize first boot across replicas, including concurrent registration.
        sql.execute("LOCK TABLE users IN SHARE ROW EXCLUSIVE MODE");
        if (users.existsByPlatformRole(PlatformRole.ADMIN)) {
            log.info("Administrator already exists, skipping bootstrap");
            return;
        }

        var request = new RegisterRequest();
        request.setUsername(username);
        request.setEmail(email);
        request.setPassword(password);
        if (!validator.validate(request).isEmpty() || password.getBytes(UTF_8).length > 72) {
            throw new IllegalStateException("Invalid first-admin settings. Check APP_BOOTSTRAP_USERNAME, "
                    + "APP_BOOTSTRAP_EMAIL and APP_BOOTSTRAP_PASSWORD");
        }
        if (users.existsByEmailIgnoreCase(email) || users.existsByUsernameIgnoreCase(username)) {
            throw new IllegalStateException("Bootstrap identity already in use. Existing users cannot be promoted by bootstrap");
        }

        User admin = new User();
        admin.setUsername(username);
        admin.setEmail(email);
        admin.setPassword(encoder.encode(password));
        admin.setRole(ROLE.VIEWER);
        admin.setPlatformRole(PlatformRole.ADMIN);
        users.save(admin);
        log.info("Created first administrator. Disable bootstrap and remove its credentials");
    }
}
