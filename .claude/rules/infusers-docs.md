---
paths:
  - "docs/**"
  - "README.md"
  - "CHANGELOG.md"
---
<!-- Managed by infusers-meta (docs/agent-rules/claude-rules/infusers-docs.md): edit it there, then run tools/sync-claude-md.py --apply. -->
<!-- check-ignore: CHANGELOG.md --> <!-- check-ignore: SECURITY.md --> <!-- check-ignore: BACKLOG.md --> <!-- check-ignore: docs/FEATURES.md -->
# Infusers docs conventions

- Docs live in `docs/`, updated in the same change as the code; repo root only `README.md`, `CLAUDE.md`, `CHANGELOG.md`, tool-generated files. Stray root docs move into `docs/` with their links fixed.
- `CATALOG.md` (`Feature | Status | Summary | Doc`) = shipped; `BACKLOG.md` (`ID | Title | Priority | Status | Doc | Type`) = open work only, row removed when done; `SECURITY.md` (`ID | Title | Severity | Status | Doc`, optional `Category | Env`: tag new rows) = open findings, no secrets or internal hostnames; `product/*.md` = end-user docs. Table formats: [DOC_FORMAT.md](https://github.com/Infuser-s/infusers-hangar/blob/master/docs/engineering/DOC_FORMAT.md).
- Hangar reads these plus requirements: push, then run a sync.
- A feature spanning two or more repos also gets a `FEAT-nn` row in infusers-meta `docs/FEATURES.md` ([features](https://github.com/Infuser-s/infusers-meta/blob/master/docs/agent-rules/features.md)).
- Support bot: a feature, route, gate, limit, error or availability change updates `infusers-api` `support-kb`, Hangar `docs/product` and WealthLens docs as it applies ([support-bot-content](https://github.com/Infuser-s/infusers-meta/blob/master/docs/agent-rules/support-bot-content.md)).
- Portability: reference other repos by GitHub link, never `~/` or `/Users/...` paths.
