# Workflow: enhance-product

Trigger: user asks to enhance a pre-existing product.

1. Explore the repo without editing: stack, build/test commands, interfaces, configuration, current functionality.
2. Product analyst translates request into acceptance criteria; architect identifies impact/risk.
3. Propose minimal implementation plan, regression strategy and migration risks; seek approval for major changes.
4. Create short-lived branch; implement smallest correct vertical change.
5. Run tests in affected modules first, then integration/E2E as needed.
6. Reviewer and security agents audit diff (read-only).
7. Fix validated issues, report test evidence and residual risks.
8. Never deploy or delete persistent data automatically.
