package io.factorialsystems.keel.tenant.command;

public record CreateTenant(String idempotencyKey, String name) {}
