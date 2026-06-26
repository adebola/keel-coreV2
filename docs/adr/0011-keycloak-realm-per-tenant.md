# ADR-0011: Keycloak realm-per-tenant and multi-realm token validation

## Status
Accepted (Phase 1)

## Context
Keel is multi-tenant SaaS. Each tenant needs isolated identity for its own staff and
service accounts (not its millions of banking end-users, who live in the tenant's own
systems). Keel staff and machine identities are separate again.

## Decision
A static `keel-admin` realm for Keel staff + the `keel-provisioner` machine identity,
and one realm per tenant (`tenant-<id>`) created during provisioning. **realm = tenant =
schema** is one boundary enforced three ways.

- **Control plane** (`tenant-admin-app`): single-issuer resource server against
  `keel-admin`. It also *populates* the registry (realm/issuer -> tenant -> schema)
  during provisioning.
- **Data plane** (`core-financial-app`): multi-realm. A
  `RegistryAuthenticationManagerResolver` reads the token issuer, checks the registry
  EVERY request (so suspension is enforced at auth), caches the per-issuer JWKS decoder,
  then a `TenantContextFilter` pins tenant + schema from the VERIFIED issuer (never a
  header). Schema routing reads that context.
- **Authorities:** realm roles -> `ROLE_*`, client scopes -> `SCOPE_*`.
- Reusable pieces live in the `keel-security` platform module; the data-plane app
  supplies the concrete registry-backed `TenantRegistry`.

## Consequences
Strong isolation; auth and data-routing enforce the same boundary. Realm-creation is a
master-realm privilege, so the provisioner is the most privileged identity (DDL +
Keycloak-admin) - which is why it lives only in the control plane. Issuer hostnames must
be stable (internal vs external) or validation fails. Realm-per-tenant suits Keel's
tens-to-hundreds of tenants; revisit if the tenancy model ever changes scale.
