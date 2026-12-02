# Agent orchestration

The principal owns scope, planning, coordination, evidence, corrective work and the final recommendation. Identify the story and choose the workflow, inspect Git and repository instructions, create or recover the checkpoint, determine impact and dependencies, and verify applicable approvals. Continue authorized internal work through implementation, validation and remediation without asking the user to relay assignments. STOP for a mandatory approval, material blocker, scope expansion or authorization conflict. Record the next concrete action before each STOP.

Work directly on small tasks. Select specialists by complexity and risk, with at most two subagents concurrently. Give each assignment the story and phase, objective, authorized paths and permissions, minimal context, acceptance criteria, deliverable and candidate under review when applicable. Require a report with role, work performed, paths modified or reviewed, findings, actual evidence, blockers and recommendation. Keep producers independent of reviewers for the same artifact. Reuse current independent review evidence when it covers the gate and its inputs. Assign a fresh review when applicable evidence is missing or invalidated. Sequentialize writes to shared files. The principal consolidates reports and updates the checkpoint after every material stage.

## Story lifecycle

Record one phase and one condition. The selected workflow determines the applicable phases and review depth. Record why a conditional phase is skipped.

| Phase | Entry | Result and exit |
| --- | --- | --- |
| INTAKE | Story request | Repository, baseline, scope, impact, dependencies, workflow and checkpoint established |
| FUNCTIONAL_ANALYSIS | Intake established | Acceptance criteria recorded. Obtain functional scope approval where the workflow requires it |
| TECHNICAL_DESIGN | Applicable functional gate resolved | Design and migration impact documented. Obtain technical-plan approval where required |
| IMPLEMENTATION | Applicable functional, design and implementation approvals verified | In-scope changes and candidate recorded |
| VALIDATION | Candidate identified | Run applicable gates and independent reviews, fix in-scope findings and refresh affected evidence |
| RELEASE_CANDIDATE | Candidate meets applicable release gates | Bind review, tests and handoff to the exact candidate and record pending integration approvals |
| INTEGRATION | Required action-specific authorization verified | Perform only the authorized integration actions and record their actual outcomes |
| DONE | Workflow completion verified | Record disposition and final evidence. A merge-ready candidate is still in RELEASE_CANDIDATE until authorized integration occurs |

Use ACTIVE while authorized work can proceed, AWAITING_APPROVAL at a human gate, BLOCKED when a material dependency prevents progress, and COMPLETED at DONE. Record the specific reason and next action when waiting or blocked.

## Approval and recovery

Record each decision against its story, authorized action, scope, artifact or candidate, decision, source reference and validity. Verify the actual human decision before a protected action. The checkpoint is a record and cannot independently authorize an action. If the source is unavailable, ask the human to confirm the exact action before proceeding.

Preserve workflow gates for functional scope, technical design and implementation when applicable. Obtain separate action-specific human authorization before commit, publication (including remote creation or push), pull request, merge, deployment and any destructive action allowed by security policy. One decision may name multiple actions explicitly. Confirm expanded scope before working on it.

On `Reanudar US-004`, locate the story checkpoint and gate report, compare recorded branch, HEAD and candidate against Git status and staged, unstaged and untracked inputs, and reconcile the approved scope. Verify applicable authorization sources and current dependencies. Invalidate only affected decisions and controls when scope, reviewed artifact, candidate or relevant inputs change. For example, a diff change may invalidate merge authorization and candidate-bound validation while leaving unchanged requirements approval valid. Keep prior records and mark why they expired. Reuse evidence only for unchanged inputs. Resume the recorded action once its prerequisites are satisfied.
