# Story checkpoint

- Story and status
- Approved scope, criteria and approval reference
- Branch and base SHA
- Candidate revision or worktree diff identifier
- Current phase
- Completed tasks
- Pending tasks
- Modified files
- Agents, assignments and permissions
- Agent results and report references
- Test evidence and quality-gates report
- Security findings and mitigations
- Blockers and risks
- Next concrete action
- Pending human approvals

Copy to docs/tasks/<story>/checkpoint.md. Update after each material stage, before expensive operations and at handoff. Keep credentials, tokens and sensitive data out of checkpoints and linked reports.

On resume, read the checkpoint and referenced reports, run git status --short --branch and git rev-parse HEAD, and compare the current diff to the candidate. Confirm scope and approvals. Reuse evidence for unchanged inputs and rerun only invalidated or outstanding controls. Resume from the recorded action after reconciliation.
