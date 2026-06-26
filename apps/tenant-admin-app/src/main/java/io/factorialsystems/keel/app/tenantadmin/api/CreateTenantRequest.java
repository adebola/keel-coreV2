package io.factorialsystems.keel.app.tenantadmin.api;

import jakarta.validation.constraints.NotBlank;

/** Body of {@code POST /v1/tenants}. */
public record CreateTenantRequest(@NotBlank String name) {}
