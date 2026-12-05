export type CatalogOption = { id: number; name: string; active: boolean };

export type Advertisement = {
  id: number;
  productId: number;
  name: string;
  sku: string;
  category: string;
  bottle: string;
  imageUrl?: string | null;
  advertisedPrice: number;
  sellingPrice: number;
  endsAt: string;
};

export type AdminAdvertisement = {
  id: number;
  productId: number;
  productName: string;
  sku: string;
  advertisedPrice: number;
  startsAt: string;
  endsAt: string;
  status: "UPCOMING" | "ACTIVE" | "EXPIRED" | "HIDDEN";
};

export type ExchangeStatus = "REQUESTED" | "APPROVED" | "REJECTED" | "COMPLETED" | "CANCELLED";
export type ExchangeProductImage = { sku?: string | null; imageUrl?: string | null };
export type ExchangeLine = {
  productId: number;
  productName: string;
  quantity: number;
  sourceExchangeId?: number | null;
  replacementProductId?: number | null;
  replacementProductName?: string | null;
  replacementUnitPrice?: number | null;
  secondReplacementProductId?: number | null;
  secondReplacementProductName?: string | null;
  secondReplacementUnitPrice?: number | null;
  originalImage?: ExchangeProductImage | null;
  replacementImage?: ExchangeProductImage | null;
  secondReplacementImage?: ExchangeProductImage | null;
};
export type ExchangeReplacement = {
  id: number;
  name: string;
  price: number;
  stock: number;
  sku?: string | null;
  imageUrl?: string | null;
};
export type Exchange = {
  id: number;
  orderId: number;
  status: ExchangeStatus;
  reason: string;
  contact?: ExchangeContact | null;
  decisionNote?: string | null;
  completionNote?: string | null;
  requestedAt: string;
  returnPickedUpAt?: string | null;
  returnInspectedAt?: string | null;
  returnShipperId?: number | null;
  returnShipperName?: string | null;
  returnPickupDate?: string | null;
  hasPickupPhoto?: boolean;
  hasDeliveryPhoto?: boolean;
  replacementDefaultEta?: { etaFrom: string; promisedDate: string } | null;
  replacementSchedule?: {
    shipperId: number;
    shipperName: string;
    etaFrom?: string | null;
    promisedDate: string;
    revisedEta?: string | null;
    revisionReason?: string | null;
    deliveredAt?: string | null;
  } | null;
  lines: ExchangeLine[];
  evidence: { id: number; mediaType: string }[];
};
export type ExchangePickup = {
  id: number;
  orderId: number;
  recipient: string;
  phone: string;
  address: string;
  returnPickupDate?: string | null;
};
export type ExchangeDelivery = Omit<ExchangePickup, "returnPickupDate"> & {
  etaFrom?: string | null;
  promisedDate: string;
  revisedEta?: string | null;
};
export type ExchangeState = {
  requests: Exchange[];
  eligibleItems: (Pick<ExchangeLine, "productId" | "productName" | "quantity" | "sourceExchangeId"> & {
    unitPrice?: number;
    exchangeDeadline?: string | null;
  })[];
  replacements?: ExchangeReplacement[];
  exchangeDeadline?: string | null;
  exchangeExpired?: boolean;
  exchangeWindowDays?: number;
  exchangeWindowMinutes?: number | null;
};
export type ReviewProduct = {
  productId: number;
  productName: string;
};

export type VerifiedProductReview = { rating: number; content: string; created_at: string };
export type ProductReviewSummary = { count: number; average?: number | null };

export type AfterSaleState = {
  order: Order;
  reviews: { product_id: number; rating: number; content: string }[];
  reviewProducts?: ReviewProduct[];
};

export type StockReceiptSummary = {
  id: number;
  source: "MANUAL" | "CSV";
  note: string;
  createdAt: string;
  createdBy: string;
  lineCount: number;
  quantity: number;
  supplierId?: number | null;
  supplierName?: string | null;
};
export type StockReceipt = {
  summary: StockReceiptSummary;
  items: { productId: number; sku: string; productName: string; quantity: number }[];
};

export type AdminCustomer = {
  id: number;
  name: string;
  email: string;
  enabled: boolean;
  orderCount: number;
  lastOrderAt?: string | null;
};
export type AdminReview = {
  orderId: number;
  productId: number;
  productName?: string | null;
  customerName: string;
  rating: number;
  content: string;
  visible: boolean;
  createdAt: string;
};
export type AdminReport = {
  orders: { status: string; count: number }[];
  dailySales: { date: string; paidOrders: number; amount: number }[];
  lowStock: { productId: number; sku: string; name: string; stock: number }[];
};

export type SepayVaStatus = {
  available: boolean;
  remote_id?: string | null;
  qr_url?: string | null;
  va_number?: string | null;
  bank_name?: string | null;
  account_name?: string | null;
  amount?: number;
  paid_amount?: number;
  last_error?: string | null;
  orderStatus?: string;
};

export type SkinType = "dry" | "oily" | "normal" | "combination";
export function isSkinType(value: unknown): value is SkinType {
  return value === "dry" || value === "oily" || value === "normal" || value === "combination";
}

export type SkinPhotoIssue =
  | "low_resolution"
  | "too_dark"
  | "too_bright"
  | "face_not_visible"
  | "multiple_faces"
  | "center_face"
  | "move_closer"
  | "move_back"
  | "blurred"
  | "face_forward";

export type SkinPhotoQuality = { status: "ready" | SkinPhotoIssue };

export type SkinPhotoPrediction =
  | { status: "inconclusive" }
  | { status: SkinPhotoIssue }
  | { status: "ready"; prediction: SkinType; scores: Partial<Record<SkinType, number>> };

export type User = {
  id: number;
  email: string;
  name: string;
  role: "ADMIN" | "CUSTOMER" | "SHIPPER";
};
export type Supplier = { id: number; name: string };

export type Product = {
  id: number;
  sku: string;
  name: string;
  categoryId: number;
  category: string;
  description: string;
  price: number;
  stock: number;
  skins: string;
  needs?: string;
  ingredients: string;
  bottle: string;
  active: boolean;
  supplier?: Supplier | null;
  imageUrl?: string | null;
  descriptionFormat?: "plain" | "html";
  galleryImageUrls?: string[] | null;
  reviewSummary?: ProductReviewSummary | null;
};
export type CatalogCard = Pick<Product, "id" | "sku" | "name" | "category" | "description" | "price" | "stock" | "bottle" | "imageUrl" | "descriptionFormat" | "galleryImageUrls" | "reviewSummary">;
export type OrderPayment = {
  method: "COD" | "SEPAY";
  status: "UNPAID" | "PAID";
  paidAt: string | null;
  transactionRef: string | null;
};
export type ProductPage<T = Product> = {
  items: T[];
  total: number;
  page: number;
  size: number;
};
export type Profile = {
  skin: string;
  budget: number;
  avoid: string;
  categoryId?: number | null;
};

export type Match = { product: Product; score: number; reasons: string[] };
export type Order = {
  id: number;
  recipient: string;
  phone: string;
  address: string;
  total: number;
  status: string;
  createdAt: string;
  payment: OrderPayment;
  items: {
    productId: number;
    productName: string;
    unitPrice: number;
    quantity: number;
    sku?: string | null;
    imageUrl?: string | null;
  }[];
  customerReceivedAt?: string;
  receiveDeadline?: string;
  receivedAutomatically?: boolean;
  paymentExpiresAt?: string;
  redeliveryDate?: string | null;
  deliveryReassigned?: boolean;
  cancellationReason?: "CUSTOMER_UNREACHABLE" | null;
  refundStatus?: "PENDING" | "REFUNDED" | "REVIEW" | null;
};
export type DeliveryFailureKind = "SHIPPER_UNABLE" | "SHIPPER_ACCIDENT" | "CUSTOMER_RESCHEDULED" | "CUSTOMER_UNREACHABLE";
export type CartLine = { productId: number; quantity: number };
export type CheckoutShipping = {
  recipient: string;
  phone: string;
  address: string;
  deliveryZone: "HCM" | "OTHER";
};
export type ExchangeContact = Pick<CheckoutShipping, "recipient" | "phone" | "address">;
