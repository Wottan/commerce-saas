# Workflow: create-product — independent repository

Each product MUST live in its own Git repository outside the factory tree; GitHub repository is private, created only with explicit user approval.

1. Confirm the name and business idea, and get authorization to create a local workspace.
2. From the factory run scripts/new-product.ps1 -Name SLUG. By default it creates a sibling products/SLUG Git repository, with no remote or commit.
3. Open the new PRODUCT folder in a separate VS Code window; launch a new Codex session there. Do not develop product code in the factory repository.
4. Delegate product_analyst with idea-to-prd. Create docs/product/requirements.md and STOP for MVP approval.
5. Delegate architect with architecture-design. Create OpenAPI, ADRs, database design and STOP for technical-plan approval.
6. Open a checkpoint from factory/templates/story/checkpoint.md. Implement a vertical slice (backend, Flyway, React, tests) with scoped agents. No concurrent writes to the same files.
7. Select gates by impact. Gather QA, security and reviewer evidence as applicable. Update the checkpoint after each stage and before expensive checks. Use level 3 evidence for a release candidate.
8. Create an initial commit and private GitHub repository only after explicit publication approval. From the product directory, use gh repo create OWNER/SLUG --private --source . --remote origin --push.
9. Do not deploy or merge without human approval.

The generator optionally accepts -Publish for explicitly authorized initial publication; never use it by default. Each product owns its own CI, secrets, Git history and releases. Copied agent instructions are a snapshot, not a live link to the factory.
