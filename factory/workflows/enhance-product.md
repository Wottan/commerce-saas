# Workflow for enhancing a product

1. Read product documentation, inspect the baseline and open a checkpoint from factory/templates/story/checkpoint.md.
2. For a new story in an existing product, confirm acceptance criteria. For new or expanded MVP scope, STOP for MVP approval.
3. Review architecture and migration impact. If the technical plan changes, STOP for technical-plan approval before implementation.
4. Verify any separate implementation approval required for the story. Implement the smallest correct vertical slice. Assign ownership according to the orchestration policy.
5. Apply impact-based gates and record QA, security and review as applicable. Update checkpoints at each stage and before expensive checks.
6. Reconcile the final diff and evidence. Resolve blockers and obtain explicit human approval before committing, publishing, opening a pull request, merging or deploying.

Apply the story lifecycle and the protected-action gates in factory/policies/agent-orchestration.md.
