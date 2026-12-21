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

Record the existing human decision as the source of the internal delegation. Specify story, objective, permitted paths and resources, actions, limits and closing condition. Continue in-scope coordination, validation and remediation within that grant. Verify each protected action against the actual decision and its conditions, including resource, destination and candidate when applicable. Tag creation, tag push and release publication also require explicit authorization for the respective action. Give each specialist the relevant inputs and prior evidence. Link their result once.

On `Reanudar US-004`, locate the story checkpoint and gate report, compare recorded branch, HEAD and candidate against Git status and staged, unstaged and untracked inputs, and reconcile the approved scope. Verify applicable authorization sources and current dependencies. Invalidate only affected decisions and controls when scope, reviewed artifact, candidate or relevant inputs change. For example, a diff change may invalidate merge authorization and candidate-bound validation while leaving unchanged requirements approval valid. Keep prior records and mark why they expired. Reuse evidence only for unchanged inputs. Resume the recorded action once its prerequisites are satisfied.

## Incident diagnosis and recovery

Keep the incident and attempt ledger in the gate report. Give each incident a stable ID linked to the control and symptom. Record classification, confirmed cause or working hypothesis, redacted evidence, strategy, result, owner and next action. Include the ID and ledger link in the checkpoint so the next session can recover the current balance.

Set an aggregate story budget for diagnostic attempts or active time at intake and record its source. Track both attempts and active time across the story regardless of which limit applies. Charge each experiment once to the story ledger, including failed attempts and work by specialists. Record queued or external wait time separately. A first trial budget for an incident is two experiments or 15 active minutes, whichever comes first, subject to the remaining story budget. Check the incident and story balances before starting and stop on the first applicable limit. Keep prior charges when a session ends, an incident is reopened, delegated, renamed, split or reclassified. A split shares the remaining budget of its original incident until evidence establishes independent causes. If incidents merge, retain the attempt history and count each attempt once. Distinct incidents still draw from the story balance.

The principal reserves an attempt and its active-time allowance in the ledger before starting or delegating it. Deduct open reservations from both available balances. Reconcile unused time against the actual charge at completion. Recover outstanding reservations on resume before allocating their balance again.

The principal can adjust an operational allocation within the authorized scope and user limits. Record the previous limit, consumption, reason and revised limit. A limit imposed by the user can only be raised by that user. At a block, record the source, condition for resuming and next action. Continue any independent authorized work within its limits.

| Class | Evidence for classification |
| --- | --- |
| `PRODUCT_FAILURE` | Contract fails with a checked fixture and validator. |
| `TEST_FIXTURE_FAILURE` | Scenario setup violates an assumption of the test. |
| `VALIDATOR_FAILURE` | Validator accepts a known negative or rejects a known positive. |
| `INFRASTRUCTURE_FAILURE` | An environment resource prevents the check. |
| `EXTERNAL_DEPENDENCY_FAILURE` | An external dependency prevents the operation. |
| `SECURITY_FAILURE` | Evidence shows a failed security control. |
| `AUTHORIZATION_FAILURE` | Required permission is missing, expired or denied. |
| `FLAKY_TEST` | Equivalent material inputs yield contradictory results. |
| `POLICY_BLOCKED` | An identified policy prevents the operation. Record its source. |
| `UNKNOWN_FAILURE` | Available evidence leaves the cause unresolved. |

Use the smallest experiment that can distinguish causes. Repeat a failed strategy only if new evidence changes the hypothesis or relevant inputs.

| Progress | Next action |
| --- | --- |
| `PROGRESS` | Evidence rules out a hypothesis or improves a reproducible outcome. Continue within budget. |
| `STAGNATION` | The repeated result adds no information. Close that strategy and look for a discriminating alternative within budget. |
| `REGRESSION` | A previously covered control worsens. Preserve its prior result and isolate the changed inputs. |
| `BLOCKED` | A budget, dependency, rule or decision prevents further work. Record the unblock condition. |
| `RESOLVED` | The minimum reproduction and affected checks pass. Link the evidence and close the incident. |
