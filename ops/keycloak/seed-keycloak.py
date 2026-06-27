#!/usr/bin/env python3
"""Seed the Keycloak objects that a realm import cannot create on its own.

The keel-admin realm is created by importing ops/keycloak/import/keel-admin-realm.json
(and, for dev/staging, the keel-admin-realm.dev.json overlay). This script handles the two
things that import cannot do reliably:

  1. The master-realm `keel-provisioner` service-account client + its admin role mapping
     (service-account role mappings are not carried by realm/partial import). Needed in EVERY
     environment so the control plane can create per-tenant realms.
  2. (dev/staging only) the `keel-admin-cli` password-grant client + hardcoded amr mapper, as an
     alternative to importing keel-admin-realm.dev.json, plus resetting the platform-admin password.

Idempotent. Configure via environment variables:

  KC_URL                     Keycloak base URL            (default http://localhost:8088)
  KC_ADMIN_USER / KC_ADMIN_PASS  master admin creds       (default admin / admin)
  KEEL_PROVISIONER_SECRET    secret set on keel-provisioner; feed to KEEL_KEYCLOAK_CLIENT_SECRET
  SEED_DEV_CLIENT            "true" to also create the dev CLI client + amr + reset pw (default false)
  KEEL_ADMIN_CLI_SECRET      dev CLI client secret        (default keel-admin-cli-dev-secret)
  PLATFORM_ADMIN_PW          dev platform-admin password  (default Keel#Admin#2026!)

Example (dev):
  KEEL_PROVISIONER_SECRET=keel-provisioner-dev-secret SEED_DEV_CLIENT=true python3 seed-keycloak.py
Example (staging/live - provisioner only, real secret):
  KC_URL=https://id.keel.io KC_ADMIN_USER=... KC_ADMIN_PASS=... \
    KEEL_PROVISIONER_SECRET="$(openssl rand -hex 24)" python3 seed-keycloak.py
"""
import json
import os
import urllib.error
import urllib.parse
import urllib.request

KC = os.environ.get("KC_URL", "http://localhost:8088").rstrip("/")
ADMIN_USER = os.environ.get("KC_ADMIN_USER", "admin")
ADMIN_PASS = os.environ.get("KC_ADMIN_PASS", "admin")
PROVISIONER_SECRET = os.environ.get("KEEL_PROVISIONER_SECRET", "keel-provisioner-dev-secret")
SEED_DEV_CLIENT = os.environ.get("SEED_DEV_CLIENT", "false").lower() == "true"
CLI_SECRET = os.environ.get("KEEL_ADMIN_CLI_SECRET", "keel-admin-cli-dev-secret")
PLATFORM_ADMIN_PW = os.environ.get("PLATFORM_ADMIN_PW", "Keel#Admin#2026!")


def _req(method, url, token=None, data=None, form=False):
    headers, body = {}, None
    if form:
        body = urllib.parse.urlencode(data).encode()
        headers["Content-Type"] = "application/x-www-form-urlencoded"
    elif data is not None:
        body = json.dumps(data).encode()
        headers["Content-Type"] = "application/json"
    if token:
        headers["Authorization"] = "Bearer " + token
    req = urllib.request.Request(url, data=body, headers=headers, method=method)
    try:
        with urllib.request.urlopen(req) as r:
            raw = r.read().decode()
            return r.status, (json.loads(raw) if raw.strip() else None), r.headers
    except urllib.error.HTTPError as e:
        raw = e.read().decode()
        return e.code, (json.loads(raw) if raw.strip().startswith(("{", "[")) else raw), e.headers


def admin_token():
    st, body, _ = _req(
        "POST", f"{KC}/realms/master/protocol/openid-connect/token", form=True,
        data={"client_id": "admin-cli", "grant_type": "password",
              "username": ADMIN_USER, "password": ADMIN_PASS})
    assert st == 200, f"admin auth failed: {st} {body}"
    return body["access_token"]


def ensure_client(realm, rep, tok):
    cid = rep["clientId"]
    _, existing, _ = _req("GET", f"{KC}/admin/realms/{realm}/clients?clientId={cid}", token=tok)
    if existing:
        internal = existing[0]["id"]
        _req("PUT", f"{KC}/admin/realms/{realm}/clients/{internal}", token=tok, data={**existing[0], **rep})
        print(f"  [=] {realm}/{cid} updated")
        return internal
    st, _, hdrs = _req("POST", f"{KC}/admin/realms/{realm}/clients", token=tok, data=rep)
    assert st in (201, 204), f"create {cid} failed: {st}"
    print(f"  [+] {realm}/{cid} created")
    return hdrs["Location"].rstrip("/").split("/")[-1]


def ensure_mapper(realm, client, mapper, tok):
    _, mappers, _ = _req(
        "GET", f"{KC}/admin/realms/{realm}/clients/{client}/protocol-mappers/models", token=tok)
    for m in mappers or []:
        if m["name"] == mapper["name"]:
            _req("PUT", f"{KC}/admin/realms/{realm}/clients/{client}/protocol-mappers/models/{m['id']}",
                 token=tok, data={**m, **mapper})
            print(f"  [=] mapper {mapper['name']} updated")
            return
    _req("POST", f"{KC}/admin/realms/{realm}/clients/{client}/protocol-mappers/models", token=tok, data=mapper)
    print(f"  [+] mapper {mapper['name']} created")


def add_default_scope(realm, client, scope_name, tok):
    _, scopes, _ = _req("GET", f"{KC}/admin/realms/{realm}/client-scopes", token=tok)
    sid = next((s["id"] for s in scopes if s["name"] == scope_name), None)
    if sid:
        # The realm assigns tenant:* as OPTIONAL by default; a scope can't be both, and the
        # default PUT no-ops while it's optional. Drop the optional assignment first (404 if absent).
        _req("DELETE", f"{KC}/admin/realms/{realm}/clients/{client}/optional-client-scopes/{sid}", token=tok)
        _req("PUT", f"{KC}/admin/realms/{realm}/clients/{client}/default-client-scopes/{sid}", token=tok, data={})
        print(f"  [=] default scope {scope_name}")
    else:
        print(f"  [!] scope {scope_name} not found (import keel-admin-realm.json first)")


def assign_realm_role(realm, user_id, role_name, tok):
    st, role, _ = _req("GET", f"{KC}/admin/realms/{realm}/roles/{role_name}", token=tok)
    if st == 200:
        _req("POST", f"{KC}/admin/realms/{realm}/users/{user_id}/role-mappings/realm",
             token=tok, data=[{"id": role["id"], "name": role["name"]}])
        print(f"  [=] role {role_name} -> user")
    else:
        print(f"  [!] role {role_name} not found in {realm}")


def main():
    tok = admin_token()
    print(f"admin auth OK ({KC})\n")

    print("master/keel-provisioner (all environments):")
    prov = ensure_client("master", {
        "clientId": "keel-provisioner", "name": "Keel Tenant Provisioner",
        "enabled": True, "protocol": "openid-connect", "publicClient": False,
        "serviceAccountsEnabled": True, "standardFlowEnabled": False,
        "directAccessGrantsEnabled": False, "secret": PROVISIONER_SECRET,
    }, tok)
    _, sa, _ = _req("GET", f"{KC}/admin/realms/master/clients/{prov}/service-account-user", token=tok)
    # 'admin' grants cross-realm management for dev; tighten to create-realm + per-realm roles for prod.
    assign_realm_role("master", sa["id"], "admin", tok)

    if SEED_DEV_CLIENT:
        print("\nkeel-admin/keel-admin-cli (DEV/STAGING ONLY - fakes MFA):")
        cli = ensure_client("keel-admin", {
            "clientId": "keel-admin-cli", "name": "Keel Admin CLI (dev)",
            "enabled": True, "protocol": "openid-connect", "publicClient": False,
            "serviceAccountsEnabled": False, "standardFlowEnabled": False,
            "directAccessGrantsEnabled": True, "secret": CLI_SECRET,
        }, tok)
        ensure_mapper("keel-admin", cli, {
            "name": "dev-amr-otp", "protocol": "openid-connect",
            "protocolMapper": "oidc-hardcoded-claim-mapper",
            "config": {"claim.name": "amr", "claim.value": "[\"otp\"]", "jsonType.label": "JSON",
                       "access.token.claim": "true", "id.token.claim": "false",
                       "userinfo.token.claim": "false"}}, tok)
        for s in ("roles", "tenant:read", "tenant:provision", "tenant:suspend"):
            add_default_scope("keel-admin", cli, s, tok)
        _, users, _ = _req("GET", f"{KC}/admin/realms/keel-admin/users?username=platform-admin", token=tok)
        if users:
            uid = users[0]["id"]
            _req("PUT", f"{KC}/admin/realms/keel-admin/users/{uid}/reset-password", token=tok,
                 data={"type": "password", "value": PLATFORM_ADMIN_PW, "temporary": False})
            assign_realm_role("keel-admin", uid, "platform-super-admin", tok)
            print("  [=] platform-admin password reset (non-temporary)")

        # The browser console client (keel-admin-web uses tenant-admin-app) also needs amr so
        # browser logins pass the API's MFA gate in dev. Additive mapper; the client is otherwise
        # production-safe. Production must remove it and use real acr step-up instead.
        print("\nkeel-admin/tenant-admin-app (DEV ONLY - browser MFA shortcut):")
        web = _req("GET", f"{KC}/admin/realms/keel-admin/clients?clientId=tenant-admin-app", token=tok)[1]
        if web:
            ensure_mapper("keel-admin", web[0]["id"], {
                "name": "dev-amr-otp", "protocol": "openid-connect",
                "protocolMapper": "oidc-hardcoded-claim-mapper",
                "config": {"claim.name": "amr", "claim.value": "[\"otp\"]", "jsonType.label": "JSON",
                           "access.token.claim": "true", "id.token.claim": "false",
                           "userinfo.token.claim": "false"}}, tok)

    print("\nDone. Set KEEL_KEYCLOAK_CLIENT_SECRET to the provisioner secret when running the app.")


if __name__ == "__main__":
    main()