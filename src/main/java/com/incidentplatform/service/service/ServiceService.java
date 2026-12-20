package com.incidentplatform.service.service;

import com.incidentplatform.common.Exception.ApiException;
import com.incidentplatform.common.Exception.ResourceNotFoundException;
import com.incidentplatform.common.dto.PageResponse;
import com.incidentplatform.service.dto.request.UpdateServiceRequest;
import com.incidentplatform.service.dto.response.ServiceResponse;
import com.incidentplatform.service.entity.Service;
import com.incidentplatform.service.entity.ServiceStatus;
import com.incidentplatform.service.mapper.ServiceMapper;
import com.incidentplatform.service.repository.ServiceRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Component
@RequiredArgsConstructor
public class ServiceService {

    private final ServiceRepository serviceRepository;
    private final ServiceMapper mapper;

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ServiceResponse getService(Long serviceId) {
        return mapper.toResponse(findServiceOrThrow(serviceId));
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResponse<ServiceResponse> getAllServices(Pageable pageable) {
        return PageResponse.from(serviceRepository.findAll(pageable).map(mapper::toResponse));
    }

    @PreAuthorize("hasAuthority('PLATFORM_ADMIN')")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResponse<ServiceResponse> unmapped(Pageable page) {
        var stable = PageRequest.of(page.getPageNumber(), page.getPageSize(), Sort.by("title", "id"));
        return PageResponse.from(serviceRepository.findByOwnerTeamIdIsNull(stable).map(mapper::toResponse));
    }

    @Transactional
    public ServiceResponse updateService(Long serviceId, UpdateServiceRequest request) {
        Service service = lockService(serviceId);

        if (request.title() != null && !request.title().isBlank()) {
            if (!request.title().equalsIgnoreCase(service.getTitle())
                    && serviceRepository.existsByTitleIgnoreCase(request.title())) {
                throw new ApiException("Service with title '" + request.title() + "' already exists");
            }
            service.setTitle(request.title());
        }
        if (request.description() != null && !request.description().isBlank()) {
            service.setDescription(request.description());
        }
        if (request.status() != null) {
            service.setStatus(request.status());
        }

        return mapper.toResponse(service);
    }

    @Transactional
    public ServiceResponse updateStatus(Long serviceId, ServiceStatus status) {
        Service service = lockService(serviceId);
        service.setStatus(status);
        return mapper.toResponse(service);
    }

    @PreAuthorize("hasAuthority('PLATFORM_ADMIN')")
    @Transactional
    public void deleteService(Long serviceId) {
        Service service = lockService(serviceId);
        serviceRepository.delete(service);
    }

    private Service lockService(Long serviceId) {
        return serviceRepository.findForUpdate(serviceId)
                .orElseThrow(() -> new ResourceNotFoundException("Service", "id", serviceId));
    }

    private Service findServiceOrThrow(Long serviceId) {
        return serviceRepository.findById(serviceId)
                .orElseThrow(() -> new ResourceNotFoundException("Service", "id", serviceId));
    }
}
