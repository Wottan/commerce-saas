# Story quality gates

- Story and checkpoint link
- Date and environment
- Verification recommendation for the candidate identified in the checkpoint

| Control ID and check | Status | Evidence (command, validator version, exit code, result, expected and actual duration) | Applicability, material inputs and reuse or invalidation reason |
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

Label each result as structural check, desk exercise or observed behavior. For a hosted CI result, record the PR head, base and executed revision. Link an existing result when it covers multiple controls.

## Incident ledger

- Story budget and source, active time and attempts used, limits and balance
- Incident ID, related control, class, cause or hypothesis and evidence link
- Incident limit and balance, adjustment reason and source
- Progress, next action, owner and unblock condition

| Attempt ID | Incident ID | Strategy and material inputs | Reserved and used active time, separate wait | Result and evidence |
| --- | --- | --- | --- | --- |

Use one ledger entry per attempt and refer to it from related incidents or controls. Sum unique attempts for the story. Preserve IDs and balances when work changes hands. Link to user-imposed limits in the checkpoint authorization table.
