package io.factorialsystems.keel.customer.command;

public record RegisterCustomer(
    String idempotencyKey, String firstName, String lastName, String bvn) {}
