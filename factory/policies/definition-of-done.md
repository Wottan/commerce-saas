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

## Incremental validation

Before a costly check, verify applicable tools and versions, dependencies, authorized access, isolated resources and deadlines. Allow for setup, execution, retries if applicable, collection and cleanup within the outer deadline. Verify credential availability without printing credentials. Investigate failures with a focused experiment before restarting a suite.

Record material inputs per check, including the artifact, validator, dependencies and environment where relevant. Rerun checks whose inputs changed and their consumers. Complete any remaining required final regression. Reuse a complete suite already covering the final candidate and required environment. Record external reproducibility requirements and verify their conditions before reusing evidence. Check a changed validator with a known positive and negative.

Keep conflicting intermittent results and their input and attempt history. An applicable failing control remains open until the cause is corrected or isolated with evidence and the affected check meets a justified stability criterion. A single green rerun does not erase the failure.

Use the gate report to identify structural checks, desk exercises and observed behavior. Executable checks of policy text verify structure. Desk exercises evaluate expected decisions on scenarios. Observed behavior requires execution of the behavior claimed.
