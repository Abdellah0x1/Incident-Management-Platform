package com.incidentplatform.team.controller;

import com.incidentplatform.common.dto.PageResponse;
import com.incidentplatform.team.dto.request.SetMembershipRequest;
import com.incidentplatform.team.dto.response.MembershipResponse;
import com.incidentplatform.team.dto.response.TeamMemberResponse;
import com.incidentplatform.team.dto.response.TeamResponse;
import com.incidentplatform.team.service.TeamMembershipService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/teams/{teamId}/members")
@RequiredArgsConstructor
public class TeamMembershipController {
    private final TeamMembershipService memberships;

    @GetMapping
    public PageResponse<TeamMemberResponse> roster(@PathVariable Long teamId,
            @RequestParam(defaultValue = "") String q, @PageableDefault(size = 20) Pageable page) {
        return memberships.roster(teamId, q, page);
    }

    @PutMapping("/{userId}")
    public ResponseEntity<MembershipResponse> set(@PathVariable Long teamId, @PathVariable Long userId,
            @Valid @RequestBody SetMembershipRequest request) {
        var result = memberships.set(teamId, userId, request.teamRole());
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK).body(result.membership());
    }

    @PostMapping("/{userId}")
    public ResponseEntity<TeamResponse> addObserver(@PathVariable Long teamId, @PathVariable Long userId,
            @RequestBody(required = false) String body) {
        if (body != null && !body.isBlank()) {
            return ResponseEntity.badRequest().build();
        }
        return ResponseEntity.ok(memberships.addObserver(teamId, userId));
    }

    @DeleteMapping("/{userId}")
    public TeamResponse remove(@PathVariable Long teamId, @PathVariable Long userId) {
        return memberships.remove(teamId, userId);
    }
}
