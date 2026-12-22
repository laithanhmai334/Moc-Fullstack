# Verification

## Business-flow regression checks

| Flow | Automated check | Staging check |
| --- | --- | --- |
| COD custody | Assigned shipper submits. Admin records a discrepancy. Shipper resubmits with a note. Admin confirms receipt. Retries preserve a single event and stale writes fail. | Reconcile one synthetic delivery through the shipper and admin screens. After a correction, enter the cumulative amount held by the store. |
| SePay VA | Mocked provider captures partial, exact and excess payments. Tests cover absent or exhausted webhooks, provider refund retry, and webhook arrival during cancellation or expiry. | Use the merchant's SePay sandbox to create a VA, complete exact and partial payments, check external receipt data, and confirm the available refund process for an exception. |
| Customer password reset | Mock SMTP captures the delivery. The test checks generic responses, single use, customer-only email and revocation of existing sessions. | Configure STARTTLS with a test mailbox and confirm delivery, expiration, and a successful login with the new password. |
| Shared inventory and payroll | Concurrent exchange approvals reserve one remaining replacement once. Delivery completion racing settlement is recorded in the delivery's Vietnam calendar month. The boundary test uses timestamps around midnight in Vietnam. | Replay the complete exchange handoff on shipper devices and confirm both photos and review eligibility after delivery. |

Use test accounts and synthetic images for SePay, SMTP, Cloudinary, Gemini and Roboflow checks. A provider stub supplies deterministic API coverage while staging verifies the configured integration.

## Storefront and checkout update — 20/11/2026

- `mvn -B clean verify` passed against PostgreSQL 16 with Flyway through V21. All 41 tests passed, including stock concurrency, quote changes, login throttling, MFA replay rejection, SePay callback retries and refund reconciliation.
- Next.js 16.4.6 production build passed. npm's production dependency audit returned zero known advisories. Spring Boot was upgraded to 4.0.9 and OSV returned zero advisories for the 75 resolved backend runtime packages.
- The packaged API started with the production profile in isolation. It required a second factor for the test admin, accepted a valid code, rejected replay and used `Secure` and `HttpOnly` on the session and CSRF cookies.
- An isolated production-mode HTTP smoke test verified public categories, server-rendered products, a COD quote, order creation and an idempotent retry through the Next.js proxy.
- At 390 px, the browser showed the product grid with the filter controls collapsed. A guest filtered to Serum, opened a product, returned to the same filter, and added an item to the cart. The login link returned to the cart path. The mobile hero loaded the 18,102-byte WebP.
- With six seeded products and 30 warm sequential requests on localhost, catalog API p95 was 9 ms. The compact catalog response was 1,282 bytes versus 2,068 bytes for the full response. The four desktop hero assets total about 529 kB versus 19.8 MB for the prior JPEGs.

### Release checks for the 9/10 targets

| Area | Evidence needed in the deployment environment |
|---|---|
| Speed | Mobile p75 LCP ≤ 2.5 s, INP ≤ 200 ms and CLS ≤ 0.1 on the shopping routes. Catalog API p95 ≤ 200 ms with representative inventory and concurrency. |
| Security | HTTPS and HSTS at the edge, production admin MFA enrollment and access review, and a dependency and deployment security review with zero unresolved high or critical findings. |
| UI/UX | WCAG 2.2 AA review of the shopping routes, including keyboard and screen-reader testing. At least 9 of 10 representative shoppers complete a purchase task unassisted. |
| Business flow | Exercise COD and SePay sandbox from checkout through delivery and cancellation using the merchant's configured test account. Verify stock, voucher reuse, and late payment reconciliation after retries. |

## Previous verification — 30/10/2026

## Completed
- Backend: `mvn package` passed; Spring Boot 3.5.16 / Java 17.
- 11 integration tests passed, 0 failures, 0 errors; H2 in PostgreSQL compatibility mode.
- Flyway V1 and V2 applied in the test database.
- Frontend: TypeScript check and Next.js 16.4.3 production build passed.
- Live HTTP smoke check through Next.js proxy to Spring Boot with H2 passed:
  home page, catalogue, CSRF cookie, registration, current-user session, profile save,
  recommendations, order creation, repeated request key, own-order history, logout.
- Live HTTP admin check passed: create, update and hide product; advance order through CONFIRMED, SHIPPING, DELIVERED.
- Executable Spring Boot JAR rebuilt and ZIP structure verified (29.5 MB; not bundled in source ZIP).
- Regression test covers authenticated reads preserving the CSRF token for the next write.
- Concurrency test: two customers purchase the last unit simultaneously; exactly one succeeds.

## Integration test coverage
1. Public catalogue and invalid pagination.
2. Authentication and ADMIN authorization.
3. Missing CSRF and invalid login credentials.
4. Real CSRF cookie endpoint/header pairing.
5. Server-calculated prices and idempotent order creation.
6. Full transaction rollback when any item lacks stock.
7. Cross-customer order isolation and allowed status transitions.
8. Ingredient exclusions and budget in recommendations.
9. Session revocation on logout.
10. Concurrent stock consumption without overselling.
11. Authenticated-read / write CSRF regression.

## Not verified in this environment
- Docker Compose execution and PostgreSQL runtime (Docker/PostgreSQL unavailable).
- Browser interaction, mobile layout and visual QA of the converted Next.js version.
- Public deployment, external payment, SMTP, camera and supplier integrations.

H2 tests do not substitute for PostgreSQL integration tests before deployment.
Manual local check: register → browse/search → add cart → save profile → place COD order →
view order → login admin → edit/hide product → advance order status.
Use test data only when running verification that creates orders.
