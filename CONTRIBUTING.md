# Contributing to Keel

## Workflow
- Trunk-based: short-lived branches off `main`, small PRs, merge behind green CI.
- Branch protection: the `verify`, `security`, and `integration` checks are required.
- Conventional Commits (`feat:`, `fix:`, `refactor:`, `test:`, `docs:`, `chore:`).

## Before you push
- `pre-commit install` once; gitleaks runs on every commit.
- `mvn spotless:apply` to format (google-java-format). Spotless is configured in the
  parent POM but is intentionally non-gating in CI for now - run it locally.
- `mvn -DskipITs verify` for the fast loop (unit + ArchUnit). Integration tests
  (`*IT`) run via failsafe and in the `integration` CI job.

## Architecture discipline
- The `architecture-tests` module enforces the module DAG and api/internal
  boundaries. Do not relax those rules to make code compile - fix the design.
- Architecture decisions go in `docs/adr/` as new numbered ADRs.

## Supply chain
- Pin third-party GitHub Actions by commit SHA before production.
- Dependabot raises weekly dependency PRs (Maven, Actions, Docker).
