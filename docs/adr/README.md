# Architecture Decision Records

ADRs version alongside the code they govern.

| ADR | Title |
|-----|-------|
| 0001 | Event store / event bus split via transactional outbox |
| 0002 | Money value type and asset-class abstraction |
| 0003 | Schema-per-tenant isolation + connection routing |
| 0004 | Idempotency key convention and storage |
| 0005 | UTC time discipline |
| 0006 | API conventions (errors, pagination, versioning, request-id) |
| 0007 | Interim Keycloak auth model |
| 0008 | Serialisation and transport by surface |
| 0009 | Tenant admin as a control-plane service |
| 0010 | Multi-tenant schema migration |
| 0011 | Keycloak realm-per-tenant and multi-realm token validation |
| 0012 | MyBatis as the standard for data access |

0001-0007 were drafted in Phase 0. 0008-0010 below were added during Phase 1 design.
