package com.incidentplatform.identity.repository;

import com.incidentplatform.identity.entity.AccountState;
import com.incidentplatform.identity.entity.PlatformRole;
import com.incidentplatform.identity.entity.User;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface UserRepository extends JpaRepository<User, Long> {
    Optional<User> findByEmail(String email);

    boolean existsByUsernameIgnoreCase(String username);

    boolean existsByEmailIgnoreCase(String email);

    boolean existsByPlatformRole(PlatformRole role);

    long countByPlatformRoleAndAccountState(PlatformRole role, AccountState state);

    @Query("""
            select u from User u where u.accountState in :states and
              (locate(lower(:q), lower(u.username)) > 0 or locate(lower(:q), lower(u.email)) > 0)
            """)
    Page<User> search(List<AccountState> states, String q, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.id = :id")
    Optional<User> findForUpdate(Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.id in (:actorId, :targetId) order by u.id")
    List<User> lockParticipants(Long actorId, Long targetId);
}
