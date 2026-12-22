# Definition of Done

Record product profile, operation impact and candidate maturity separately.

| Product profile | Context for selecting controls |
| --- | --- |
| L0 | Demo or laboratory with synthetic data. |
| L1 | Commercial MVP. Trace affected customer flows to acceptance. |
| L2 | Operational product. Check continuity, compatibility and recovery where affected. |
| L3 | Mission-critical product. Trace risk to the expected response and independently verify failure and recovery for affected critical functions. |

A reversible local edit usually has low impact. A bounded behavior or contract change usually has medium impact. Changes affecting persistent data, privileges or sensitive resources have high impact. Revisit the control selection when impact grows. Profile and maturity never grant permission or waive an applicable security control.

| Level | Required evidence |
| --- | --- |
| 1 — Small change | Directly affected validation and focused regression checks |
| 2 — Functional story | Acceptance, unit, integration and applicable security checks, with E2E for affected critical flows |
| 3 — Release candidate | Full suite, regression, applicable scans, CI on the candidate, QA, security, reviewer and consolidated evidence |

Trace acceptance criteria to implementation and tests. Check builds and database migrations when affected. Document reproducible commands, scope and risks. Use the [quality-gates template](../templates/story/quality-gates.md) and the [security policy](security.md).

Run focused checks during edits. Before merge, bind evidence to the final SHA or the exact candidate diff with its base SHA and relevant inputs. Reuse evidence only when its inputs are unchanged. Record PASS, FAIL, NOT RUN or NOT APPLICABLE with justification. A skipped applicable control cannot count as passed. Get explicit human approval before commit, publication (including push), pull request, merge or deployment.

## Candidate maturity

During development, run checks affected by the current change. A local release candidate is ready to request authorization for PR publication when its applicable local suite, regression, reviews and scans are complete. Mark remote CI NOT RUN while publication is pending. Authorization for the applicable actions allows publication and makes it possible to collect that evidence.

Before recommending merge, complete the existing level 3 evidence, including remote CI. Record the PR head, base and actual revision CI executed. Verify the integrated SHA before release. The same result can support QA and independent reviews when it covers their controls. The existing action-specific decisions apply at each stage.

### Integration preflight

Before freezing a release candidate, reconcile staged, unstaged and relevant untracked paths with the approved scope. Check whitespace in the tracked delta and approved new text files; check the staged delta again before commit. Identify protected historical artifacts and applicable Git attributes. Preserve approved bytes and reuse their evidence when unchanged. Classify whitespace findings before correction: do not normalize protected evidence to satisfy a formatting check. Resolve affected findings or record an applicable, explicitly approved, candidate-bound exception before proceeding.

Before recommending integration, identify applicable active CI workflows, events, filters, destination ref and expected tested revision. Record whether each required run is automatic or needs an authorized dispatch. Do not wait for an event that cannot trigger the workflow. Before dispatch, verify the ref still identifies the approved revision and check for an existing run with the required workflow, ref, revision and event. Reuse a valid result or follow an existing run; do not dispatch again when the outcome is uncertain. Apply the existing revision-binding and CI requirements above.

Before merge, inspect effective branch protection, applicable rulesets and server-required checks using authorized read access. Record observed CI results separately from server-enforced checks. If enforcement cannot be verified, record the specific unknown fact as evidence, mark the affected verification NOT RUN and escalate before merge. Absence of server-required checks does not waive applicable CI or human approval. Do not change protection or bypass a failed required check to enable integration.

Before any protected action, verify command prerequisites, identity, destination, candidate and authorization. Check native exit codes before interpreting machine-readable results; distinguish a successful empty result from a failed query. Reconcile actual repository or CI state before retrying an action with an uncertain outcome. Record the preflight in the existing gate report, link the CI evidence and authorization source, and reuse checks with unchanged material inputs.

## Incremental validation

Before a costly check, verify applicable tools and versions, dependencies, authorized access, isolated resources and deadlines. Allow for setup, execution, retries if applicable, collection and cleanup within the outer deadline. Verify credential availability without printing credentials. Investigate failures with a focused experiment before restarting a suite.

Record material inputs per check, including the artifact, validator, dependencies and environment where relevant. Rerun checks whose inputs changed and their consumers. Complete any remaining required final regression. Reuse a complete suite already covering the final candidate and required environment. Record external reproducibility requirements and verify their conditions before reusing evidence. Check a changed validator with a known positive and negative.

Keep conflicting intermittent results and their input and attempt history. An applicable failing control remains open until the cause is corrected or isolated with evidence and the affected check meets a justified stability criterion. A single green rerun does not erase the failure.

Use the gate report to identify structural checks, desk exercises and observed behavior. Executable checks of policy text verify structure. Desk exercises evaluate expected decisions on scenarios. Observed behavior requires execution of the behavior claimed.
