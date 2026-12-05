# Mộc architecture

Mộc is a Next.js App Router storefront backed by Spring Boot and PostgreSQL.

```mermaid
flowchart LR
  Browser --> Next["Next.js UI"]
  Next -->|"/api proxy and server catalog reads"| Api["Spring Boot API"]
  Next -->|"Skin photo quality"| Skin["Private Python photo quality service"]
  Next -->|"Opt-in photo classification"| Roboflow["Roboflow skin-types/1"]
  Api -->|Spring JDBC| Db[("PostgreSQL")]
  Api --> Images["Cloudinary product images or local storage"]
  Next -->|"Catalog image redirects"| Images
  Api -->|VA creation and event verification| SePay["SePay sandbox"]
  SePay -->|Webhook / IPN| Api
```

## Frontend

| Path | Responsibility |
| --- | --- |
| `frontend/src/app` | Routing, layouts, server-rendered public catalog pages, and protected screen entry points |
| `frontend/src/features` | Customer, admin, and shipper workflows |
| `frontend/src/components` | Shared catalog, navigation, and form presentation |
| `frontend/src/providers` | Session state and browser-local cart |
| `frontend/src/lib` and `frontend/src/types` | Same-origin API client, CSRF, formatting, and frontend response contracts |

The public skin assessment evaluates questionnaire answers in the browser. The Next.js classification route requires a questionnaire result and explicit photo consent. The private Python service screens the selected photo with YuNet. Next.js sends only accepted photos to Roboflow `skin-types/1` using a server-side API key. The browser displays one assessment based on the reported skin signs and uses the photo prediction as supporting context when available. The flow has no database writes.

## Backend

- `auth` and `config` handle signed JWT cookies, BCrypt, CSRF, rate limits, role checks, and production admin MFA. The API verifies the JWT before resolving its database session by token hash. The session enforces revocation and idle expiry, and the current account supplies the role and enabled status. The API enforces order ownership and staff access.
- `catalog`, `catalogimport`, and `media` handle products, configurable options, staged imports, and images. `profile` and `recommendation` handle preferences and deterministic product ranking.
- `order` handles checkout, stock, order state, payments, and unpaid-order expiry. `delivery` handles assignment, proof of delivery, and promised dates. `aftersale` handles item exchanges and verified reviews. `admin` handles stock receipts, customer access, review visibility, and reports.
- Repositories use parameterized Spring JDBC. Flyway migrations in `backend/src/main/resources/db/migration` own schema evolution.

## Order reads and writes

The browser keeps cart quantities locally. The API quotes and rechecks availability, amounts, and voucher eligibility. Placement records the order and product line snapshots in a transaction. Repeated requests return the original order within the account or guest credential scope. Guest orders have no account owner at placement. An order-specific HttpOnly cookie authorizes the guest receipt, payment, and cancellation. Signing in and linking the order from that browser transfers access to the account. Purchase history, reviews, exchanges, and saved shipping details use account ownership. Payment, delivery, and exchange updates follow their respective role and state checks. SePay VA payment verification starts from a stored webhook event. Receipt IDs and order row locks prevent duplicate payment effects. Transfers received after cancellation remain visible in the admin payment exception filter. Historical refund records remain in PostgreSQL for audit and eligibility checks.

Customer, guest, and admin order reads load item rows as a batch. The public orders screen uses order-specific cookies to find unclaimed guest orders, and older guest orders can be opened by ID with their existing cookie. The query adds the current product SKU and image URL. Stored names, quantities, and prices remain the order history. This also supports older orders and hidden catalog products. The list shows up to three product lines per order and the detail shows all lines. The UI resolves missing URLs through the catalog SKU map and displays a placeholder when an image is unavailable.

A stock receipt locks the referenced product rows in ascending ID order and records the SKU and name with each quantity increment. Delivery records the timestamp when an order becomes delivered. The exchange deadline uses the receipt timestamp for each group of items from the original order or a completed exchange. Exchange lines record which delivery supplied the returned units. Exchange approval locks the original order and reserves the selected replacement products. Requests snapshot the prices of up to two replacements per returned unit and compare their sum with the returned item's stored unit price. Rejected approvals release the reservation. An exchange completes when the assigned shipper confirms delivery of the replacement, with no stock increment for the returned goods.

The shipper queue batches product lines for the assigned orders on each page. It shows the original promised delivery date separately from any revised estimate. Exchange requests snapshot the contact used for pickup, replacement delivery, and their shipping labels. Return pickups use the exchange's shipper assignment and earliest pickup date, which defaults to the request date in Vietnam. After inspection, the replacement delivery has its own shipper assignment and original and revised expected dates. Its default window uses the original checkout's delivery zone and counts from the first assignment in Vietnam. Shippers attach a photo for each exchange handoff. The API normalizes the photo and saves it in the same transaction as the milestone. Review eligibility uses the original order item quantities and the completed exchange snapshots. A completed exchange deducts returned units and makes its delivered replacements reviewable. The original order lock serializes review submission with exchange state changes.

## Running and verifying

Compose runs the storefront, API, and PostgreSQL. Keep the browser and API on one public origin. Configure the production profile and integration credentials through the environment. Use a dedicated PostgreSQL database for integration tests.

[Setup](../README.md) · [API contract](API.md) · [Verification](VERIFICATION.md)
