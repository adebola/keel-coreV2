/**
 * Persistence plumbing for MyBatis (ADR-0012). Shared type handlers and conventions.
 *
 * <p>MyBatis is the standard for all module/domain data access: each module owns its mappers under
 * its {@code internal} package, annotated {@code @Mapper}, with SQL kept explicit and reviewable.
 * Bare JdbcTemplate is acceptable ONLY in platform plumbing (schema routing, outbox relay,
 * migration runners), never for domain reads/writes.
 */
package io.factorialsystems.keel.persistence;
