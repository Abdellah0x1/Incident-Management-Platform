package com.incidentplatform.team.entity;

import com.incidentplatform.identity.entity.User;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

@Entity
@Table(name = "user_teams")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Getter
public class TeamMembership {
    @EmbeddedId
    private TeamMembershipId id;

    @MapsId("userId")
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id")
    private User user;

    @MapsId("teamId")
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "team_id")
    private Team team;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private TeamRole teamRole;

    @Column(nullable = false)
    private Instant changedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "changed_by")
    private User changedBy;

    public TeamMembership(User user, Team team, TeamRole role, User actor) {
        this.id = new TeamMembershipId(user.getId(), team.getId());
        this.user = user;
        this.team = team;
        changeRole(role, actor);
    }

    public void changeRole(TeamRole role, User actor) {
        if (role != teamRole) {
            teamRole = Objects.requireNonNull(role);
            changedBy = Objects.requireNonNull(actor);
            changedAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
        }
    }
}
