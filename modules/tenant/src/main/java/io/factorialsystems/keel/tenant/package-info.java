/**
 * Tenant module - PUBLISHED API. The CONTROL PLANE: tenant lifecycle and the tenant registry (which
 * lives in the shared catalog schema, NOT in a tenant schema). The data plane must NOT depend on
 * this module - it reacts to tenant.* events and reads validated tenant context from the edge.
 */
package io.factorialsystems.keel.tenant;
