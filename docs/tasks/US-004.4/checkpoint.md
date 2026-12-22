# US-004.4 - Story checkpoint / P2 pilot

## Intake

- Product: Commerce SaaS.
- Date: 2026-12-21.
- Story: US-004.4 - Administrative offline designation.
- Workflow: enhance-product.
- Product profile: L1 (commercial MVP), confirmed by human decision on 2026-12-21.
- Operation impact: HIGH (persistent authorization state).
- Current change impact: HIGH (persistent authorization state, migration and POS consumers).
- Candidate maturity: local validation complete for the reviewed candidate; D07 independent GO (local only). Not a release candidate approved for publication.
- Phase: VALIDATION.
- Condition: LOCAL_VALIDATION_CLOSED / INTEGRATION_NOT_AUTHORIZED, effective only upon successful identity, scope and Gitleaks checks of this two-document record before local adoption.
- Functional Gate: APPROVED.
- Architecture Gate: APPROVED for US-004.4-P2-TECHNICAL-02 only.

## Approved functional reference

The shared functional definition is [US-004](../US-004.md).
Use its existing approved scope and acceptance criteria.
No new functional requirements are approved by this checkpoint.

In scope for future analysis:

- One eligible offline-designated terminal per branch.
- Grant and withdrawal by ADMIN.
- Eligible authorized terminal linked to an active cash register.
- Conflict, idempotency and concurrent designation behavior.
- Interaction with terminal revocation and previous authorization.
- Tenant and branch isolation, effective authorization and audit.

Primary acceptance references: CA-06, CA-07, CA-08, CA-09
(affected offline behavior) and CA-16.

Cross-cutting references to assess: CA-01, CA-02, CA-03,
CA-11, CA-12 and CA-13. Confirm other affected controls
during functional and technical analysis.

Out of scope: disconnected operation, checkout, sales,
payments, stock reconciliation, offline synchronization,
offline credential expiration and disconnected revocation.
No reopening of US-004.3.

## Baseline and dependencies

- Branch: feat/commerce-saas-us-004-4.
- Base SHA: f7e113afdd2e354c4c048b091b69870cbe44390a.
- Base tree: bc06c350895e36452594148eacc4088af7fb1a3c.
- Candidate: US-004.4-P2-VALIDATION-01 (uncommitted snapshot of the implemented and test-completed slice, including test-only corrections and coverage delta). Pre-record governance blobs: checkpoint ddb688996cdab6a14373ebb19c1f0f30ca5b8101; gates 9fad25827d345b9797477b92e40d4110a8626c38. Exact preserved material inputs below.
- Dependencies: US-002, US-003, US-004.1, US-004.2 and US-004.3.
- US-004.3 remains integrated and closed.
- Final local file inventory and blob identities are reported
  by the intake validation output; retain that evidence.

## Factory provenance

Factory v2.2.0 plus P1, selective development snapshot.
Source commit: 3d01f9a54c672fdb877bf3cf27ddddd25d0e2cf4.
Source tree: f05eb5a7f5606899343156cde2d7c0f555567d69.
This is not a new tagged release.

| Adopted path | Git blob |
| --- | --- |
| factory/policies/definition-of-done.md | 99b2e96e95c2d87805a6a0a19c6c934dc3c6b67b |
| factory/templates/story/quality-gates.md | ff1a3821d45ec04658cb9109f51b8d80b30bb428 |

Prior provenance: [P0 adoption](../../maintenance/factory-v2.2.md).
Preserve product-specific instructions and historical evidence.

## Evidence and progress

- Gate report: [quality-gates.md](quality-gates.md).
- TECHNICAL-02 design approved; implementation separately authorized within its scope on 2026-12-21.
- Local differential validation D01..D06 observed in the human PowerShell transcripts; see evidence and limits in the gate report. 155 successful test results accumulated, of which 31 repeated frontend results replace the evidence from the wrong runtime (not additional coverage).
- Four documented incidents and their recoveries are recorded in the existing gate ledger; active diagnostic time was not measured. No open incident is inferred resolved merely from a test result.
- US-004.3 risk acceptance was not extended implicitly. New explicit human decision US-004.4-P2-SECURITY-01 is recorded below. Independent D07 completed on 2026-12-22: GO for the local candidate only; Security Gate qualified by the explicit local treatment. No integration or production security approval.
- Reuse historical evidence only for unchanged material inputs
  and within the original validity and authorization scope.

## Authorization

| Story | Authorized action | Scope and permitted resources | Artifact, candidate or destination | Human decision and source reference | Limits and closing condition | Validity and invalidation reason |
| --- | --- | --- | --- | --- | --- | --- |
| US-004.4 | Local P2 intake preparation and selective P1 adoption | Two Factory documents and this checkpoint and gate report | Commerce SaaS local story branch | User message dated 2026-12-21 beginning "Autorizo iniciar P2 en Commerce SaaS utilizando US-004.4 como piloto instrumentado" | No functional implementation, US-004.3 changes, commit, push, PR, merge, release or deployment | Valid only for this documented local preparation |
| US-004.4 | Differential functional analysis | Existing checkpoint and quality gates only | US-004.4 local story branch | User message dated 2026-12-21 beginning "Autorizo realizar el analisis funcional diferencial de US-004.4" (quoted here without accents) | No scope expansion, technical design, implementation, commit, push, PR, merge or deployment | Valid only for the documented analysis |
| US-004.4 | Functional Gate approval and recording | FD-01=A, FD-02=A, FD-03=A, profile L1 and existing differential scope | US-004.4-P2-FUNCTIONAL-01 | User message dated 2026-12-21 beginning "Confirmo FD-01=A, FD-02=A, FD-03=A" | No technical design, implementation, commit, push, PR, merge or deployment authorized | Valid for the approved functional scope only |
| US-004.4 | Differential technical design | Read baseline; create two architecture documents; update existing checkpoint and gates only | US-004.4-P2-TECHNICAL-01 | User message dated 2026-12-21 beginning "Autorizo iniciar el diseño técnico diferencial de US-004.4" | No scope expansion, implementation, executable migrations, changes to US-004.3, commit, push, PR, merge or deployment | Valid only for the documented design and its review |
| US-004.4 | Architecture Gate approval and recording | Technical design and contract exact blobs; checkpoint and quality gates only | US-004.4-P2-TECHNICAL-02; architecture 684944efcbc69904446c03b71a740afd2386ba2d; OpenAPI 7c0a6a71ec1f16547682ffc1002a8ef68f9d159e | User message dated 2026-12-21 beginning "Apruebo el Architecture Gate de US-004.4" | No functional implementation, executable migration, commit, push, PR, merge or deployment | Valid for these exact design inputs; material change requires differential reassessment |
| US-004.4 | Local functional implementation, D01..D06 isolated validation and D07 local review preparation | V9; affected POS backend/frontend and tests; checkpoint and quality gates | TECHNICAL-02 exact approved blobs; feat/commerce-saas-us-004-4 | User message dated 2026-12-21 beginning "Autorizo la implementación funcional local de US-004.4" | No US-004.3 or V1–V8 edits, dependencies/mechanisms, CI workflow changes, real data migrations, commit, push, PR, merge, release or deployment | Valid for the approved technical scope and local test resources only |
| US-004.4 | Record local residual-risk treatment and prepare differential D07 | Only checkpoint and quality-gates; 42 identified historical finding entries; accepted Trivy DB-date and D05 runner-runtime traceability limitations, not complete evidence | US-004.4-P2-SECURITY-01, exact local US-004.4-P2-VALIDATION-01 material inputs | Ivan Suchan, 2026-12-21, user message beginning "Apruebo el tratamiento de riesgos residuales US-004.4-P2-SECURITY-01"; explicit approval of the 42 entries, local compensating controls and expiration | Local only; no functional edits, new full regressions, commit, push, PR, merge, releases or deployment; D07 preparation, not independent verdict | Expires 2027-01-18; reassess at change in dependencies, image, exposure, new risk evidence or expiration; no production authorization |
| US-004.4 | Independent D07 and read-only integration preflight | Fresh non-producing reviewer, exact local candidate, existing D01..D06 evidence, read-only GitHub queries | US-004.4-P2-VALIDATION-01; eleven material blobs and two reviewed record blobs below | Ivan Suchan, 2026-12-22, message beginning "Autorizo ejecutar la revisión diferencial independiente D07 de US-004.4" | No file changes, new regression, commit, push, PR, merge, release or deployment | Review completed; only original reviewed inputs and local residual treatment apply |
| US-004.4 | Record D07 GO, four LOW observations, preflight and local validation closure | Only checkpoint and quality-gates; differential document identity, whitespace and secret detection before adoption | Exact reviewed checkpoint and gate blobs below; same eleven material inputs | Ivan Suchan, 2026-12-22, message beginning "Autorizo registrar el dictamen independiente GO de D07" | Residual risks local only; no functional changes, new regression, commit, push, PR, merge, release or deployment | Valid for adoption of this record after verification; material changes or new risk evidence require reassessment |

## Differential functional analysis

Intake preparation evidence reviewed:
P2 INTAKE PREPARATION: PASS, 2026-12-21.
The two adopted Factory blobs and both intake document blobs
were independently reconciled. No product tests were repeated.

### Source precedence and scope

The approved shared definition, [US-004](../US-004.md),
controls the scope.

The historical US-004.3 design extension note mentions
offline permission duration, server signing-key rotation
and disconnected revocation under US-004.4.
Those items exceed the approved administrative scope.
Preserve the historical document; defer those items to
separately authorized later stories.

### Existing functional rules

- Zero or one offline designation per branch.
- ADMIN grants and directly withdraws a designation.
- The terminal must be authorized and linked to an active
  register in its own tenant and branch.
- A different existing designation causes conflict.
- Equivalent grant retries do not create duplicate changes.
- Withdrawal preserves online authorization.
- Revocation removes online authorization and the offline
  designation together, including authorized branch-manager
  revocation.
- Replacing a designation requires removing or revoking
  the previous one first.
- Concurrent actions preserve the approved invariants.
- Effective changes and administrative audit commit together.
- No disconnected operations or offline sales are introduced.

### Acceptance traceability

| Existing criteria | Differential application |
| --- | --- |
| CA-06, CA-07 | Unique designation, conflict, idempotency and concurrent grants |
| CA-08, CA-09 | Revocation, reassignment and affected grant/revocation concurrency |
| CA-16 | Withdrawal preserves online authorization |
| CA-01, CA-02, CA-03 | Effective permission and tenant/branch isolation |
| CA-11, CA-12 | Authority loss and transactional audit |
| CA-13 | Existing compatibility guarantees |
| CA-04, CA-05, CA-14, CA-17 | Preserve online and register invariants; assess affected consumers |

Other approved criteria remain in the original definition.
Assess material-input impact before deciding regression
execution or evidence reuse. No criterion is declared passed
for a future implementation.

### Approved functional clarifications

| ID | Question | Recommended interpretation | Decision |
| --- | --- | --- | --- |
| FD-01 | Does designation require a new connected possession CHECK? | A: administrative designation based on current server-side authorized state and active linked register; no new possession CHECK | APPROVED A |
| FD-02 | What happens when withdrawal is retried? | A: equivalent withdrawal without a current designation is a no-op; reject conflict if another terminal is currently designated | APPROVED A |
| FD-03 | Does credential rotation remove the designation? | A: preserve administrative designation for the same eligible logical terminal; revocation and new enrolment never inherit it | APPROVED A |

FD-01=A, FD-02=A and FD-03=A are approved functional clarifications within US-004.4.
The functional decisions did not select an endpoint, data model or migration. Technical proposals and compatibility analysis are recorded separately below.

Product profile L1 is confirmed by the human decision.
Operation impact remains HIGH because authorization state
is persistent. The approved functional scope is unchanged; the implementation is now HIGH impact.

No additional functional scope has been approved.

## Differential technical design

- [Architecture and migration strategy](../../architecture/us-004-4.md), Git blob 684944efcbc69904446c03b71a740afd2386ba2d.
- [OpenAPI 0.3.0](../../architecture/openapi-us-004-4.yaml), Git blob 7c0a6a71ec1f16547682ffc1002a8ef68f9d159e.
- Prior Functional Gate document blobs: checkpoint 3eb6e3971aa3a2b76e16a8909c451cd6e4835430; quality gates 9e575ba352e3355696c4f572297433bef18a360a.
- TD-01: single boolean on existing POS terminal, local CHECK and unique partial scope index.
- TD-02: extend existing PATCH action union, session/CSRF and target revision ETag.
- TD-03: existing POS and tenant mutexes and authority/session guards; no extra installation lock.
- TD-04: extend current append-only audit with before/after designation and two actions.
- TD-05: documentary V9 upgrade and compatibility plan; previous frontend cannot be assumed fully compatible with new audit actions.
- TD-06: trace affected controls and preserve reusable evidence; no product tests run for the design.
- Technical decisions TD-01..TD-06 approved at the human Architecture Gate for the exact architecture and OpenAPI blobs above; no functional scope expansion or implementation authorization.
- TECHNICAL-01 was copied locally with all six expected blobs and empty staging; independent review rejected the architecture blob 36eb6056324f21f8835c18c970a7831e8644c986 (B1/B2 HIGH, R1 MED, R2 LOW). See quality gates.
- TECHNICAL-02 limits the remediation to documentation: constant defaults instead of audit backfill DML; exact SQL offline keys; revoked-target withdrawal and ISSUE precedence; explicit CA-18/19. OpenAPI blob unchanged. Original design authorization still applies.

- TECHNICAL-02 local scope and identity PASS (six expected blobs, empty staging; user PowerShell evidence 2026-12-21). Independent delta review PASS; local Swagger Parser 2.1.27 offline PASS, controls positive and negative PASS, 6 paths, 8 operations, zero diagnostics, same contract blob before and after. No product test executed. See TD-03, TD-04, QG-10 and TD-05 in quality gates.

## Differential implementation candidate

- V9 adds columns, exclusivity and guards without historical DML; replaces
  the five existing functions, retaining their signatures/roles.
- PosService adds ADMIN-only proofless PREPARE/APPLY with exact shape and ETag.
- PosTerminals presents administrative designation and refresh on conflict/stale.
- PosProtocolIT and TenantIsolationIT add focused transition, audit, role,
  input, concurrency and V8-to-V9 fixture assertions; existing V8 fixture
  verification is retained. PosTerminals.test.tsx and pos-terminals.spec.ts
  exercise role-dependent UI and real-browser mutation.
- Initial preparation did not execute product tests; subsequent local runs in the human environment are evidenced in the gate report. Test-only fixture ordering correction and eight focal coverage assertions did not modify V9 or PosService.
- Independent D07 review concluded GO for local validation, with no new HIGH or MEDIUM finding in the reviewed delta and four non-blocking LOW observations; see gate report. Architecture and parser evidence applies only to the exact unchanged design blobs.

## Candidate identity for D07

Local branch and base tree are unchanged. At the security preflight the
working tree had eight modified tracked paths and five untracked paths,
empty staging (no commit). The two governance files are the only paths
authorized for this record update. These eleven material blobs must remain
identical:

| Path | Git blob |
| --- | --- |
| factory/policies/definition-of-done.md | 99b2e96e95c2d87805a6a0a19c6c934dc3c6b67b |
| factory/templates/story/quality-gates.md | ff1a3821d45ec04658cb9109f51b8d80b30bb428 |
| docs/architecture/us-004-4.md | 684944efcbc69904446c03b71a740afd2386ba2d |
| docs/architecture/openapi-us-004-4.yaml | 7c0a6a71ec1f16547682ffc1002a8ef68f9d159e |
| backend/src/main/java/com/commercesaas/pos/PosService.java | 15e694cbf59d08d6f5288eaeb2b00927d86c9d50 |
| backend/src/main/resources/db/migration/V9__pos_offline_designation.sql | 43ca765376ec8487c07c9904156b6e59c28e7ba3 |
| backend/src/test/java/com/commercesaas/pos/PosProtocolIT.java | 8e681bb4375175848771623cd5a4dbee9f2913f7 |
| backend/src/test/java/com/commercesaas/tenancy/TenantIsolationIT.java | c605716e9cae31ca2c852fb13421a8a0ee302488 |
| frontend/e2e/pos-terminals.spec.ts | 88cd277ccd29d08017082d5e526d111a3beb84ec |
| frontend/src/PosTerminals.test.tsx | 4aa90fa259a605b35abe04c18834d141f7a935eb |
| frontend/src/PosTerminals.tsx | f8b4b57e3dc44e805a9aee11510dd2007556cefe |

- Exact runtime JAR V9 SHA-256: 34F41587358471925426793D0B4E04117D60696FF85A35CBD38E1F5177B74721.
- Isolated rebuilt baseline V8 JAR SHA-256: EBF582E6748527AD1C90D3DE266A815ED583CD1FCB23950113EA333210C88673.
- Source inventory/identity locally observed in P2-SEC-01; documentation-only update requires verifying actual bytes and scope on adoption. See evidence IDs in quality gates.

## Security decision — US-004.4-P2-SECURITY-01

Local human treatment APPROVED on 2026-12-21, owner Ivan Suchan,
expiration 2027-01-18 (no extension of prior expiry); see authorization.
All 42 historical finding entries are identified by the original
US-004.3 individual inventory and exact reports in the gate report.
Accept residual risk only for the local candidate and synthetic,
isolated test resources under the documented compensating controls.
The three CRITICAL and 36 HIGH entries are not fixes, and their severity
is not downgraded. Three MODERATE entries remain recorded.

Human accepted the missing historical Trivy database update date and
D05 original runner Node version as explicit incomplete evidence, not as
complete provenance or new validation. No inference of no exploitability,
no claim of a new scan, no production or integration authorization.
Reassess at new evidence, material change, changed exposure or expiry.
See QG-05..QG-07 and the Security treatment section of quality gates.

## Local validation closure — 2026-12-22

The independent reviewer d07_independent_reviewer did not participate in
artifact production. The reviewed scope is the eleven material blobs above
and these locally adopted governance versions:

| Reviewed path | Git blob |
| --- | --- |
| docs/tasks/US-004.4/checkpoint.md | 669c81b689f4daa2021ae1739764f5dcd0e5a724 |
| docs/tasks/US-004.4/quality-gates.md | 067301224ddc60a8fb3b17da0d27d9fbed60ef81 |

D07 GO LOCAL; D01..D06 evidence reused; zero regression executions in
D07. Four LOW observations recorded once in quality-gates. No functional
change required for local closure. Security acceptance stays local only,
expires 2027-01-18. Review of consolidated evidence and transcripts does
not constitute fresh execution or direct inspection of every Windows log.
P1 preflight confirms scope, source identities, visible remote baseline,
workflow and triggers; administrative protection details are NOT RUN
(403) and effective branch rule query unavailable (400); escalate before
merge. No candidate CI. The earlier main CI covers P0 only.

## Next concrete action

Adopt only this checkpoint and quality-gates record after checking the
prior two blobs and the eleven preserved material blobs; verify the
same branch, HEAD, tree, 13-path inventory and empty staging. Scan only
these two newly changed governance documents with the verified local
Gitleaks tool; existing candidate/history/log scans remain valid for
unchanged inputs.

Keep the successful adoption transcript, exact new document blobs and
redacted Gitleaks report outside the repository with existing validation
logs. This record is effective only after that adoption PASS; the
document scan has not been executed in the preparation workspace.

Request a separate decision before any protected action. Before
publication or integration, resolve the applicable current preflight and
risk-treatment scope for that action; recheck ref and candidate identity.
Escalate unverified effective protection before merge, and obtain actual
candidate PR and integrated main CI under the appropriate authorization.
Remote CI of US-004.4 is NOT RUN; historical CI does not approve this
slice. No commit, remote writing, publication, release or deployment
authorized. P2 local pilot validation closed after adoption; overall
retrospective and any integration remain separate.
