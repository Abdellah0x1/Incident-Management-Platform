package com.incidentplatform.identity.service;

import com.incidentplatform.common.Exception.ApiException;
import com.incidentplatform.common.Exception.ResourceNotFoundException;
import com.incidentplatform.common.dto.PageResponse;
import com.incidentplatform.common.utils.AuthUtils;
import com.incidentplatform.identity.dto.requests.UpdateProfileRequest;
import com.incidentplatform.identity.dto.response.CurrentUserResponse;
import com.incidentplatform.identity.dto.response.UserResponse;
import com.incidentplatform.identity.entity.AccountState;
import com.incidentplatform.identity.entity.User;
import com.incidentplatform.identity.mapper.UserMapper;
import com.incidentplatform.identity.repository.UserRepository;
import com.incidentplatform.team.repository.TeamMembershipRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class UserService {

    private final UserRepository userRepository;
    private final UserMapper userMapper;
    private final AuthUtils authUtils;
    private final TeamMembershipRepository memberships;

    @Transactional(readOnly = true)
    public CurrentUserResponse getCurrentUserProfile() {
        User user = authUtils.getCurrentUser();
        return new CurrentUserResponse(userMapper.toResponse(user), memberships.forUser(user.getId()));
    }

    @Transactional
    public UserResponse updateCurrentUserProfile(UpdateProfileRequest request) {
        User currentUser = authUtils.getCurrentUser();
        if (!request.username().equalsIgnoreCase(currentUser.getUsername())
                && userRepository.existsByUsernameIgnoreCase(request.username())) {
            throw new ApiException("Username '" + request.username() + "' is already taken");
        }
        currentUser.setUsername(request.username());
        return userMapper.toResponse(userRepository.save(currentUser));
    }

    @Transactional(readOnly = true)
    public PageResponse<UserResponse> getAllUsers(String state, String query, Pageable page) {
        if (!"ACTIVE".equals(state) && !authUtils.getCurrentUser().isPlatformAdmin()) {
            throw new AccessDeniedException("Administrator required");
        }
        var states = switch (state) {
            case "ACTIVE" -> List.of(AccountState.ACTIVE);
            case "INACTIVE" -> List.of(AccountState.INACTIVE);
            case "ALL" -> List.of(AccountState.values());
            default -> throw new ApiException("Unknown user state");
        };
        var stable = PageRequest.of(page.getPageNumber(), page.getPageSize(), page.getSort().and(Sort.by("id")));
        return PageResponse.from(userRepository.search(states, query.strip(), stable).map(userMapper::toResponse));
    }

    @Transactional(readOnly = true)
    public UserResponse getUser(Long id) {
        return userMapper.toResponse(findUserOrThrow(id));
    }

    private User findUserOrThrow(Long id) {
        return userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("User", "id", id));
    }
}
