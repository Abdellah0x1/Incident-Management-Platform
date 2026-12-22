package com.incidentplatform.service.repository;

import com.incidentplatform.service.ServiceTeamLookup;
import com.incidentplatform.service.dto.response.ServiceChoice;
import com.incidentplatform.service.entity.Service;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.Set;

@Repository
public interface ServiceRepository extends JpaRepository<Service, Long>, ServiceTeamLookup {
    boolean existsByTitleIgnoreCase(String title);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from Service s where s.id = :id")
    Optional<Service> findForUpdate(Long id);

    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select s from Service s where s.id = :id")
    Optional<Service> findForCommand(Long id);

    Page<Service> findByOwnerTeamIdIsNull(Pageable page);

    @Override
    @Query(value = """
            select owner_team_id from services where id = :serviceId and owner_team_id is not null
            union
            select m.team_id from service_support_teams m join services s on s.id = m.service_id
            where s.id = :serviceId and s.owner_team_id is not null
            """, nativeQuery = true)
    Set<Long> operationalTeamIds(Long serviceId);

    @Override
    @Query(value = """
            select distinct new com.incidentplatform.service.dto.response.ServiceChoice(s.id, s.title)
            from Service s left join s.supportingTeamIds support
            where s.ownerTeamId is not null and (s.ownerTeamId in :teamIds or support in :teamIds)
              and locate(lower(:q), lower(s.title)) > 0
            order by s.title, s.id
            """, countQuery = """
            select count(distinct s.id) from Service s left join s.supportingTeamIds support
            where s.ownerTeamId is not null and (s.ownerTeamId in :teamIds or support in :teamIds)
              and locate(lower(:q), lower(s.title)) > 0
            """)
    Page<ServiceChoice> mappedServices(Set<Long> teamIds, String q, Pageable page);

    @Override
    @Query(value = """
            select exists(select from services where owner_team_id = :teamId)
                or exists(select from service_support_teams where team_id = :teamId)
            """, nativeQuery = true)
    boolean referencesTeam(Long teamId);

    @Query("SELECT s.status, COUNT(s) FROM Service s GROUP BY s.status")
    List<Object[]> countByStatusGrouped();
}
