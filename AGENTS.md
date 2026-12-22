# Working on Mộc

Mộc is a Vietnamese skincare storefront with customer, admin, and shipper workflows. Read [architecture](docs/ARCHITECTURE.md) before changing contracts or business logic. For storefront UI work, use [SKILL.md](SKILL.md).

- Work in `frontend/` for the Next.js UI and `backend/` for the Spring Boot API. Keep browser API calls same-origin under `/api`.
- Frontend API types live in `frontend/src/types/index.ts`. Update the Java response records, TypeScript contracts, and API docs together when a response changes. Support older records with missing optional fields.
- The API owns order authorization, amounts, stock, and status transitions. Keep order writes transactional and preserve idempotency and stored line-item snapshots.
- Add a new Flyway migration for schema changes. Keep applied migrations intact.
- Use the existing Vietnamese terminology, shared CSS, and catalog assets. Verify customer and staff paths that share the changed component.
- Run `npm ci`, `npm run typecheck`, and `npm run build` from `frontend/` as applicable. Run `mvn -B clean verify` from `backend/` against a dedicated PostgreSQL test database. See [README.md](README.md) for environment variables.
- Use synthetic records for checkout, payment, and delivery verification. Keep credentials, CSRF tokens, and customer information out of logs, screenshots, and committed files.

## Refresh the local app after code changes

- Before handing off a change that affects the running app, automatically restart the affected local service. Restart Next.js after frontend changes, Spring Boot after backend changes, and both after changes that affect both. If an affected service is stopped, start it using the configured local setup. Follow any explicit request to skip the restart.
- Identify the Mộc processes or Compose services that serve the user's local app. Keep the existing launch mode and ports (normally frontend `3000` and backend `8080`). For Compose, rebuild and recreate the affected service if its image contains the changed code. For a local server running a production build or JAR, rebuild it before restarting. Preserve database data and volumes, and only stop processes verified to belong to this project. A routine restart alone does not require reinstalling dependencies.
- For the directly launched Windows backend on port `8080`, use `backend/start-local.ps1` with the ignored `backend/.env.local`. The local app uses PostgreSQL `localhost:5432/moc`. Keep restored copies on separate ports and verify the backend's database before handing off.
- Wait for the restarted services to respond, then verify the changed page or API on the same local instance the user will open. For a change that depends on the database, exercise a route that queries it. Report the local URL, what was verified, and any blocker that prevented verification.
