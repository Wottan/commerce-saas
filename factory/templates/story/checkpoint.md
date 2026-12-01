# Story checkpoint

- Story, workflow and impact
- Phase and condition
- Approved scope, dependencies and acceptance criteria
- Git baseline (branch and base SHA)
- Candidate SHA or exact worktree diff identifier (including staged, unstaged and relevant untracked inputs)
- Completed and pending work
- Modified files, assignments, permissions and agent reports
- Quality-gates report and evidence tied to input or candidate
- Findings, mitigations and blockers
- Next concrete action
- Pending human approvals

| Story | Authorized action | Scope | Artifact or candidate | Human decision | Source reference | Validity and invalidation reason |
| --- | --- | --- | --- | --- | --- | --- |

Copy to docs/tasks/<story>/checkpoint.md. Update after each material stage, before costly checks and before every STOP. Keep secrets and sensitive data out of checkpoints and linked reports. Verify the source decision before protected actions. If inaccessible, obtain human confirmation before proceeding.

On resume, follow the recovery procedure in the orchestration policy. Record which approvals and evidence are still valid, which inputs changed, and which controls must be rerun. Preserve historical decisions and results with their original scope and candidate.
