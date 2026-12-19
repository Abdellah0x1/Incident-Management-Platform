package com.incidentplatform.identity.entity;

import com.incidentplatform.team.entity.Team;
import jakarta.persistence.*;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Size;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;
import org.hibernate.annotations.DynamicUpdate;

import java.time.LocalDateTime;
import java.util.Objects;
import java.util.Set;

@Entity
@Table(name = "users")
@Getter
@Setter
// A profile edit must not write back stale role or session fields.
@DynamicUpdate
@NoArgsConstructor
@ToString(exclude = {"password", "teams"})
public class User {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private String username;

    @Column(nullable = false, unique = true)
    @Email
    private String email;

    @Column(nullable = false)
    @Size(min = 8, message = "password must contain at least 8 characters")
    private String password;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ROLE role;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private PlatformRole platformRole = PlatformRole.USER;

    public boolean isPlatformAdmin() {
        return platformRole == PlatformRole.ADMIN;
    }

    // Ignore stale legacy admin rights after platform demotion.
    public ROLE legacyAuthority() {
        return role == ROLE.ADMIN && !isPlatformAdmin() ? ROLE.VIEWER : role;
    }

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    @Setter(AccessLevel.NONE)
    private AccountState accountState = AccountState.ACTIVE;

    @Column(nullable = false)
    @Setter(AccessLevel.NONE)
    private long sessionGeneration;

    public boolean isActive() {
        return accountState == AccountState.ACTIVE;
    }

    public void changeState(AccountState state) {
        if (isActive() && state == AccountState.INACTIVE) {
            sessionGeneration = Math.incrementExact(sessionGeneration);
        }
        accountState = Objects.requireNonNull(state);
    }

    private LocalDateTime createdAt;

    @ManyToMany(fetch = FetchType.LAZY)
    @JoinTable(name = "user_teams",
            joinColumns = @JoinColumn(name = "user_id"),
            inverseJoinColumns = @JoinColumn(name = "team_id"))
    private Set<Team> teams;

    @PrePersist
    public void prePersist() {
        this.createdAt = LocalDateTime.now();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        User user = (User) o;
        return id != null && id.equals(user.id);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(id);
    }
}
