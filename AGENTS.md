# Working on Mộc

Mộc is a Vietnamese skincare storefront with customer, admin, and shipper workflows. Read [architecture](docs/ARCHITECTURE.md) before changing contracts or business logic. For storefront UI work, use [SKILL.md](SKILL.md).

- Work in `frontend/` for the Next.js UI and `backend/` for the Spring Boot API. Keep browser API calls same-origin under `/api`.
- Frontend API types live in `frontend/src/types/index.ts`. Update the Java response records, TypeScript contracts, and API docs together when a response changes. Support older records with missing optional fields.
- The API owns order authorization, amounts, stock, and status transitions. Keep order writes transactional and preserve idempotency and stored line-item snapshots.
- Add a new Flyway migration for schema changes. Keep applied migrations intact.
- Use the existing Vietnamese terminology, shared CSS, and catalog assets. Verify customer and staff paths that share the changed component.
- Run `npm ci`, `npm run typecheck`, and `npm run build` from `frontend/` as applicable. Run `mvn -B clean verify` from `backend/` against a dedicated PostgreSQL test database. See [README.md](README.md) for environment variables.
- Use synthetic records for checkout, payment, and delivery verification. Keep credentials, CSRF tokens, and customer information out of logs, screenshots, and committed files.
