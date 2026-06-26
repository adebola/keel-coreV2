package io.factorialsystems.keel.tenant.internal.persistence;

import java.time.Instant;
import java.util.UUID;

/**
 * A {@code catalog.provisioning_job} row: one saga step's status, making provisioning restartable.
 * {@code detail} is a JSON string (errors, timings) mapped to a {@code jsonb} column.
 */
public record ProvisioningJobRow(
    UUID jobId, UUID tenantId, String step, String status, String detail, Instant updatedAt) {}
