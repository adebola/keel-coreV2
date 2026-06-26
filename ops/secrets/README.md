# Secrets (sops + age)

- Generate an age key locally: `age-keygen -o ~/.config/sops/age/keys.txt`.
- Put the public key into `.sops.yaml` under `age:`.
- Encrypt: `sops --encrypt secrets.dev.yaml > secrets.dev.enc.yaml`.
- Only `*.enc.yaml` is committed. Plaintext `secrets.*.yaml` is gitignored.
- CI decrypts using the `SOPS_AGE_KEY` repository secret.
