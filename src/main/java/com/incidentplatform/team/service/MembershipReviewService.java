package com.incidentplatform.team.service;

import com.incidentplatform.common.dto.PageResponse;
import com.incidentplatform.team.dto.response.MembershipReviewRow;
import com.incidentplatform.team.repository.MembershipReviewRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.io.PrintWriter;
import java.util.Objects;

@Service
@RequiredArgsConstructor
@PreAuthorize("hasAuthority('PLATFORM_ADMIN')")
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class MembershipReviewService {
    private final MembershipReviewRepository findings;

    public PageResponse<MembershipReviewRow> page(Pageable page) {
        return PageResponse.from(findings.page(PageRequest.of(page.getPageNumber(), page.getPageSize())));
    }

    public void export(PrintWriter writer) {
        writer.print("userId,accountState,legacyRole,platformRole,teamId,teamRole,reason\r\n");
        findings.forEach(row -> {
            // Only numeric IDs and closed enums belong in this export.
            writer.print(String.join(",", cell(row.userId()), cell(row.accountState()), cell(row.legacyRole()),
                    cell(row.platformRole()), cell(row.teamId()), cell(row.teamRole()), row.reason().name()));
            writer.print("\r\n");
        });
    }

    private String cell(Object value) {
        return Objects.toString(value, "");
    }
}
