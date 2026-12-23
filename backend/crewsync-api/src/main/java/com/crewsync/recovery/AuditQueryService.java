package com.crewsync.recovery;

import com.crewsync.shared.ApiException;
import com.crewsync.shared.AuditLog;
import com.crewsync.shared.AuditLogRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class AuditQueryService {

    private final AuditLogRepository auditLogRepository;

    public AuditQueryService(AuditLogRepository auditLogRepository) {
        this.auditLogRepository = auditLogRepository;
    }

    @Transactional(readOnly = true)
    public RecoveryDtos.PagedAuditLogsResponse list(int page, int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw ApiException.businessRule("INVALID_PAGINATION", "page must be >= 0 and size must be between 1 and 100.");
        }
        Page<AuditLog> result = auditLogRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(page, size));
        List<RecoveryDtos.AuditLogResponse> content = result.getContent().stream()
                .map(a -> new RecoveryDtos.AuditLogResponse(
                        a.getId(),
                        a.getActorUserId(),
                        a.getAction(),
                        a.getEntityType(),
                        a.getEntityId(),
                        a.getBeforeJson(),
                        a.getAfterJson(),
                        a.getCorrelationId(),
                        a.getCreatedAt()
                ))
                .toList();
        return new RecoveryDtos.PagedAuditLogsResponse(
                content, result.getNumber(), result.getSize(), result.getTotalElements(), result.getTotalPages()
        );
    }
}
