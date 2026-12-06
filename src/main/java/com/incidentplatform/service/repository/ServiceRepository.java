package com.incidentplatform.service.repository;

import com.incidentplatform.service.entity.Service;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ServiceRepository extends JpaRepository<Service, Long> {
    boolean existsByTitleIgnoreCase(String title);


    @Query("SELECT s.status, COUNT(s) FROM Service s GROUP BY s.status")
    List<Object[]> countByStatusGrouped();


}
j