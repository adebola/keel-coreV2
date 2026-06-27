# Keycloak setup for the Keel control plane

The control plane (`tenant-admin-app`) authenticates operators against the **`keel-admin`**
realm and provisions per-tenant realms using a **master-realm** service-account client. This
directory provisions both.

## Files

| File | Realm | Scope | Notes |
|---|---|---|---|
| `import/keel-admin-realm.json` | `keel-admin` | **all envs** | Roles, scopes, the `roles`/`web-origins` scopes, the `tenant-admin-app` console client, the `platform-admin` user. Production-safe. |
| `import/keel-admin-realm.dev.json` | `keel-admin` | **dev/staging only** | Partial import: the `keel-admin-cli` password-grant client + a **hardcoded `amr=[otp]` mapper that FAKES MFA**. Never import to production. |
| `seed-keycloak.py` | master (+ optional dev) | **all envs** | Creates the `keel-provisioner` service-account client and grants its admin role — the one thing realm import cannot do. Optionally creates the dev CLI client. |

## Apply

**1. Import the base realm** (every environment) — either mount it for `--import-realm`
(see `ops/docker-compose.yml`), or in the Admin Console: *Create realm → resource file →
`keel-admin-realm.json`*.

**2. Create the provisioner client** (every environment) — import cannot assign service-account
roles, so run:

```bash
KC_URL=http://localhost:9090 KC_ADMIN_USER=admin KC_ADMIN_PASS=admin \
  KEEL_PROVISIONER_SECRET="$(openssl rand -hex 24)" \
  python3 ops/keycloak/seed-keycloak.py
```

Feed the chosen `KEEL_PROVISIONER_SECRET` to the app as `KEEL_KEYCLOAK_CLIENT_SECRET`.

**3. (dev/staging only) add the test CLI client** — either partial-import
`keel-admin-realm.dev.json` (Console → keel-admin → *Realm settings → Action → Partial import →
Clients*), or run step 2 with `SEED_DEV_CLIENT=true` (also resets the `platform-admin` password).

## Run the app against it

```bash
SPRING_PROFILES_ACTIVE=keycloak,relay \
KEEL_ADMIN_ISSUER=http://localhost:9090/realms/keel-admin \
KEEL_KEYCLOAK_BASE_URL=http://localhost:9090 \
KEEL_KEYCLOAK_CLIENT_SECRET=<provisioner secret> \
mvn -pl apps/tenant-admin-app -am spring-boot:run
```

Get an operator token (dev CLI client) and call the API:

```bash
TOKEN=$(curl -s http://localhost:9090/realms/keel-admin/protocol/openid-connect/token \
  -d client_id=keel-admin-cli -d client_secret=keel-admin-cli-dev-secret \
  -d grant_type=password -d username=platform-admin -d 'password=<password>' \
  | python3 -c 'import sys,json;print(json.load(sys.stdin)["access_token"])')

curl -i -X POST http://localhost:8081/v1/tenants \
  -H "Authorization: Bearer $TOKEN" -H "Idempotency-Key: $(uuidgen)" \
  -H "Content-Type: application/json" -d '{"name":"Acme MFB"}'
```

## Production checklist (must do before live)

- **Do NOT import `keel-admin-realm.dev.json`.** Its `amr` mapper hardcodes `amr=[otp]`, which
  defeats the API's MFA control — any token would pass the MFA gate.
- **Real MFA is an open item.** The API requires the token's `amr` to contain a strong factor,
  but Keycloak does not emit `amr` natively. Production needs either a real `amr` source (OTP
  required-action + a conditional/SPI mapper) or a change to `MfaPolicy` to use `acr`/step-up.
  Until then the MFA gate cannot be satisfied in prod without the (insecure) hardcoded mapper.
- **Change the `platform-admin` password** (it ships temporary) and rotate
  `KEEL_KEYCLOAK_CLIENT_SECRET`.
- **Tighten the provisioner role.** `seed-keycloak.py` grants the master `admin` role for
  convenience; for least privilege use `create-realm` plus management roles on each created realm.
- **Operator users need `firstName`, `lastName`, and a verified `email`** (Keycloak 26 "Verify
  Profile"), or direct-grant logins fail with *"Account is not fully set up"*.