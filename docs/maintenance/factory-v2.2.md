# Software Factory v2.2.0 - Selective Adoption

Date: 2026-12-21

Status: LOCAL_CANDIDATE / DIFFERENTIAL_REVIEW_PASSED

## Provenance

- Product: Commerce SaaS
- Product baseline: 0ecef89f2de95a7d3f5fc5efa9af970465ad4ad1
- Baseline tree: 498bcaf2a819f5d3f16f250e0a8444ee3d159025
- Previous Factory: v2.1.0
- Previous Factory commit: f241d0970107b1da96cfe03ddec165818565f474
- Target Factory: v2.2.0
- Target Factory commit: 120fc64fe85ba8366bf700a3c0370d8e94410f81

## Authorized scope

Selective local adoption of four Factory policy/template files
and this provenance record.

| Path | Previous Git blob | Adopted Git blob |
|---|---|---|
| factory/policies/agent-orchestration.md | 50f95216896ef821234515d4ace53479168f5a40 | e5d55e127345032fc5b371f7d0132c60c623a9d4 |
| factory/policies/definition-of-done.md | ca53f773803ec51eb8916bccee9d0e189ff026b1 | 95a7e823723c40838c1d5945854c78657985f0eb |
| factory/templates/story/checkpoint.md | 34d6a88520bb1c683f5d667432aa93c0a17835ac | 2d7e4e3fbbe0561da00a303c8174687926beebf0 |
| factory/templates/story/quality-gates.md | 95095e7403f9331349e9ac2c9dcb11fee98cf056 | f2ab10252a38ad982ea9dd23cf0f9fcf3b1c256c |

## Preservation

- US-004.3 remains integrated and closed.
- Product source code and dependencies remain unchanged.
- Product-specific AGENTS.md, security policy and Git attributes
  remain unchanged.
- Historical evidence and story checkpoints remain unchanged.

## Validation

Source provenance and adopted blob identity verified.
Product tests are not rerun for this documentation-only delta.
Final differential review: PASS.

- Four adopted Git blobs match Factory v2.2.0 exactly.
- Authorized delta: four modified files and one new record.
- Tracked delta: 85 insertions and 10 deletions.
- Product baseline and Git tree preserved.
- Whitespace verification passed.
- Staging remains empty.
- Initial scope-check false positive resolved by correcting
  the PowerShell comparison.
- No product tests were unnecessarily repeated.

Technical recommendation: GO for the local candidate.
Integration requires separate explicit authorization.

## Restrictions

Commit, push, pull request and deployment are not authorized.
No additional Factory mechanisms are introduced.
