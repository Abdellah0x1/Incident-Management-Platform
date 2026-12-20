package com.incidentplatform.service.controller;

import com.incidentplatform.common.dto.PageResponse;
import com.incidentplatform.service.dto.request.CreateServiceRequest;
import com.incidentplatform.service.dto.request.SetServiceOwnershipRequest;
import com.incidentplatform.service.dto.request.UpdateServiceRequest;
import com.incidentplatform.service.dto.request.UpdateServiceStatusRequest;
import com.incidentplatform.service.dto.response.ServiceResponse;
import com.incidentplatform.service.service.ServiceOwnershipService;
import com.incidentplatform.service.service.ServiceService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/services")
@RequiredArgsConstructor
public class ServiceController {

    private final ServiceService serviceService;
    private final ServiceOwnershipService ownership;

    @PostMapping
    public ResponseEntity<ServiceResponse> createService(@Valid @RequestBody CreateServiceRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ownership.create(request));
    }

    @GetMapping
    public ResponseEntity<PageResponse<ServiceResponse>> getAllServices(
            @PageableDefault(size = 20, sort = "title") Pageable pageable) {
        return ResponseEntity.ok(serviceService.getAllServices(pageable));
    }

    @GetMapping("/unmapped")
    public PageResponse<ServiceResponse> unmapped(@PageableDefault(size = 20) Pageable pageable) {
        return serviceService.unmapped(pageable);
    }

    @GetMapping("/{id}")
    public ResponseEntity<ServiceResponse> getService(@PathVariable Long id) {
        return ResponseEntity.ok(serviceService.getService(id));
    }

    @PutMapping("/{id}/ownership")
    public ServiceResponse setOwnership(@PathVariable Long id, @Valid @RequestBody SetServiceOwnershipRequest request) {
        return ownership.replace(id, request);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAnyAuthority('INCIDENT_MANAGER', 'ADMIN')")
    public ResponseEntity<ServiceResponse> updateService(
            @PathVariable Long id,
            @Valid @RequestBody UpdateServiceRequest request) {
        return ResponseEntity.ok(serviceService.updateService(id, request));
    }

    @PatchMapping("/{id}/status")
    @PreAuthorize("hasAnyAuthority('INCIDENT_MANAGER', 'ADMIN')")
    public ResponseEntity<ServiceResponse> updateStatus(
            @PathVariable Long id,
            @Valid @RequestBody UpdateServiceStatusRequest request) {
        return ResponseEntity.ok(serviceService.updateStatus(id, request.status()));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteService(@PathVariable Long id) {
        serviceService.deleteService(id);
        return ResponseEntity.noContent().build();
    }
}
