package com.incidentplatform.team.controller;

import com.incidentplatform.common.dto.PageResponse;
import com.incidentplatform.team.dto.response.MembershipReviewRow;
import com.incidentplatform.team.service.MembershipReviewService;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpHeaders;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;

@RestController
@RequestMapping("/api/admin/membership-review")
@PreAuthorize("hasAuthority('PLATFORM_ADMIN')")
@RequiredArgsConstructor
public class MembershipReviewController {
    private final MembershipReviewService review;

    @GetMapping
    public PageResponse<MembershipReviewRow> page(@PageableDefault(size = 20) Pageable page) {
        return review.page(page);
    }

    @GetMapping("/export")
    public void export(HttpServletResponse response) throws IOException {
        response.setContentType("text/csv;charset=UTF-8");
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=membership-review.csv");
        review.export(response.getWriter());
    }
}
