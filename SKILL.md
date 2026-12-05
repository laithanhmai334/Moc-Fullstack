---
name: moc-storefront-ux
description: Refine Mộc storefront and order interfaces using existing Vietnamese copy, catalog imagery, and product workflows. Use for customer or staff UI/UX changes that affect browsing, cart, checkout, orders, or delivery.
---

# Refine the Mộc storefront

1. Use [Impeccable](https://github.com/pbakaus/impeccable) for the requested UI surface. Use its Operate guidance for order history, order detail, and staff queues. Review the existing route, neighboring components, and styles before changing them.
2. Preserve the storefront’s existing visual identity. On order screens, make the order ID, status, product identity, and total easy to find. Keep Vietnamese labels and reuse catalog imagery at a compact, stable aspect ratio.
3. Use the fields returned by the authorized order API. Display the stored name, quantity, and price. Resolve images from the catalog URL or the existing SKU asset map. Allow missing or failed images without hiding product text. Keep previews bounded and load thumbnails lazily.
4. Verify representative desktop and phone widths. Check long names, keyboard focus, empty and error states, an order with several lines, and an older order with missing image metadata. Confirm ownership checks and prices still come from the API.

[Architecture](docs/ARCHITECTURE.md) · [API contract](docs/API.md) · [Local setup](README.md)
