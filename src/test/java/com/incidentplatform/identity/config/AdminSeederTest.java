package com.incidentplatform.identity.config;

import com.incidentplatform.identity.entity.PlatformRole;
import com.incidentplatform.identity.entity.User;
import com.incidentplatform.identity.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AdminSeederTest {

    private final UserRepository users = mock(UserRepository.class);
    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withBean(UserRepository.class, () -> users)
            .withBean(JdbcTemplate.class, () -> mock(JdbcTemplate.class))
            .withBean(PasswordEncoder.class, () -> mock(PasswordEncoder.class))
            .withBean(LocalValidatorFactoryBean.class)
            .withUserConfiguration(AdminSeeder.class);

    @Test
    void noAdminByDefaultEvenWhenLegacySettingsRemain() {
        context.withPropertyValues("app.admin.username=legacy").run(app -> {
            assertNull(app.getStartupFailure());
            assertTrue(app.getBeansOfType(AdminSeeder.class).isEmpty());
        });
    }

    @Test
    void enablingBootstrapWithoutPasswordFailsInsteadOfChoosingADefault() {
        context.withPropertyValues("app.bootstrap.enabled=true", "app.bootstrap.username=first",
                "app.bootstrap.email=first@example.test", "app.bootstrap.password=").run(app -> {
            var seeder = app.getBean(AdminSeeder.class);
            var failure = assertThrows(IllegalStateException.class, () -> seeder.run(null));
            assertTrue(failure.getMessage().contains("APP_BOOTSTRAP_PASSWORD"));
            verify(users, never()).save(any(User.class));
        });
    }

    @Test
    void anExistingAdminRegardlessOfStatePreventsRebootstrap() {
        when(users.existsByPlatformRole(PlatformRole.ADMIN)).thenReturn(true);
        context.withPropertyValues("app.bootstrap.enabled=true").run(app -> {
            app.getBean(AdminSeeder.class).run(null);
            verify(users).existsByPlatformRole(PlatformRole.ADMIN);
            verifyNoMoreInteractions(users);
        });
    }

    @Test
    void bootstrapDoesNotPromoteAnExistingAccount() {
        when(users.existsByEmailIgnoreCase("first@example.test")).thenReturn(true);
        context.withPropertyValues("app.bootstrap.enabled=true", "app.bootstrap.username=first",
                "app.bootstrap.email=first@example.test", "app.bootstrap.password=" + java.util.UUID.randomUUID())
                .run(app -> {
                    var seeder = app.getBean(AdminSeeder.class);
                    var failure = assertThrows(IllegalStateException.class, () -> seeder.run(null));
                    assertTrue(failure.getMessage().contains("already in use"));
                    verify(users, never()).save(any(User.class));
                });
    }
}
