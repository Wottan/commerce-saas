# Story checkpoint

- Story, workflow, product profile, operation impact and candidate maturity
- Phase and condition
- Approved scope, dependencies and acceptance criteria
- Git baseline (branch and base SHA)
- Candidate SHA or exact worktree diff identifier (including staged, unstaged and relevant untracked inputs)
- Completed and pending work
- Modified files, assignments, permissions and agent reports
- Gate report link and evidence IDs
- Active incident IDs and incident ledger link
- Findings, mitigations and blockers
- Next concrete action
- Pending human approvals and grant limits in the authorization table

| Story | Authorized action | Scope and permitted resources | Artifact, candidate or destination | Human decision and source reference | Limits and closing condition | Validity and invalidation reason |
| --- | --- | --- | --- | --- | --- | --- |

Copy to docs/tasks/<story>/checkpoint.md. Update after each material stage, before costly checks and before every STOP. Keep secrets and sensitive data out of checkpoints and linked reports. Verify the source decision before protected actions. If inaccessible, obtain human confirmation before proceeding.

On resume, follow the recovery procedure in the orchestration policy. Record which approvals and evidence are still valid, which inputs changed, and which controls must be rerun. Preserve historical decisions and results with their original scope and candidate.

Keep decisions in the authorization table. Follow the gate report links for control results, attempt history and budget balances. Link an existing blocker record when it already contains the next action.
