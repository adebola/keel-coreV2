# ADR-0007: Interim auth model (Keycloak)

## Status
Accepted (Phase 0)

## Context
The platform needs tenant identity and API client credentials now, without committing
to an expensive managed IdP. Auth0 was evaluated and rejected: per-user USD pricing
creates FX exposure for a Nigerian startup.

## Decision
Self-host Keycloak in Docker Compose as the interim identity provider: OAuth2
client-credentials per tenant client, plus internal RBAC. A static API key is
acceptable for the earliest POC. Revisit a managed/clustered IdP post-funding;
because the interface is standard OIDC/OAuth2, that migration carries no lock-in.

## Consequences
No per-user or FX cost. The trade-off is the operational burden of self-hosting
Keycloak. The standards-based interface preserves the migration path.
