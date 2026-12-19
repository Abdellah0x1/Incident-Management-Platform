package com.incidentplatform.identity.controller;

import com.incidentplatform.common.dto.PageResponse;
import com.incidentplatform.identity.dto.requests.UpdatePlatformRoleRequest;
import com.incidentplatform.identity.dto.requests.UpdateProfileRequest;
import com.incidentplatform.identity.dto.response.AccountStateResponse;
import com.incidentplatform.identity.dto.response.CurrentUserResponse;
import com.incidentplatform.identity.dto.response.UserResponse;
import com.incidentplatform.identity.entity.AccountState;
import com.incidentplatform.identity.service.AccountLifecycleService;
import com.incidentplatform.identity.service.UserService;
import com.incidentplatform.incident.dto.response.OutstandingAssignment;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/users")
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;
    private final AccountLifecycleService lifecycle;

    @GetMapping("/me")
    public ResponseEntity<CurrentUserResponse> getCurrentUser() {
        return ResponseEntity.ok(userService.getCurrentUserProfile());
    }

    @PutMapping("/me")
    public ResponseEntity<UserResponse> updateCurrentUser(@Valid @RequestBody UpdateProfileRequest request) {
        return ResponseEntity.ok(userService.updateCurrentUserProfile(request));
    }

    @GetMapping
    public ResponseEntity<PageResponse<UserResponse>> getAllUsers(
            @RequestParam(defaultValue = "ACTIVE") String state,
            @RequestParam(defaultValue = "") String q,
            @PageableDefault(size = 20, sort = "username") Pageable pageable) {
        return ResponseEntity.ok(userService.getAllUsers(state, q, pageable));
    }

    @GetMapping("/{id}")
    public ResponseEntity<UserResponse> getUser(@PathVariable Long id) {
        return ResponseEntity.ok(userService.getUser(id));
    }

    @PatchMapping("/{id}/role")
    @PreAuthorize("hasAuthority('PLATFORM_ADMIN')")
    public ResponseEntity<?> retiredRole(@PathVariable Long id) {
        return ResponseEntity.status(HttpStatus.GONE).body(Map.of(
                "status", 410, "error", "Gone", "code", "LEGACY_ROLE_RETIRED",
                "message", "Use PATCH /api/users/" + id + "/platform-role or update a team membership"));
    }

    @PatchMapping("/{id}/platform-role")
    public ResponseEntity<UserResponse> updatePlatformRole(
            @PathVariable Long id,
            @Valid @RequestBody UpdatePlatformRoleRequest request) {
        return ResponseEntity.ok(lifecycle.updatePlatformRole(id, request.platformRole()));
    }

    @PostMapping("/{id}/deactivate")
    public AccountStateResponse deactivate(@PathVariable Long id) {
        return lifecycle.changeState(id, AccountState.INACTIVE);
    }

    @PostMapping("/{id}/reactivate")
    public AccountStateResponse reactivate(@PathVariable Long id) {
        return lifecycle.changeState(id, AccountState.ACTIVE);
    }

    @GetMapping("/{id}/outstanding-assignments")
    public PageResponse<OutstandingAssignment> outstandingAssignments(
            @PathVariable Long id, @PageableDefault(size = 20) Pageable pageable) {
        return lifecycle.outstandingAssignments(id, pageable);
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('PLATFORM_ADMIN')")
    public ResponseEntity<?> retiredDelete(@PathVariable Long id) {
        return ResponseEntity.status(HttpStatus.GONE).body(Map.of(
                "status", 410, "error", "Gone", "code", "USER_DELETE_RETIRED",
                "message", "Use POST /api/users/" + id + "/deactivate"));
    }
}
