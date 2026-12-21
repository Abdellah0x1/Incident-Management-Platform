package com.incidentplatform.team.service;

import com.incidentplatform.identity.entity.PlatformRole;
import com.incidentplatform.identity.entity.User;
import com.incidentplatform.team.entity.TeamRole;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.security.access.AccessDeniedException;

import static org.junit.jupiter.api.Assertions.*;

class AdministrationMatrixTest {
    @ParameterizedTest
    @CsvSource({
            "USER, , false, false",
            "USER, OBSERVER, false, false",
            "USER, RESPONDER, false, false",
            "USER, TEAM_LEAD, true, false",
            "ADMIN, , true, true"
    })
    void teamManagementAndPlatformAdministrationAreSeparate(PlatformRole platform, TeamRole role,
                                                            boolean managesTeam, boolean managesPlatform) {
        var actor = new User();
        actor.setPlatformRole(platform);
        var policy = new MembershipPolicy(actor, role);
        if (managesTeam) assertDoesNotThrow(policy::requireManager);
        else assertThrows(AccessDeniedException.class, policy::requireManager);
        assertEquals(managesPlatform, actor.isPlatformAdmin());
    }
}
