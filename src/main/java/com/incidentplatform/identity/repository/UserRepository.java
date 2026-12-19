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

import java.util.Optional;

@Repository
public interface UserRepository extends JpaRepository<User, Long> {
    Optional<User> findByEmail(String email);

    boolean existsByUsernameIgnoreCase(String username);

    boolean existsByEmailIgnoreCase(String email);

    boolean existsByPlatformRole(PlatformRole role);

    long countByPlatformRoleAndAccountState(PlatformRole role, AccountState state);

    Page<User> findByAccountState(AccountState state, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.id = :id")
    Optional<User> findForUpdate(Long id);
}
