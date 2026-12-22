# US-004.4 - Quality gates / P2 pilot

- Checkpoint: [checkpoint.md](checkpoint.md).
- Date: 2026-12-21; D07 record dated 2026-12-22.
- Candidate: US-004.4-P2-VALIDATION-01 (uncommitted local snapshot; eleven material blobs in checkpoint).
- Recommendation: GO for LOCAL_VALIDATION_CLOSED on the exact D07-reviewed candidate, effective only after successful local adoption of this two-document record. D01..D06 reused; D07 independent PASS; residual-risk treatment local only, with accepted traceability limits. Publication/integration not authorized; Security Gate qualified, not unconditional PASS.

## Reusable baseline evidence

| Evidence ID | Source | Scope |
| --- | --- | --- |
| BASE-01 | https://github.com/Wottan/commerce-saas/pull/7 | US-004.3 integrated |
| BASE-02 | https://github.com/Wottan/commerce-saas/actions/runs/50563972691 | US-004.3 main CI |
| BASE-03 | https://github.com/Wottan/commerce-saas/actions/runs/50831916426 | P0 product baseline CI |
| FACTORY-01 | https://github.com/Wottan/software-factory-codex/actions/runs/50838911186 | P1 Factory source CI |

These results attest their original candidates only.
Evaluate reuse per control and material inputs; do not
treat historical CI as validation of future US-004.4 code.

## Controls

| Control ID and check | Status | Evidence | Applicability, material inputs and reuse or invalidation reason |
| --- | --- | --- | --- |
| INT-01 Factory provenance and adopted blobs | PASS | Local intake script verified both original and adopted blob identities before this report was written | Observed structural provenance only |
| INT-02 Final intake scope and document integrity | PASS | P2 INTAKE PREPARATION: PASS, 2026-12-21; checkpoint blob 217dd30271df865b43345d3d52d4cda434a881d7 and gate blob 4ed4549b13e20cfdb85aae79e3c9995258a844c2 independently verified | Historical intake candidate only |
| FA-01 Functional traceability desk review | PASS | Approved US-004 criteria reconciled with US-004.3 documentation | Documentary review only |
| FA-02 Functional Gate | PASS | Human approval recorded in checkpoint authorization table | Functional scope and clarifications approved; not an implementation or acceptance-test result |
| TD-01 Differential architecture desk review | PASS | Baseline code and V8 reviewed; source blobs and proposal TD-01..TD-06 in architecture document | Principal documentary review only, not independent review or observed behavior |
| TD-02 OpenAPI structure and differential desk review | PASS | Strict YAML duplicate-key check, internal reference resolution, same routes/methods/parameters/responses/operator schema in proposed OpenAPI 0.3.0; baseline 203823cd6d86cf771910e3df72d9dc2f7afe4b23 | Structural check in preparation workspace; prescribed parser executed separately in QG-10 |
| TD-03 Local documentary scope and identity | PASS | TECHNICAL-01 adoption PASS; TECHNICAL-02 LOCAL PASS (user PowerShell transcript 2026-12-21): six expected blobs, approved local inventory and empty staging. Architecture 684944efcbc69904446c03b71a740afd2386ba2d; OpenAPI 7c0a6a71ec1f16547682ffc1002a8ef68f9d159e; checkpoint e296409d8ff7e49afa69b6ac70ae02c1d609b520 and quality gates fe2af66e9eecc778abe9ffed9f19e8796e5f7554 before recording this evidence | Historical verified identities; the two governance documents are updated only to record validation and human approval; preserve P1, design and historical bytes |
| TD-04 Independent architecture/security review | PASS | TECHNICAL-01 independent desk review NO-GO (B1/B2 HIGH, R1 MED, R2 LOW); verified previous four blobs, exact baseline/tree and eleven sources. TECHNICAL-02 independent delta review PASS, B1/B2/R1/R2 closed in design. Reviewed blobs: architecture 684944efcbc69904446c03b71a740afd2386ba2d, OpenAPI 7c0a6a71ec1f16547682ffc1002a8ef68f9d159e, checkpoint e296409d8ff7e49afa69b6ac70ae02c1d609b520, gate record before recording result 0445568e12df94fb8fb7ab2c957333f35e40751e | Scope: design only; original FAIL preserved. Gate record updated only to record verdict. No runtime tests, SQL execution, implementation approval or risk waiver |
| TD-05 Architecture Gate | PASS | Explicit human approval 2026-12-21 of TECHNICAL-02, conditioned on architecture 684944efcbc69904446c03b71a740afd2386ba2d and OpenAPI 7c0a6a71ec1f16547682ffc1002a8ef68f9d159e; authorization table in checkpoint | Documentary design decision only; no implementation, executable migrations, integration or deployment authorized |
| QG-01 Acceptance and regression | PASS (local functional evidence) | P2-BE-01..03, P2-D05, P2-FE-02; D01..D06 below | D05 runner traceability limitation accepted; D07 independent review completed; CA-08 coverage distributed across tests |
| QG-02 Unit, integration and end-to-end tests | PASS (local, scoped) | P2-BE-01..03; P2-FE-02; P2-D05 | 124 successful result positions before runtime correction; 31 replacements at required Node/npm. Original setup FAIL preserved. No CI verdict |
| QG-03 Integration preflight (identity/scope/CI triggers) | PASS (reviewed local candidate and visible remote state) | P2-SEC-01, P2-SEC-05 and P2-D07-PREFLIGHT below | Exact base, 13 paths, protected inputs, whitespace and workflow verified; final adoption rechecks identity and whitespace; not permission to publish or merge |
| QG-03 Integration preflight (effective enforcement) | NOT RUN (administrative details) | Main branch metadata and rulesets visible; protection endpoint HTTP 403, effective rule endpoint unavailable (400) | Visible protected=false and empty required-check lists/rulesets are not proof of complete enforcement. Escalate before merge; never waive CI or human approval |
| QG-04 Build and CI | PASS (local build); CI NOT RUN | P2-BE-01..03, P2-FE-02, V8/V9 JAR identities; BASE-03 historical only | No PR or main CI for this candidate; not authorized |
| QG-05 Java dependency scan | PASS (reused coverage; residual treatment approved local only) | P2-SEC-01, P2-SEC-03, P2-SEC-04; historical OSV 2.0.2 report (five entries) | Same POM/wrapper; 102 of 102 resolved components including 41 test scoped SHA-256 match; 55 packaged runtime libraries match; no independent CycloneDX graph-topology reconstruction, no new OSV scan |
| QG-06 npm dependency audit | PASS (reused) | P2-SEC-01, P2-SEC-03: historical zero vulnerabilities, exact lockfile, npm 11.19.0 and Node 24.21.0 proved by historical npm audit debug log | No new registry disclosure or audit; repeated frontend execution uses required versions |
| QG-07 Image scan by digest | NOT RUN (new scan); historical findings equivalence PASS; incomplete scan provenance accepted | P2-SEC-02, P2-SEC-04; 37 HIGH/CRITICAL entries exactly match, linux/amd64, exact two digests | Historical Trivy v0.70.0 reports preserved, scan time known, DB update date unknown. Explicit local human exception recorded; not full provenance PASS, not a new scan |
| QG-08 Secret detection (reviewed candidate) | PASS | P2-SEC-02, P2-SEC-04, P2-SEC-05: Gitleaks 8.24.2, 0 findings for candidate/history/logs and adopted security-record documents; earlier document FAIL preserved | Only the present two-document delta needs a scan before adoption; unchanged inputs reused |
| QG-08 Secret detection (D07 closure record) | NOT RUN in preparation workspace; mandatory adoption check | Scan only this exact two-document package using the verified tool and unmodified rules; bind outcome to both new blobs in external adoption transcript | Do not adopt if nonzero exit, report missing or findings present; record becomes effective only with external PASS; no assertion of fresh scan before it runs |
| QG-09 GitHub Actions validation | PASS (syntax, unchanged workflow) | P2-SEC-02: Actionlint 1.7.7 exit 0; preserved workflow blob 92df7c9c8a05dc6ecc442c2ad17e5ee94b343adc | Read permissions, action pins and triggers in unchanged workflow; current visible state verified separately in P2-D07-PREFLIGHT, not established by lint |
| QG-10 OpenAPI validation | PASS | User local PowerShell transcript 2026-12-21; Swagger Parser 2.1.27 (v3 jar SHA-256 536E6CCDBC2470D5FFA458913A64FBB9C28210CC8430D18DC257FAB2BB2A9A39), Maven Dependency Plugin 3.8.1 offline resolution BUILD SUCCESS; positive and negative controls PASS; OpenAPI 3.0.3 / contract 0.3.0, 6 paths / 8 operations, 0 diagnostics, same blob 7c0a6a71ec1f16547682ffc1002a8ef68f9d159e before and after; exit 0 | Exact reviewed contract only; no product tests, no acceptance behavior asserted; SLF4J NOP logging notice was non-blocking |
| QG-11 Authentication, authorization and session review | PASS (operational checks and independent code review) | TD-03/04 design, P2-BE-01..03, P2-FE-02, D02, P2-D07 | Effective role/session/tenant loss and CSRF/OIDC exercised; D07 reviewed Java/SQL authorization, input and lock order |
| QG-12 Negative OIDC tests | PASS | P2-BE-01: OidcTokenValidationTest 5 PASS (positive and signature, issuer, audience, nonce negative cases) | Existing unchanged cases actually executed; no repetition |
| QG-13 Database migrations and privileges | PASS (local behavior) | P2-BE-01..03 and P2-D05; V9 fresh, V8 upgrade, induced failures rolled back, preserved projection and owner/ACL/RLS, previous binary compatibility | D05 runner version not independently confirmed; accepted traceability limitation; no real data migrations |
| QG-14 Sensitive data in logs and artifacts | PASS (representative evidence) | P2-SEC-02/04 Gitleaks 0; prior bounded JWT/Bearer/cookie/private key/token pattern inspection without matching values; audit checks D04 | Bounded scan, not exhaustive guarantee; prior governance recovery PASS (P2-SEC-05); this closure record subject to QG-08 adoption scan |
| QG-15 Independent review | PASS (GO local) | P2-D07, independent reviewer and findings below | Prior design review distinct; reviewed exact candidate; no new HIGH/MEDIUM finding in reviewed delta; four LOW non-blocking observations |

Use existing Definition of Done, security policy and integration preflight. Unknown enforcement is not PASS. This report does not grant exceptions: the explicit local human treatment is recorded in checkpoint. Incomplete controls stay qualified; independent review completed for local scope.

## Implementation differential validation

| Group | State | Prepared evidence / remaining verification |
| --- | --- | --- |
| D01 | PASS (local) | P2-BE-01..03; eligibility, exclusivity, no-op/conflicts, ETag, same-target and withdrawal concurrency |
| D02 | PASS (local) | P2-BE-01..03, P2-FE-02; ADMIN/manager/operator/foreign scope, session/authority loss, malformed/expired input, CSRF, challenge non-consumption |
| D03 | PASS (local) | P2-BE-01..03; revoke/rotation/relink ordering, ISSUE and direct APPLY guards, old tag invalidation, prior online behavior |
| D04 | PASS (local, representative checks) | P2-BE-01..03; audit before/after and rollback, P2-SEC-02/04 Gitleaks scoped log/artifact PASS; local residual risk accepted; independent review completed with qualified local Security Gate |
| D05 | PASS (bin/schema behavior; runner traceability limited) | P2-BE-01..03, P2-D05, P2-FE-02; clean V9, seeded V8 upgrades, failure/retry/privileges/RLS, exact rebuilt previous binary three browser phases. Node version of original D05 runner not evidenced; limitation accepted, no pinned D05 claim |
| D06 | PASS (pinned runtime) | P2-FE-02 23 Vitest + 1 bootstrap + 7 OIDC/POS browser, with Node 24.21.0 npm 11.19.0; original P2-FE-01 passed under wrong runtime and is superseded for pin-dependent gate |
| D07 | PASS (independent GO local) | P2-D07 and P2-D07-PREFLIGHT; exact reviewed candidate; four LOW observations, no new HIGH/MEDIUM findings; effective enforcement incomplete; no new tests, RC or integration |

## Local validation evidence

Root: C:/Users/Ivan/dev/validation-logs/commerce-saas/US-004.4/20261221-184631.
All observed product runtime results come from user-provided PowerShell
transcripts on 2026-12-21; document scan recovery on 2026-12-22. No
product tests run in the preparation or D07 review workspace.

| Evidence ID | Relative source(s) | Actual result / bounds |
| --- | --- | --- |
| P2-BE-01 | validation.log | 35 unit, 1 FlywayStartupIT, 3 IdentityPersistenceIT, 9 PosProtocolIT PASS. TenantIsolationIT setup FAIL preserved: V8 fixture inserted after original snapshot. Not full original suite PASS |
| P2-BE-02 | fixture-recovery-20261221-185250/tenant-isolation.log | Test-only fixture ordering correction, 34 TenantIsolationIT PASS; induced V8 and V9 migration failures rolled back then retry PASS; no V1..V8 or functional source edits |
| P2-FE-01 | frontend-validation.log | 23 Vitest + 1 bootstrap + 7 auth/POS browser PASS behavior. Build/Vitest npm debug records: Node 22.23.5, npm 10.9.9; pin-dependent evidence superseded by P2-FE-02 |
| P2-D05 | d05-20261221-190805/d05.log and saved JAR/XML | Three prepare/guards/revoke browser results PASS, prior V8 binary operates on V9 schema. Prepare/guards same digest e005ccf64b18cd43d84b9ba4f6652f7b4be1baf3d909f5e665ff4dc234193115; revoke bddef821675cdedf5ec31dbaf84817e4363854de8ed886293b63c0801b311cae. Expected future-migration warning. Original runner Node version unknown, accepted incomplete traceability; exact JAR hashes in checkpoint |
| P2-BE-03 | coverage-delta-20261221-191728/coverage-delta.log and saved reports/sources | 5 new PosProtocolIT + 3 new TenantIsolationIT focal methods PASS, 59.249s Maven; no previous test methods repeated. Setup work required. Test-only delta, unchanged functional sources |
| P2-SEC-01 | security-preflight-20261221-192452/security-preflight.log | 13-path exact imported candidate, empty staging, baseline/tree, whitespace PASS; POM, wrapper, package.json/lock, Compose, env example, workflow, security policy preserved vs US-004.3; 55 nested runtime JARs match names and SHA-256 |
| P2-SEC-02 | security-recovery-20261221-192834/security-recovery.log; security-local-20261221-193221/security-local.log and reports | Exact historical SBOM and current image reports recovered; Gitleaks candidate/history/original validation log scopes each exit 0, 0 findings; report SHA-256 37517E5F3DC66819F61F5A7BB8ACE1921282415F10551D2DEFA5C3EB0985B570; Actionlint exit 0 |
| P2-SEC-03 | security-equivalence-20261221-193740/security-equivalence.log (FAIL); java-equivalence-20261221-194211/java-equivalence.log and dependencies.txt | CycloneDX 2.9.1 makeBom rejects offline mode, Maven 0.692s, no new SBOM. Recovered Maven dependency:list 3.8.1 offline 4.297s: 102 components, all SHA-256 equal, 59 compile/41 test/2 runtime, no differences/missing/additional; exact historical npm audit pinned version and exit 0. No new vulnerability scans |
| P2-FE-02 | frontend-pinned-runtime-20261221-194231/frontend-pinned-runtime.log and XML | Build PASS, 23 Vitest, 1 bootstrap, 7 real-browser OIDC/POS PASS at Node 24.21.0 npm 11.19.0; exact V9 JAR reused, no backend tests rerun or dependencies installed; previous XML preserved. XML SHA-256: A68F153B616102F89122D3D6BFD1266AC96400BDD9B154C09758B7FA781D04EE (vitest.xml); EA06433F23E071EB3F9FEC461B4A2050E7A2747157AC43D529F67EC576A054BA (playwright.xml); 35CF28704325F1E458BE041FA74812EDBBDA49370EB50F0B00D92AA3E44976E8 (e2e-auth.xml) |
| P2-SEC-04 | security-final-20261221-200230/security-final.log, gitleaks-new-evidence.json | Exact historical finding triples 37/37 match, OSV aliases confirmed, images linux/amd64; no historical DB date recovered. Six new log/XML files Gitleaks exit 0, 0 findings, report SHA-256 37517E5F3DC66819F61F5A7BB8ACE1921282415F10551D2DEFA5C3EB0985B570. No additional vulnerability scans or product tests repeated in this consolidation |
| P2-SEC-05 | security-record-20261222-101939/gitleaks-document-delta.json; security-record-recovery-20261222-102946/security-record-recovery.log and gitleaks-corrected-document.json | Original two-document scan had one finding on quality-gates line 80; reviewed content was historical XML digests, not a credential. Old report preserved. Only hash labels reformatted, no changed digest or scanner rule. Corrected quality-gates scan exit 0, zero findings, same empty-report SHA-256 as P2-SEC-02. Checkpoint unchanged from initial scan. SECURITY RECORD LOCAL: PASS; exact 13 blobs and empty staging; reviewed document identities in D07 and checkpoint. |
| P2-D07 | Independent d07_independent_reviewer verdict in project conversation, 2026-12-22 | Read-only review completed, GO local; exact reviewed blobs, code references and four observations below. No tests or file edits by reviewer. |
| P2-D07-PREFLIGHT | Read-only GitHub connector queries and local artifact reconciliation, 2026-12-22 | Exact base/tree and workflow, visible branch and PR state, scope and protected artifacts verified, administrative enforcement incomplete; details below. |

## Security treatment — US-004.4-P2-SECURITY-01

Reference the individual historical inventory (not a new duplicate register):
[US-004.3 security-closure.md at 0ecef89](https://github.com/Wottan/commerce-saas/blob/0ecef89f2de95a7d3f5fc5efa9af970465ad4ad1/docs/tasks/US-004.3/security-closure.md),
Git blob d38f1f1683d432758f66fae1eefb47d090bf98b7.
Historical root: C:/Users/Ivan/dev/validation-logs/commerce-saas/US-004.3.
Do not alter the historical record. Explicit new human decision for the
42 entries in this local candidate, owner Ivan Suchan, 2026-12-21,
expires 2027-01-18; see checkpoint authorization.
No expansion of historical expiry; no production or integration decision.

| Report/material input | Verified identity and actual finding coverage |
| --- | --- |
| commerce-saas-20261219-171233.cdx.json | SHA-256 E80C22DBFC28D5E6486B1BFD0AB4301C351327A17DE77FFC17F3DDBDA008AA20; 102 components (P2-SEC-03 exact current component identities, not graph topology recreation) |
| osv-20261219-171233.json | SHA-256 8E34FDE413282917273B1A1CF3B6CC192331C66872D81CBEBAADB42E62D912C8; 5 entries, exact aliases confirmed below |
| npm-audit-20261219-183549.json | SHA-256 CC3A0ED195684EDEEDF271FD7380343988D863C4879FD218C0996F5B4A4FBDA4; 0, historical pinned audit; unchanged package-lock blob 2ffd25e8e3402192065dae01d56442f68457f971 |
| candidate-postgres-20261219-174406.json | SHA-256 8E486364A930196B35D8277BA4D5DF6869A163969B81C873F148E9463151D349; postgres:16.16-alpine digest sha256:e7642ac3e515e24afb33f63eb6a21f3326e4c0ae6110129f5ef206ee48502c93; linux/amd64; report 2026-12-19 17:44:14 -03:00; 33 HIGH + 1 CRITICAL |
| candidate-keycloak-20261219-174406.json | SHA-256 154EEA9231C989156488C20537CD7AE89A93D988640EBCC47423A81C457E6662; quay.io/keycloak/keycloak:26.8.3 digest sha256:d4b6ba7b426d96b94d4b47d631d6eaa435c86a4857785491522aec92c51bc222; linux/amd64; report 2026-12-19 17:44:36 -03:00; 3 HIGH |

| Entries (source: exact reports / individual historical inventory) | Treatment authorized for local scope only |
| --- | --- |
| commons-compress 1.24.0, CVE-2024-26308 / GHSA-4265-ccf5-phj5; CVE-2024-25710 / GHSA-4g9r-vxhx-9pgx (2 MODERATE) | Test scope, absent from runtime JAR per historical inventory and current resolved/runtime identity; maintenance pending |
| spring-web 6.2.19, CVE-2026-59281 / GHSA-549f-4rpc-3rw9 (1 MODERATE) | Local residual acceptance; exploit conditions not established, no assertion of non-applicability |
| spring-webmvc 6.2.19, CVE-2026-47890 / GHSA-j9f9-w8pj-32f8; CVE-2026-47884 / GHSA-pc63-qcmh-9cmg (2 CRITICAL) | Explicit local exception; unchanged dependencies and existing routes, extended POS behavior; no claim of exploit impossibility or fix |
| PostgreSQL BusyBox/busybox-binsh/ssl_client CVE-2026-124747 (3 HIGH entries) | Temporary local exception conditioned on no operational FTP use |
| PostgreSQL Go stdlib v1.24.6 (31 entries; 30 HIGH, 1 CRITICAL CVE-2025-68121) | Individual entries in immutable historical inventory; same image digest and exact finding triples; previous gosu analysis had zero affected symbols, not blanket proof of all CVEs; explicit local residual exception |
| Keycloak java-21-openjdk-headless CVE-2026-91403, sqlite-libs CVE-2026-154739 / CVE-2026-154740 (3 HIGH) | Historical CA-certificate mitigation/truststore review and local SQLite exception; no assertion of absence of indirect use |

Total: 42 finding entries (not necessarily 42 distinct CVEs), 3 CRITICAL,
36 HIGH, 3 MODERATE; unchanged historical findings, not mitigated merely by
evidence reuse. Controls: synthetic data only; isolated local fixtures;
loopback services, pinned images; no operational FTP; no production;
reassess on changed exposure, dependencies/images, new risk evidence or
expiry. No risk waiver for unidentified/future findings.

Trivy database update date: UNKNOWN; no cached historical proof recovered.
Historical scan timestamp is not DB date. Explicitly accepted incomplete
traceability for local review; do not report full QG-07 provenance or
current coverage. D05 original Node runner version also UNKNOWN; exact
binary/DB behavior is evidenced and accepted with that limitation, not a
pinned-runtime D05 PASS. D06 pinned runtime PASS separately. Both limitations
were considered in D07. User approval and independent local review do
not constitute unqualified Security Gate closure or integration permission.

## Incident ledger

Original proposed diagnostic budget: 6 experiments or 45 active minutes,
whichever comes first. Not a user-imposed time limit. Active diagnostic
minutes, external waiting and precise reservation/release times were not
measured prospectively. Do not invent balances or retroactive timing.
At least eight material failed/recovery execution events are documented
below; no remaining diagnostic budget is asserted. D07 was read-only
and did not authorize further diagnostic experiments.

| Attempt ID | Incident ID | Strategy and material inputs | Reserved and used active time, separate wait | Result and evidence |
| --- | --- | --- | --- | --- |
| P2-A01 | P2-I01 | Initial backend validation; fixture inserted after legacy snapshot | Not measured | FAIL TenantIsolationIT setup, P2-BE-01; 35 unit + 13 preceding integration results retained |
| P2-A02 | P2-I01 | Test-only reorder, rerun affected class | Not measured; class 39.03s reported | PASS 34, P2-BE-02; closed fixture failure, retain original FAIL |
| P2-A03 | P2-I02 | Initial frontend execution before pin preflight | Not measured | Behavior PASS, invalid pin-dependent evidence; P2-FE-01 and npm debug logs (Node 22/npm 10) |
| P2-A04 | P2-I02 | Use already installed exact pin in subprocess; repeat affected frontend validation only | Not measured | PASS 31, P2-FE-02; runtime deviation corrected for D06; D05 separately limited |
| P2-A05 | P2-I03 | Attempt offline CycloneDX 2.9.1 goal | Not measured; Maven 0.692s | FAIL requires online mode, P2-SEC-03; no external retry |
| P2-A06 | P2-I03 | Offline dependency:list 3.8.1 and compare exact historical component hashes | Not measured; Maven 4.297s | PASS 102/102, no new OSV; P2-SEC-03; component identity resolved, graph-topology reproduction not claimed |
| P2-A07 | P2-I04 | Pre-adoption Gitleaks scan of the prepared two-document package | Not measured; scan 23.9ms | FAIL, one generic-api-key finding on quality-gates.md line 80; exact source contains only historical XML SHA-256 values, not a credential. Original evidence security-record-20261222-101939 retained. Reformat hash-to-file labels without changing hashes or scanner rules; corrected document scan pending. No local adoption occurred. |
| P2-A08 | P2-I04 | Reformat labels only; verify exact corrected doc and scan only changed file under same verified Gitleaks rules | Not measured | PASS, exit 0, 0 findings; P2-SEC-05. Both security-record documents adopted, 13 identities verified. Original FAIL retained. |

P2-I01 is a fixture/test preparation defect. P2-I02 is a preventable
orchestration/active-runtime preflight error despite installed pinned
tools. P2-I03 is a tool constraint plus inappropriate initial invocation.
P2-I04 is a scanner false positive on documented checksums and a
document-format recovery, not a secret disclosure; original evidence
preserved without exclusions.
Historical DB-date and D05 runner traceability are accepted evidence
limitations, not invisible PASS or new defects in product code.
Original incident records and successful evidence remain intact.

## P2 measurement

| Metric | Measured / current state | Interpretation |
| --- | --- | --- |
| Successful product test results | 155 accumulated: 35 + 1 + 3 + 9 + 34 + 31 + 3 + 8 + 31 | 124 before pin recovery; 31 replacement successes for already executed frontend behavior, not new coverage or unique-test count |
| Reused controls | Historical OSV, npm audit, two image reports, unchanged architecture/OpenAPI parser/design; preserved prior successful backend tests, runtime JARs and Gitleaks scopes | List actual reuse by QG/evidence ID rather than invent aggregate count |
| Invalidated controls | Original pin-dependent frontend evidence; initial TenantIsolationIT setup FAIL; offline SBOM generation attempt FAIL | Corrected within same scope, record original outcomes; no whole historical regression |
| Unjustified reruns / avoidable rework | 31 repeated frontend successes attributable to missing pin preflight; rerun itself justified once mismatch discovered | Do not report zero avoidable rework. No other unjustified product-test rerun established |
| Review rounds | 1 principal technical desk review; 2 independent technical design reviews (NO-GO TECHNICAL-01, delta PASS TECHNICAL-02); 1 independent implementation D07 review, GO local | Distinct from design reviews; no new D07 test executions |
| Diagnostic attempts | Eight documented material failed/recovery execution events above; other evidence retrieval not exhaustively timed | No invented total diagnostic active time or remaining budget |
| Active and external wait time | N/D, not measured | Individual tool/test durations are not total human or token cost |
| Mandatory human approvals | Nine documented unique decisions including residual-risk treatment, D07 execution and local closure record; see checkpoint | Duplicate identical implementation authorization is not another distinct decision |
| Avoidable human interventions | At least the runtime correction and inappropriate offline goal required additional operator work; exact total N/D | Do not infer count from transcript length |
| Token consumption | N/D, not measured | No estimates from response length |

US-004.3 reported 111 accumulated successful local results; no comparable
unique coverage, elapsed/active-time, token or duplicate-run baseline.
No percentage savings claim. Preserve prior evidence; P2 local validation
closure subject to record adoption; overall pilot retrospective and
integration not closed.

## D07 — Independent review (GO LOCAL)

Date: 2026-12-22. Independent reviewer: d07_independent_reviewer,
fresh agent not involved in artifact production. Principal coordinator
reconciled identities and performed the read-only integration preflight;
principal was not the independent implementation reviewer.

Candidate: US-004.4-P2-VALIDATION-01; base and exact eleven material
blobs in checkpoint. Reviewed governance blobs:

| Path | Git blob |
| --- | --- |
| docs/tasks/US-004.4/checkpoint.md | 669c81b689f4daa2021ae1739764f5dcd0e5a724 |
| docs/tasks/US-004.4/quality-gates.md | 067301224ddc60a8fb3b17da0d27d9fbed60ef81 |

The reviewer verified nine architecture/code/test blobs, checkpoint
and reconstruction of the corrected gate blob in memory. The principal
also verified the two P1 source blobs against Factory source commit
3d01f9a54c672fdb877bf3cf27ddddd25d0e2cf4 and compared artifacts with
the final Windows adoption transcript. No source changes or regressions.
Evidence is from the exact available artifacts, read-only GitHub and
prior consolidated transcripts; not direct inspection of every original
Windows evidence file. Design review was separate from this verdict.

| Control | Verdict and differential evidence |
| --- | --- |
| TD-01 persistence | PASS, V9 lines 2–21: additions, CHECK, scoped unique partial index; no historical backfill DML |
| TD-02 contract | PASS, PosService.java 183–195: ADMIN, exact fields, PREPARE, ETag and APPLY in existing transaction; OpenAPI identity preserved |
| TD-03 authorization/concurrency | PASS, V9 231–248 shape before challenge; 252–268 ADMIN/scope; 299–312 installation then tenant mutex, global and session guards; 321–327 offline block; 353–356 ISSUE/relink guard; 400–419 revision invalidation |
| TD-04 audit and privileges | PASS, V9 63–132 effective transition/no-op/conflict, revoke clears flag and rotation preserves, atomic audit and specific constraint mapping; 135–198 and 454–455 projections, owner/ACL, HISTORY and audit sentinel |
| TD-05 migration/compatibility | PASS local, TenantIsolationIT 169–265 V8 to V9, failure/retry, digest/projection and ACL/RLS; D05 exact binary/schema behavior with runner-version limitation; not future CI coverage |
| TD-06 controls and CA | PASS, PosProtocolIT 634, 720, 789, 820, 849, 893, 933 and 977; TenantIsolationIT 1699, 1789, 1865, 1887: focused roles, identity/scope, grant/withdraw, audit rollback, stale tags, races, authority/session and old challenge/intent preservation; reused results D01..D06 |
| Frontend | PASS, PosTerminals.tsx 38–42, 215–254, 390–441: audit labels, refresh after 204/409/412/503 without automatic retry, ADMIN controls and offline scope warning; Vitest and E2E evidence reused |
| Security | Qualified local only: reviewed changes and residual treatment; no new HIGH or MEDIUM finding identified in reviewed delta; existing 42 entries and accepted Trivy/D05 limitations remain; no new scan or universal absence claim |

### Non-blocking observations

| ID/severity | Finding | Disposition |
| --- | --- | --- |
| D07-01 LOW | CA-08 full literal sequence (manager revoke designated terminal, ADMIN grant second, repeat revoke, rejected CHECK) covered by distributed tests rather than one literal scenario | Reuse compositional coverage and V8 regressions executed against V9; document limitation. No full regression repeat. |
| D07-02 LOW | PosTerminals.tsx 435–437 permits attempting register reassignment while designated, with warning; backend correctly rejects | Optional later UX improvement; no scope expansion or code change. |
| D07-03 LOW | QG-08/QG-14 and P2-A07 pending wording in reviewed record | P2-SEC-05 proves earlier correction passed and original FAIL preserved. Current record reconciles states; retains P2-A07 historical text plus P2-A08. Adoption scan binds new governance blobs. |
| D07-04 LOW | D05 rollback-specific fixture outside versioned candidate; ordinary workflow does not execute it | Retain exact local fixture/logs. Do not claim D05 rollback fixture covered by future ordinary CI. |

No newly identified blocking functional defect in the reviewed delta.
D07 independent GO is not human approval of publication or production.

## P2-D07-PREFLIGHT — Read-only integration preflight

Observed 2026-12-22, not a guarantee of future remote state.
Use the existing P1 Definition of Done and template. No GitHub write.

| Check | Observed result |
| --- | --- |
| Baseline | PASS, main f7e113afdd2e354c4c048b091b69870cbe44390a; tree bc06c350895e36452594148eacc4088af7fb1a3c (complete tree, 301 entries) |
| Approved path scope and bytes | PASS, 8 modified tracked paths + 5 new untracked paths, 13 blobs and empty staging per P2-SEC-05 transcript; actual available reviewed artifacts and P1 sources reconcile; direct current Windows check is required at adoption |
| Protected evidence | PASS, remote baseline delta vs US-004.3 equals P0 five documents; 44 historical US-004.3 blobs, V1–V8, policy and attributes unchanged; no scope path touches them; relevant dependencies/lockfiles unchanged per P2-SEC-01 |
| Whitespace | PASS for reviewed six product tracked deltas, P1 text and five new text files; prior local tracked check PASS; attributes require LF text and preserve protected historical evidence; recheck changed record on adoption, staged check before authorized commit |
| CI workflow and triggers | PASS, Bootstrap verification ID 432458517 active, blob 92df7c9c8a05dc6ecc442c2ad17e5ee94b343adc; pull_request and workflow_dispatch, no push event. Only known workflow in baseline tree, no filter in workflow; PR run automatic after authorized PR, main requires separately authorized dispatch and exact ref/run reconciliation |
| Baseline CI | PASS for P0 only: run [50831916426](https://github.com/Wottan/commerce-saas/actions/runs/50831916426), workflow_dispatch, exact baseline commit, success |
| Candidate branch/PR | No remote candidate ref found (404); PR list for exact head empty; candidate CI NOT RUN, publication not authorized |
| Visible protection | Main protected=false, visible required-status enforcement off and contexts/checks empty, visible rulesets including parents empty |
| Effective enforcement | NOT RUN for administrative branch protection (HTTP 403, resource not accessible by integration); effective branch-rules endpoint unavailable via connector (400). Escalate and resolve unknowns before merge, do not infer no enforced rules from errors. |
| Candidate remote CI | NOT RUN; no PR or main run for US-004.4; bind future authorized run to candidate head/base/executed revision. |

Source: [baseline commit](https://github.com/Wottan/commerce-saas/commit/f7e113afdd2e354c4c048b091b69870cbe44390a),
[main branch metadata](https://api.github.com/repos/Wottan/commerce-saas/branches/main),
[workflow metadata](https://api.github.com/repos/Wottan/commerce-saas/actions/workflows/432458517),
[rulesets](https://api.github.com/repos/Wottan/commerce-saas/rulesets?includes_parents=true).
Recheck changing preflight facts immediately before any separately
authorized action. Do not trigger duplicate runs or bypass enforcement.

## Local closure and adoption condition

Human authorized this two-document D07 record on 2026-12-22.
D01..D06 and D07 meet the local reviewed scope with stated limitations.
No functional changes, new regressions, commit, push, PR, merge, releases
or deployment authorized. Local residual treatment expires 2027-01-18;
separate risk-scope and action approval required before integration.
The newly prepared record itself must pass exact identity, scope and
redacted Gitleaks delta scan prior to adoption. Preserve the external
transcript and report containing actual new blob identities and result;
do not fabricate a pre-execution PASS. If adoption does not pass,
retain the previously adopted record and D07 evidence. No new test
results, vulnerability scans or productivity-savings estimates claimed.
