---
paths:
  - ".github/**"
  - "**/Jenkinsfile*"
---
<!-- Managed by infusers-meta (docs/agent-rules/claude-rules/infusers-ci-cd.md): edit it there, then run tools/sync-claude-md.py --apply. -->
# Infusers CI/CD split

- **Jenkins** runs stage (build, deploy, tests), the prod test jobs (api, UI) and prod SonarQube/OWASP.
- **Prod build+deploy to AWS is GitHub Actions**, not Jenkins: a merged PR into `prod` triggers `infusers-shared-actions` `prod-build-deploy.yml` (OIDC → ECR `:<git-sha>` → SSM); its post-deploy webhook starts Jenkins prod api-test, then Selenium.
- Jenkins holds no AWS credentials and never builds or deploys prod; leftover prod build/deploy code in a Jenkinsfile or `deployAWS` is superseded.
- No manual deploys except as a last resort in an active incident.
- Design: [PROD_CICD_PROPOSAL.md](https://github.com/Infuser-s/infusers-scripts/blob/master/docs/PROD_CICD_PROPOSAL.md).
