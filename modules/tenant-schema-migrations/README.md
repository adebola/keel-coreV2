# tenant-schema-migrations

Resources-only module (no Java). The single, ordered Flyway timeline for the
**tenant** schema, under `db/migration/tenant`. `tenant-admin-app` depends on this so
the control plane has every script on its classpath WITHOUT depending on data-plane
module code. The data plane (`core-financial-app`) never sees or runs these.
