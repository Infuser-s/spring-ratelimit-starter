# spring-ratelimit-starter — Claude Code instructions

Redis-backed rate-limit and IP-filter starter for Spring Boot, published to Maven Central as `in.infusers.library:spring-ratelimit-starter` (version in `pom.xml`). The repo is public: no secrets, internal hostnames or customer data in code, docs or commits.

## Build & test
- No Maven wrapper: `mvn clean install`; `mvn test`. Java 17.
- Release and signing: [docs/PUBLISHING.md](docs/PUBLISHING.md) (`Jenkinsfile_Promote`). Stage build: `Jenkinsfile`.
- Test index and gaps: [docs/TESTS.md](docs/TESTS.md), [docs/TEST_BACKLOG.md](docs/TEST_BACKLOG.md).
- A change to filter order, property names or defaults breaks consumers: update the README config section in the same change.

<!-- infusers-meta:begin -->
## Documentation & shared rules (managed in infusers-meta)

Universal rules (questions, IST, versions, cross-repo reads, branch/worktree cleanup, GitHub account, commit attribution) are owned by the global `~/.claude/CLAUDE.md` (source: `workstation/claude/` in [infusers-scripts](https://github.com/Infuser-s/infusers-scripts)); this block holds only what is specific to Infusers. Detail: [infusers-meta/docs/agent-rules](https://github.com/Infuser-s/infusers-meta/tree/master/docs/agent-rules). If that global file is missing (cloud session, new machine), the minimum is:

- Never add a `Co-Authored-By: Claude …` trailer.
- Commits, pushes, PRs and merges follow the global autonomy tiers: docs-only changes (not CLAUDE.md, `.claude/` or other agent-instruction files) on your own `claude/*` branch without asking; code changes, agent-instruction files and every merge on the user's go; a stricter rule in this repo wins.
- `gh` and `git push` act as `prasadbayi`, pinned per repo owner; never run `gh auth switch` (check with `gh api user -q .login`).
- State times in IST only; ask one question at a time, with your marked recommendation.

Infusers specifics:

- Registry: [REPOS.md](https://github.com/Infuser-s/infusers-meta/blob/master/docs/REPOS.md) (org, stack, ports, integration branch `stage` or `master`, deploy path; also `repos.json`) and [DOCS-INDEX.md](https://github.com/Infuser-s/infusers-meta/blob/master/docs/DOCS-INDEX.md). Adding, renaming, moving or retiring a repo isn't done until the registry says so; Hangar (`infusers-hangar`) is the live repo list and feature matrix.
- Ownership: shared code → `infusers-library`; authn/authz → `infusers-auth`; UI → `infusers-web-app`; build/deploy → `infusers-scripts`/`jenkins-shared-lib`; host/network facts → `infusers-scripts`; Compose stacks → `infusers-home-lab`; cross-repo policy → `infusers-meta`; domain → the owning service. Publish library changes before consumers use them.
- CI/CD: Jenkins runs stage and the prod test jobs and Sonar/OWASP; prod build+deploy to AWS is GitHub Actions on a merged PR into `prod`, never Jenkins. No manual deploys except as a last resort in an active incident (detail: `infusers-ci-cd` rule).
- Jenkins: check job status read-only from the user's Mac with `ssh jenkins` (`/var/lib/jenkins/jobs/<folder>/jobs/<job>/builds/<n>/`, top-level jobs `jobs/<job>/builds/<n>/`); only if SSH can't, ask them to sign in at jenkins.infusers.in in the built-in browser. To run a job, ask the user to run it (job and parameters), or propose they sign in there so you can start it on their go; never over SSH.
- Docs: in `docs/`, updated in the same change as the code; formats in the `infusers-docs` rule. A change to a feature, route, gate, limit, error or availability isn't done until the support bot content reflects it (`infusers-api` `support-kb`, Hangar `docs/product`, WealthLens docs; see `support-bot-content`): say what you updated, or that nothing was affected.
- Tests: update the repo's `docs/TEST_BACKLOG.md` with every test change; scope: `repo-map-and-test-scope`.
- Quality: every layer to industry standard and repo conventions, no one-off patterns; security-review changes touching auth, input, secrets, deps or access control before calling them done. No magic strings: anything used in 2+ places → one constant.
<!-- infusers-meta:end -->
