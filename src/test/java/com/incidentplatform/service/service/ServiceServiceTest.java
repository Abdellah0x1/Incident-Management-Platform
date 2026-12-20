package com.incidentplatform.service.service;

import com.incidentplatform.common.Exception.ApiException;
import com.incidentplatform.common.Exception.ResourceNotFoundException;
import com.incidentplatform.service.dto.request.UpdateServiceRequest;
import com.incidentplatform.service.entity.Service;
import com.incidentplatform.service.entity.ServiceOwnership;
import com.incidentplatform.service.entity.ServiceStatus;
import com.incidentplatform.service.mapper.ServiceMapper;
import com.incidentplatform.service.repository.ServiceRepository;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ServiceServiceTest {
    private final ServiceRepository services = mock(ServiceRepository.class);
    private final ServiceService catalog = new ServiceService(services, new ServiceMapper());

    @Test
    void rejectsInvalidOrConflictingTeamAssignments() {
        assertThrows(ApiException.class, () -> new ServiceOwnership(null, List.of()));
        assertThrows(ApiException.class, () -> new ServiceOwnership(0L, List.of()));
        assertThrows(ApiException.class, () -> new ServiceOwnership(1L, List.of(1L)));
        assertThrows(ApiException.class, () -> new ServiceOwnership(1L, List.of(2L, 2L)));
        assertThrows(ApiException.class, () -> new ServiceOwnership(1L, List.of(-1L)));
    }

    @Test
    void supporterOrderIsIrrelevantAndCannotBeMutatedAfterValidation() {
        var input = new ArrayList<>(List.of(3L, 2L));
        var mapping = new ServiceOwnership(1L, input);
        input.clear();
        assertEquals(new ServiceOwnership(1L, List.of(2L, 3L)), mapping);
        assertThrows(UnsupportedOperationException.class, () -> mapping.supportingTeamIds().clear());
    }

    @Test
    void ordinaryEditsPreserveOwnership() {
        var service = new Service();
        service.setTitle("Billing");
        var original = new ServiceOwnership(10L, List.of(11L));
        service.assignOwnership(original);
        when(services.findForUpdate(4L)).thenReturn(Optional.of(service));

        assertEquals(ServiceStatus.DEGRADED, catalog.updateStatus(4L, ServiceStatus.DEGRADED).status());
        var updated = catalog.updateService(4L, new UpdateServiceRequest("Billing v2", null, ServiceStatus.DOWN));
        assertEquals("Billing v2", updated.title());
        assertEquals(ServiceStatus.DOWN, updated.status());
        assertEquals(original, service.ownership());
    }

    @Test
    void getServiceNotFoundThrowsResourceNotFound() {
        assertThrows(ResourceNotFoundException.class, () -> catalog.getService(999L));
    }
}
