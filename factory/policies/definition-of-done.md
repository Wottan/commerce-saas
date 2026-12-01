# Definition of Done

Choose a level at the start and revisit it if impact grows.

| Level | Required evidence |
| --- | --- |
| 1 — Small change | Directly affected validation and focused regression checks |
| 2 — Functional story | Acceptance, unit, integration and applicable security checks, with E2E for affected critical flows |
| 3 — Release candidate | Full suite, regression, applicable scans, CI on the candidate, QA, security, reviewer and consolidated evidence |

Trace acceptance criteria to implementation and tests. Check builds and database migrations when affected. Document reproducible commands, scope and risks. Use the [quality-gates template](../templates/story/quality-gates.md) and the [security policy](security.md).

Run focused checks during edits. Before merge, bind evidence to the final SHA or the exact candidate diff with its base SHA and relevant inputs. Reuse evidence only when its inputs are unchanged. Record PASS, FAIL, NOT RUN or NOT APPLICABLE with justification. A skipped applicable control cannot count as passed. Get explicit human approval before commit, publication (including push), pull request, merge or deployment.
