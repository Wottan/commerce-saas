---
name: quality-gates
description: Run builds, tests, security review and release checks; use before accepting a feature or staging candidate.
---

Follow factory/policies/definition-of-done.md. Run backend/frontend tests available, validate migration order, inspect config/secrets and ask read-only reviewer. Report pass, fail or not-run explicitly. Do not report success for skipped checks.

Use factory/templates/story/quality-gates.md and select checks by impact. Record PASS, FAIL, NOT RUN or NOT APPLICABLE with evidence and justification. Update the checkpoint and verify evidence against the final candidate before recommending merge.
