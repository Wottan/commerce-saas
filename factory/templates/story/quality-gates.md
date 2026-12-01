# Story quality gates

- Story and impact level
- Branch, base SHA and candidate revision or worktree diff identifier
- Date and environment
- Phase, condition, decision and pending approvals
- Relevant inputs per control and reason for any invalidation

| Control | Status | Evidence (command, version, exit code, result) | Applicability or justification |
| --- | --- | --- | --- |
| Acceptance and regression | | | |
| Unit, integration and end-to-end tests | | | |
| Build and CI | | | |
| Java dependency scan | | | |
| npm dependency audit | | | |
| Image scan by digest | | | |
| Secret detection | | | |
| GitHub Actions validation | | | |
| OpenAPI validation | | | |
| Authentication, authorization and session review | | | |
| Negative OIDC tests | | | |
| Database migrations and privileges | | | |
| Sensitive data in logs and artifacts | | | |
| Independent review | | | |

Use PASS, FAIL, NOT RUN or NOT APPLICABLE for each row. Split rows when outcomes differ. Record redacted evidence and scope. Record findings, remediation and explicit exceptions with approver, rationale, owner and expiration.

Distinguish executable checks from declarative checks and desk exercises. Record the candidate each review actually evaluated.
