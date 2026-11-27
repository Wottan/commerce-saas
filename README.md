# commerce-saas

Independent product repository bootstrapped by Software Factory Codex.
Backend and frontend are blueprints only until the first approved implementation.

## Stack
- Java 21, Spring Boot, Maven Wrapper, PostgreSQL/Flyway
- React, TypeScript, Vite
- Docker Compose for local PostgreSQL

## Workflow
1. Open this directory in VS Code and run Codex HERE (not from the factory repository).
2. Read AGENTS.md and factory/workflows/create-product.md.
3. Delegate product_analyst and use idea-to-prd to draft docs/product/requirements.md.
4. Approve MVP scope; delegate architect and approve architecture before writing code.
5. Implement vertical slices; run QA, security and reviewer checks; require human review for releases.

The agent definitions and skills were copied as a snapshot of the factory.
Later updates to the factory do not automatically change this product.

Local PostgreSQL is configured in infra/docker-compose.yml at port 15432.
Create infra/.env locally from infra/.env.example and replace the example password.
Never commit infra/.env or credentials. Do not touch other projects' containers.

GitHub publishing is an explicit optional action. All product code and history
live in this repository, not in the Software Factory repository.
