package com.ticketflow.auditservice;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "audit_entries")
class AuditEntry {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;
    @Column(nullable = false, unique = true)
    UUID eventId;
    @Column(nullable = false)
    String type;
    @Column(nullable = false)
    String entityType;
    @Column(nullable = false)
    String entityId;
    @Column(nullable = false)
    int eventVersion;
    @Lob @Column(nullable = false)
    String payload;
    @Column(nullable = false)
    Instant occurredAt;

    protected AuditEntry() {}
}
