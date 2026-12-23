package com.crewsync.shared;

import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.UUID;

@Service
public class AuditService {

    private final AuditLogRepository auditLogRepository;
    private final ObjectMapper objectMapper;

    public AuditService(AuditLogRepository auditLogRepository, ObjectMapper objectMapper) {
        this.auditLogRepository = auditLogRepository;
        this.objectMapper = objectMapper;
    }

    public void record(UUID actorUserId,
                       String action,
                       String entityType,
                       UUID entityId,
                       Object beforeState,
                       Object afterState) {
        AuditLog entry = new AuditLog(
                UUID.randomUUID(),
                actorUserId,
                action,
                entityType,
                entityId,
                toJson(beforeState),
                toJson(afterState),
                MDC.get(CorrelationIdFilter.MDC_KEY),
                Instant.now()
        );
        auditLogRepository.save(entry);
    }

    private String toJson(Object value) {
        if (value == null) {
            return null;
        }
        return objectMapper.writeValueAsString(value);
    }
}
