# API contract
Base: `/api` (Next.js proxies to Spring Boot). JSON in/out; errors: `{ "message": "..." }`.

## Authentication
1. GET /auth/csrf → `{token}` and XSRF-TOKEN cookie.
2. POST/PATCH/PUT/DELETE must carry cookie + `X-XSRF-TOKEN: token`.
3. POST /auth/register `{email,password,name}`. POST /auth/login `{email,password,otp?}` returns `428` after a correct password when a second factor is required. Resubmit with the six-digit code. Repeated attempts can return `429` with `Retry-After`.
4. After registration or login, the server sets the HttpOnly `MOC_AUTH` cookie to an HS256-signed JWT. Its payload contains `sub` (account ID), `role` (role at issuance), `iss` (`moc-api`), `aud` (`moc-web`), `iat`, `exp`, and `jti`. GET /auth/me returns the current user. The server uses the account's current database role for authorization.
5. POST /auth/logout revokes the session. Sessions expire after 60 minutes of inactivity or 7 days from issuance, whichever comes first. Users with older opaque cookies need to sign in again.

## Catalogue
- GET /categories returns active categories as `{id,name}[]`. GET /skin-types returns active skin types as `{id,name,active}[]`.
- GET /products?q=&categoryId=&skin=&sort=default&page=0&size=8 returns `{items,total,page,size}`. Optional `skin` matches a registered catalog skin label. Add `cards=true` for the compact storefront projection.
- GET /products/availability?ids=1,2 → `{id,name,price,stock}[]` for active products. Accepts up to 50 IDs.
- GET /products/{id} → active product.
- Public product and card responses include `reviewSummary: { count, average? }` for visible verified reviews. `average` is omitted when `count` is zero.
- Product and card responses support `galleryImageUrls`, the ordered additional images. `imageUrl` remains the cover. The gallery field can be absent on older records, which allows the storefront to use its bundled SKU illustrations.
- GET /admin/products → all products (ADMIN). Admin product responses include `supplier: {id,name}`.
- GET /admin/suppliers → supplier options as `{id,name}[]` (ADMIN).
- POST /admin/product-images accepts an admin multipart `file` (JPEG or PNG, up to 5 MiB). Returns `{imageUrl}` for the normalized PNG, with a Cloudinary CDN URL when configured or the existing `/api/product-images/{name}` URL on local storage. Both can be used in galleries and product descriptions.
- POST /admin/products and PUT /admin/products/{id} accept product fields.
  `sku,name,categoryId,description,price,skins,ingredients,active,imageUrl,descriptionFormat?,galleryImageUrls?,supplierId?`.
  Skins and ingredients are comma-separated. Price is integer VND. New products start with zero stock. Inventory intake uses stock receipts.
  Omitting `supplierId` on creation uses the default supplier and omitting it on update preserves the assignment. The admin form requires a supplier selection.
  Older clients can supply `bottle`, which defaults to `green` on creation and is preserved on update when omitted. Legacy `stock` values have no effect.
  `galleryImageUrls` accepts up to seven URLs in the same formats as `imageUrl`. Omitting it on update preserves the gallery. `[]` removes all additional images, including any bundled defaults.
- GET/POST /admin/catalog-options/{kind} and PUT/DELETE /admin/catalog-options/{kind}/{id} manage `categories` or `skin-types`. GET lists all as `{id,name,active}[]`. POST accepts `{name}`. PUT accepts `{name,active}`. DELETE archives and returns 204. Restore with PUT. Archived values remain attached to existing records. Renaming a skin type updates existing product and profile labels.
- The catalog CSV import stages new products for review. Required columns are `sku,name,description,price_vnd,skins,ingredients,image_url` plus `category_id` or `category_name`. The sample omits legacy `stock`, `bottle` and `needs_text` columns. Published products start with zero stock and the default supplier.

## Homepage advertisements

- `GET /api/advertisements/current` is public. It returns `204` when there is no eligible advertisement and `200` with `{id, productId, name, sku, category, bottle, imageUrl, advertisedPrice, sellingPrice, endsAt}` otherwise. `imageUrl` is optional. It selects visible products with `startsAt <= now < endsAt`, ordered by latest start and then highest ID.
- `GET /api/admin/advertisements` lists scheduled and past advertisements. `POST /api/admin/advertisements` creates one (`201`) and `PUT /api/admin/advertisements/{id}` updates one (`200`). Writes require admin authentication and CSRF. The body is `{productId, advertisedPrice, startsAt, endsAt}`. A new product selection must be visible, the price must be a positive whole number of VND, and the end must follow the start. Times are ISO 8601 with an offset. The admin form uses Vietnam time (`UTC+07:00`).
- Admin responses contain `{id, productId, productName, sku, advertisedPrice, startsAt, endsAt, status}`. Status is `UPCOMING`, `ACTIVE` (inside the scheduled window), `EXPIRED`, or `HIDDEN` (the product is hidden and the schedule has not expired).
- `advertisedPrice` is display copy. The API exposes the current catalogue price as `sellingPrice`, which continues to govern checkout.

## Profile and recommendations (signed in)
- GET /profile. PUT /profile `{skin,budget,avoid,categoryId?}`.
- GET /recommendations → `[{product,score,reasons}]`.
- Budget, stock and declared ingredient exclusions are mandatory filters.
- Matching skin adds 60 to the base score of 10 for products within budget. Results require a skin match and are ordered by descending score and then ascending product ID, with at most eight results.
- Ingredient exclusions compare exact case-insensitive trimmed comma-separated names.
  They do not detect aliases, undeclared substances or allergy risk.

## Skin assessment (public)

These Next.js routes use the private Python photo quality service. Send raw `image/jpeg` bytes, up to 2 MiB and 1280 px per edge. Responses use `Cache-Control: no-store`.

- `POST /api/skin-assessment/quality` returns `{status}`. `ready` means the image passed the YuNet and photo quality checks.
- `POST /api/skin-assessment/classify` accepts the questionnaire result in `X-Moc-Questionnaire-Skin` (`dry`, `oily`, `normal`, or `combination`) and requires `X-Moc-Photo-Consent: roboflow` for the external upload. A missing or unsupported result returns `422` with `{error:"photo_not_applicable"}`. Missing consent returns `422` with `{error:"photo_consent_required"}`.
- The route repeats quality screening and sends only the accepted JPEG to Roboflow `skin-types/1`. A single supported label returns `{status:"ready",prediction,scores}`. Scores contain any valid per-class scores returned by Roboflow and need not sum to one. Zero, multiple, or unsupported labels return `{status:"inconclusive"}`. An image that fails screening returns `{status}` with a quality code.
- Quality codes are `low_resolution`, `too_dark`, `too_bright`, `face_not_visible`, `multiple_faces`, `center_face`, `move_closer`, `move_back`, `blurred`, and `face_forward`.
- Rejected requests return `{error}` and an HTTP error status. Missing Roboflow configuration returns `503` with `{error:"photo_model_unconfigured"}`. Service failures or overload can also return `503`.

The browser evaluates the questionnaire and presents a single assessment with context from the photo prediction when available. The derived skin label stays within Mộc and individual answers stay in the browser. The endpoints require no account. Mộc does not persist the submitted image or result.

## Orders (signed in)
- POST /orders/quote `{items,paymentMethod,deliveryZone,lateVoucherOrderId?}` accepts guests and signed-in customers and returns validated items, subtotal, discount, total and delivery window. Vouchers require an account. Quoting leaves inventory and vouchers available until order placement.
- POST /orders (account) and POST /guest/orders (guest) accept `{requestKey,recipient,phone,address,items,paymentMethod?,deliveryZone?,lateVoucherOrderId?,expectedTotal?}`. Send the quote total as `expectedTotal` to receive `409` if the total changes before placement. Guest writes require CSRF and a random v4 UUID in `X-Guest-Checkout` on placement. Reuse both the request key and guest credential when retrying placement.
- Guest placement returns the order and sets an order-specific HttpOnly cookie for 30 days. GET /guest/orders/{id}, POST /guest/orders/{id}/cancel, GET /guest/orders/{id}/sepay-va, POST /guest/orders/{id}/sepay and GET /guest/orders/{id}/sepay/{invoice} require that cookie. POST /guest/orders/{id}/claim requires an account and the cookie to add the order to purchase history. It returns `204` and clears guest access.
- GET /guest/orders lists unclaimed orders that match the browser's guest cookies. It accepts the same pagination and filter parameters as the account list and returns the same order shape. Older cookies scoped to a single order still work when opening that order by ID.
- GET /checkout/shipping returns the signed-in customer's saved `{recipient,phone,address,deliveryZone}` or `204` if they have none. PUT /checkout/shipping saves or replaces those details and returns `204`. Shipping details copied into orders remain separate from saved details.
- GET /orders and GET /orders/{id} require ownership. List parameters are `limit` (default 21, maximum 100) and `before` (exclusive order ID). Optional filters are `orderId` (exact), `minTotal` and `maxTotal` (inclusive VND), and `from` and `to` (inclusive Vietnam calendar dates in YYYY-MM-DD). Filters apply before pagination. Customer and guest lists accept `sort=PRICE_ASC` or `sort=PRICE_DESC` to sort by total and then by ID in the same direction. Price-sorted pages require `beforeTotal` alongside `before`, using the total and ID of the last displayed order.
  Order items may include `sku` and `imageUrl` from the current catalog. The ordered name, unit price, and quantity come from the saved order.
- GET /admin/orders accepts the same pagination and `issues=true` for payment and delivery exceptions, including unmatched transfers on cancelled orders. GET /admin/orders/{id} and PATCH /admin/orders/{id} require ADMIN.
- Allowed sequence: PENDING → CONFIRMED → SHIPPING → DELIVERED.
- Backend snapshots product name/unit price, computes total and consumes stock in one transaction.
- Same user's repeated requestKey returns the original order. Send a new key only for a new purchase intent.
- Products locked in ascending ID order; missing stock aborts the full order.
- COD remains the default. GET /payment-options is public. SePay sandbox is enabled by configuration. New unpaid SePay orders include `paymentExpiresAt`. Customers can cancel pending unpaid orders without a recorded transfer. Cancellation or expiry restores stock and releases the redeemed voucher for reuse until its original expiration. Late receipts for cancelled orders go to payment reconciliation.

## SePay transfer webhooks

- POST /payments/sepay/va-webhook receives incoming transfer JSON from SePay with `Authorization: Apikey <key>`. Important fields are `id`, `subAccount`, `transferType`, `transferAmount` and `referenceCode` or `transactionDate`. An accepted event returns `{"success":true}`. Replays with the same transaction ID are idempotent.
- The API matches the configured bank and VA, records the event, and verifies the amount against SePay. Only an authenticated event triggers payment verification.
- GET /orders/{id}/sepay-va and GET /admin/orders/{id}/sepay-va read the saved payment state. The browser provides a manual refresh. SePay Checkout keeps its existing signed IPN endpoint at POST /payments/sepay/ipn.

## Exchanges and verified reviews

- GET /orders/{id}/exchanges returns `{requests,eligibleItems,replacements,exchangeDeadline,exchangeExpired,exchangeWindowDays,exchangeWindowMinutes}` for the owner. New requests require a delivered, paid order and must be submitted before the item's receipt-based deadline (7 days by default). A completed exchange starts a new window for the replacements. When present, `exchangeWindowMinutes` overrides `exchangeWindowDays`. The top-level deadline is the latest deadline among items still held. Each eligible item includes its own `exchangeDeadline`, stored `unitPrice`, remaining `quantity` and optional `sourceExchangeId`. Send that source ID for a previously delivered replacement and omit it for an original order item. Existing requests remain available after the deadline.
- An order with a rejected exchange has no eligible items for further exchange requests. Older orders with a non-rejected legacy return remain ineligible for exchanges and new reviews. Replaying an existing request key returns its current state without creating another request.
- Replacement options include `id,name,price,stock,sku,imageUrl`. Request items accept `replacementProductId` (defaults to the returned product). An optional `secondReplacementProductId` must differ from the first. Their combined current unit price must be at most the stored unit price of the item returned. The requested quantity applies to each replacement. Exchange lines include the optional `sourceExchangeId`, `replacementProductId,replacementProductName,replacementUnitPrice` and optional `secondReplacementProductId,secondReplacementProductName,secondReplacementUnitPrice`.
- POST /orders/{id}/exchanges is multipart with a JSON part `request` containing `{requestKey,reason,contact:{recipient,phone,address},items:[{productId,quantity,sourceExchangeId?,replacementProductId?,secondReplacementProductId?}]}` and repeated `files` parts. Contact details are required and stored with the exchange. The customer may copy their saved contact from GET /checkout/shipping before submitting. A video MP4/WebM up to 20 MiB is required. Up to three optional JPEG/PNG images may be added, each up to 3 MiB. The response is the updated exchange state.
- An exchange in `requests` contains `id,orderId,status,reason,requestedAt,lines,evidence` and optional `decisionNote,completionNote,returnPickedUpAt,returnInspectedAt`. Lines contain `productId,productName,quantity` and optional `originalImage,replacementImage,secondReplacementImage` objects with current catalog `sku,imageUrl`. Evidence contains `id,mediaType`. Evidence downloads require ownership or admin and use GET /exchanges/{id}/evidence/{fileId} or GET /admin/exchanges/{id}/evidence/{fileId}.
- For a rejected exchange, `decisionNote` is the reason the order owner sees in their order details.
- Exchange responses may contain `contact:{recipient,phone,address}`. Shipper pickup and replacement delivery queues and both exchange shipping labels use this stored contact. Older exchanges without it use the original order contact for shipping.
- POST /orders/{orderId}/exchanges/{id}/cancel returns the updated exchange state. The owner may cancel `REQUESTED` or `APPROVED` requests before pickup. Cancelling an approved request releases its reserved stock. Repeating cancellation is idempotent.
- PUT /admin/exchanges/{id}/pickup accepts `{shipperId,pickupDate}` for an approved exchange before pickup. The optional date is `YYYY-MM-DD` and must be on or after the request date in Vietnam. Omit it to keep the current date. Without a stored date, the pickup window starts on the request date in Vietnam. Exchange responses include `returnPickupDate` and optional `returnShipperId,returnShipperName`. GET /shipper/exchange-pickups?page=0 lists the current shipper's assigned pickups with `id,orderId,recipient,phone,address,returnPickupDate` (up to 26 rows for a 25-row page), with earlier pickup dates first. POST /shipper/exchange-pickups/{id}/complete records pickup and returns 204. Only the assigned shipper can complete it.
- GET /exchanges/{id}/return-label lets the order owner download the reverse return label. GET /admin/exchanges/{id}/replacement-label lets admins download the replacement shipment label. Both return a private Mộc Shipping PDF attachment for approved or completed exchanges. The Code 128 barcode and QR code encode the same stable shipment reference.
- Both shipper exchange confirmation endpoints require a multipart `photo` field with a JPEG or PNG up to 5 MB. The API stores the normalized JPEG with the pickup or delivery milestone. Exchange responses include `hasPickupPhoto,hasDeliveryPhoto`. GET /admin/exchanges/{id}/handoff-photos/{kind} serves the private JPEG to admins, where `kind` is `pickup` or `delivery`. Older exchanges may have milestones without photos. The admin `PICKED_UP` action is available for returns received without a shipper assignment.
- GET /admin/orders/{id}/shipping-label returns the private Mộc Shipping PDF for confirmed, shipping, or delivered orders. This outbound label uses the order ID for its `MV-GH-<id>` code and is available before shipper assignment. The label shows the order date, parcel contents and outstanding COD amount.
- GET /admin/exchanges?status=&page=0 returns up to 26 results, with the 26th indicating another page of 25. GET /admin/exchanges/{id} returns one exchange in the same format or 404. Both reads require the admin role. PATCH /admin/exchanges/{id} accepts `{status,note}` and returns 204. A pending request can move to `APPROVED`, which reserves the selected replacements, or to `REJECTED` with a reason before shipper assignment. The note is optional for approval and required for other decisions. For an approved request, `PICKED_UP` records pickup and `INSPECTED` confirms receipt and inspection after pickup. After inspection, `REJECTED` releases reserved stock.
- PUT /admin/exchanges/{id}/replacement-delivery accepts `{shipperId,date?,reason?}` after inspection and before delivery. The first assignment defaults to 1–2 days for HCM and 3–4 days for other or unknown zones according to the original checkout, counted from the assignment date in Vietnam. An explicit date sets a single expected day. Later assignments with no date preserve the schedule. A subsequent date change requires a reason and saves a revised estimate. New dates must be today or later in Vietnam. Exchange responses expose `replacementDefaultEta` with `etaFrom,promisedDate` before assignment and `replacementSchedule` with `shipperId,shipperName,etaFrom,promisedDate,revisedEta,revisionReason,deliveredAt` once assigned. GET /shipper/exchange-deliveries?page=0 lists the assigned shipper's pending deliveries with `id,orderId,recipient,phone,address,etaFrom,promisedDate,revisedEta` and the same 25-row pagination. POST /shipper/exchange-deliveries/{id}/complete lets that shipper confirm delivery and move the exchange to `COMPLETED`. The existing reservation remains deducted.
- GET /orders/{id}/after-sale returns `order`, existing `reviews`, and `reviewProducts` with `productId,productName` for products the customer can review. The list includes replacements from completed exchanges and original products with units remaining after the exchange. POST /orders/{id}/reviews accepts `{productId,rating,content}` for those products in delivered orders owned by the customer, with one review per order and product. GET /products/{id}/verified-reviews returns only visible verified reviews.

## Store administration

All endpoints require ADMIN.

- GET /admin/stock-receipts?page=0 lists receipt summaries, with the 26th record indicating another page. GET /admin/stock-receipts/{id} returns `{summary,items}`. A summary contains `id,source,note,createdAt,createdBy,lineCount,quantity` and optionally `supplierId,supplierName`. Older receipts may lack supplier information and can have source `CSV`. Items contain `productId,sku,productName,quantity`.
- POST /admin/stock-receipts accepts `{requestKey,supplierId,note?,items:[{productId,quantity}]}`. It accepts 1–200 distinct existing products assigned to the selected supplier, with quantities from 1 to 1,000,000. Stock increments, the supplier name, and line snapshots commit together. A repeated key for the same staff account and source returns the original receipt.
- GET /admin/customers?q=&page=0 lists `{id,name,email,enabled,orderCount,lastOrderAt?}`. PATCH /admin/customers/{id} accepts `{enabled}` and returns 204. Disabling an account revokes sessions and blocks sign-in.
- GET /admin/reviews?filter=all&page=0 lists `{orderId,productId,productName?,customerName,rating,content,visible,createdAt}`. Filters are `all`, `visible`, and `hidden`. PATCH /admin/reviews/{orderId}/{productId} accepts `{visible}` and returns 204. Customer and review lists use the same 25-row pagination as exchanges.
- GET /admin/reports?from=YYYY-MM-DD&to=YYYY-MM-DD returns `{orders,dailySales,lowStock}`. The inclusive range spans up to 366 Vietnam calendar days. `orders` groups by status and creation date range as `{status,count}[]`. `dailySales` uses payment date and excludes cancelled orders, returning gross collected order totals as `{date,paidOrders,amount}[]`. `lowStock` lists up to 25 active products with current stock from 0 to 5 as `{productId,sku,name,stock}[]`.

## Shipper

- GET /shipper/deliveries returns the signed-in shipper’s assigned orders. Each order includes `items` with purchased product names and quantities and optional catalog image metadata.
- `promisedDate` is the last committed delivery day in Vietnam time. `revisedEta` is an updated estimate when available.
- POST /shipper/deliveries/{id}/failed accepts `{kind,reason?,redeliveryDate?}` from the assigned shipper for an order out for delivery. `SHIPPER_UNABLE` requires a reason. `SHIPPER_ACCIDENT` flags the order for reassignment to a different enabled shipper via PUT /admin/orders/{id}/delivery. Older reason-only requests remain supported for reporting a failed attempt.
- `CUSTOMER_RESCHEDULED` requires `redeliveryDate` in `YYYY-MM-DD` from today in Vietnam onward. The same shipper can start the next attempt on or after that date. The original commitment stays in `promisedDate`. Delivery views include optional `failureKind,redeliveryDate`.
- `CUSTOMER_UNREACHABLE` cancels the order, restores stock and releases its redeemed voucher. A paid SePay VA order queues one idempotent refund per verified receipt in the cancellation transaction. The worker submits the refunds after commit and confirms their results with SePay. Older payments without VA receipts and provider rejections require payment reconciliation.
- Signed-in and guest order reads include optional `deliveryReassigned,redeliveryDate,cancellationReason,refundStatus`. `cancellationReason` is `CUSTOMER_UNREACHABLE` for this cancellation path and the refund status is `PENDING`, `REFUNDED` or `REVIEW` for paid transfers. The storefront displays updates in the order list and details.

GET /health → `{status:UP}` (process liveness only).
