export type CatalogOption = { id: number; name: string; active: boolean };

export type Advertisement = {
  id: number;
  productId: number;
  name: string;
  sku: string;
  category: string;
  bottle: string;
  imageUrl?: string | null;
  listPrice: number;
  discountPercent: number;
  sellingPrice: number;
  endsAt: string;
};

export type AdminAdvertisement = {
  id: number;
  productId: number;
  productName: string;
  sku: string;
  sellingPrice: number;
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
  replacementQuantity?: number | null;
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
  rejectedReturnStatus?: "AWAITING_RETURN_TO_CUSTOMER" | "RETURNED_TO_CUSTOMER" | null;
  pickupFailureNote?: string | null;
  replacementFailureNote?: string | null;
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
  returnPickedUpAt?: string | null;
};
export type ExchangeDelivery = Omit<ExchangePickup, "returnPickupDate" | "returnPickedUpAt"> & {
  etaFrom?: string | null;
  promisedDate: string;
  revisedEta?: string | null;
  deliveredAt?: string | null;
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
export type ShipperExchange = {
  failureNote?: string | null;
  id: number;
  orderId: number;
  task: "pickup" | "delivery";
  status: ExchangeStatus;
  actionable: boolean;
  completedAt?: string | null;
  contact: ExchangeContact;
  returnPickupDate?: string | null;
  etaFrom?: string | null;
  promisedDate?: string | null;
  revisedEta?: string | null;
  lines: ExchangeLine[];
};
export type ShipperOriginalOrder = Pick<Order, "id" | "status" | "createdAt" | "total" | "items">;
export type ExchangeRequestItem = {
  productId: number;
  quantity: number;
  sourceExchangeId?: number;
  replacementProductId?: number;
  secondReplacementProductId?: number;
};
export type ExchangeRequest = {
  items: ExchangeRequestItem[];
  combinedReplacementProductId?: number;
  reason: string;
  contact: ExchangeContact;
};
export type ReviewProduct = {
  productId: number;
  productName: string;
};

export type VerifiedProductReview = {
  rating: number;
  content: string;
  created_at: string;
  reviewer_name?: string | null;
};
export type ProductReviewEligibility = { orderId: number | null };
export type ProductReviewSummary = { count: number; average?: number | null };

export type AfterSaleState = {
  order: Order;
  reviews: { product_id: number; rating: number; content: string; visible?: boolean }[];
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
  items: {
    productId: number;
    sku: string;
    productName: string;
    quantity: number;
    code?: string | null;
    made?: string | null;
    expiry?: string | null;
  }[];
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
  moderationStatus?: "PENDING" | "AUTO_APPROVED" | "FLAGGED" | "CHECK_UNAVAILABLE" | "STAFF_APPROVED" | "STAFF_HIDDEN" | null;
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
  refundedAmount?: number | null;
  externalRefundDue?: number | null;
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
  reconciliationEnabled?: boolean;
  reconciliationPending?: boolean;
};

export type CodHandoverStatus = "PENDING" | "SUBMITTED" | "DISCREPANCY" | "RECEIVED" | "ADJUSTED";

export type CodPolicy = {
  limitHours: number;
  limitAmount: number;
  remindHours: number;
  warnHours: number;
  warnAmount: number;
  escalateHours: number;
  reviewHours: number;
  discrepancyHours: number;
};

export type CodLimitStatus = {
  shipperId: number;
  name: string;
  custom: boolean;
  policy: CodPolicy;
  balance: number;
  awaiting: number;
  oldestMinutes: number;
  orderId: number | null;
  timeBlocked: boolean;
  amountBlocked: boolean;
};

export type CodOverview = { defaults: CodPolicy; shippers: CodLimitStatus[] };

export type CodHandover = {
  expectedAmount: number;
  revision: number;
  status: CodHandoverStatus;
  history: {
    revision: number;
    status: Exclude<CodHandoverStatus, "PENDING">;
    amount: number;
    note: string;
    actorId: number;
    recordedAt: string;
  }[];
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
  role: "ADMIN" | "CUSTOMER" | "SHIPPER" | "EMPLOYEE";
  eligible?: boolean;
};

export type StaffSummary = Pick<User, "id" | "name" | "email"> & {
  role: "SHIPPER" | "EMPLOYEE";
  status: "MISSING" | "PENDING" | "APPROVED" | "RETURNED";
  leaveRequests: number;
};
export type EmployeeCandidate = Pick<User, "id" | "name" | "email">;
export type EmployeeAccount = EmployeeCandidate & {
  enabled?: boolean;
  status?: StaffSummary["status"];
  position?: string | null;
  citizenIdLast4?: string | null;
};
export type StaffExit = Pick<StaffSummary, "id" | "name" | "role"> & {
  endedAt: string;
  admin: string;
};
export type StaffDetails = {
  birthDate: string;
  citizenId: string;
  taxCode: string;
  bankName: string;
  bankAccount: string;
  accountHolder: string;
  position: string;
  accessNote?: string;
};
export type StaffShift = {
  id: number;
  date: string;
  starts: string;
  ends: string;
  note?: string;
  clockIn?: string | null;
  clockOut?: string | null;
  lateMinutes: number;
  workedMinutes?: number | null;
  leaveStatus?: "PENDING" | "APPROVED" | "REJECTED" | null;
  leaveReason?: string | null;
  addedBy?: string | null;
};
export type PayrollBank = { code: string; shortName: string; name: string };

export type StaffProfile = {
  user: StaffSummary;
  revision: number;
  details?: StaffDetails | null;
  feedback?: string | null;
  submittedAt?: string | null;
  reviewedAt?: string | null;
  shifts: StaffShift[];
};
export type ParcelCustody = {
  custody?: "AT_WAREHOUSE" | "WITH_SHIPPER" | "RETURN_REQUESTED" | "RETURN_PENDING" | "TRANSFER_PENDING" | "DELIVERED" | "LOST" | "DAMAGED" | null;
  parcelRevision?: number;
  dueAt?: string | null;
  alertStage?: number;
  explained?: boolean;
  released?: boolean;
  accepted?: boolean;
};
export type ParcelMeeting = {
  location?: string | null; at?: string | null; confirmed?: boolean; changeNote?: string | null;
};
export type IncomingParcel = {
  orderId: number; revision: number; from: string; note: string; released: boolean; accepted: boolean;
  meeting?: ParcelMeeting | null;
};
export type ParcelHistory = {
  id: number; action: string; actor: string; holder: string; target?: string | null;
  note: string; photo: boolean; at: string;
};
export type ShipperOptions = {
  from: string;
  to: string;
  shippers: (Pick<User, "id" | "name" | "email"> & { hours: string; codBlocked?: boolean })[];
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
  listPrice?: number;
  costPrice?: number | null;
  discountPercent?: number;
  discountStartsAt?: string | null;
  discountEndsAt?: string | null;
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
export type CatalogCard = Pick<Product, "id" | "sku" | "name" | "category" | "description" | "price" | "listPrice" | "discountPercent" | "stock" | "bottle" | "imageUrl" | "descriptionFormat" | "galleryImageUrls" | "reviewSummary">;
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
    returnedGood?: number | null;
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
  cancellationReason?: "CUSTOMER_UNREACHABLE" | "STORE_CANCELLED" | "PAYMENT_EXPIRED" | "CUSTOMER_CANCELLED_PICKUP" | "PAYMENT_REPORT_REJECTED" | null;
  stockReturnStatus?: "RETURN_IN_TRANSIT" | "RETURN_RECEIVED" | null;
  paymentReviewStatus?: "NEEDS_REVIEW" | "VERIFYING" | "PARTIAL" | null;
  refundStatus?: "PENDING" | "REFUNDED" | "REVIEW" | null;
  actionStatus?: "STORE_PROCESSING" | "REPLACEMENT_ASSIGNMENT" | "REASSIGNMENT" | "PICKUP_ASSIGNMENT" | "STOCK_RETURN" | "DISPUTE_REVIEW" | null;
  codHandoverStatus?: CodHandoverStatus | null;
  deliveryStatus?: "ASSIGNED" | "OUT_FOR_DELIVERY" | "FAILED" | "DELIVERED" | null;
  disputeStatus?: Exclude<OrderDisputeKind, "DELIVERY_FAULT"> | null;
};

export type FaultRole = "CUSTOMER" | "SHIPPER" | "EMPLOYEE";
export type FaultSeverity = "MINOR" | "MAJOR" | "CRITICAL";
export type PendingFault = {
  id: number; orderId: number; role: FaultRole; name?: string | null;
  incident?: string | null; note: string; createdAt: string;
};
export type Fault = Omit<PendingFault, "incident"> & {
  userId?: number | null; severity?: FaultSeverity; appealNote?: string | null;
  appealResult?: string | null; revokeNote?: string | null; revokedAt?: string | null;
};
export type FaultSummary = {
  userId: number; name: string; role: FaultRole; total: number; recent: number;
  minor: number; major: number; critical: number;
};
export type FaultHistory = { items: Fault[]; recent: number; warning: boolean; codBlocked: boolean };
export type PaymentOptions = { sepayEnabled: boolean; bankTransferEnabled?: boolean; codBlocked?: boolean };

export type OrderDisputeKind = "PAYMENT" | "REFUND" | "NOT_RECEIVED" | "DELIVERY_FAULT";
export type OrderDispute = {
  id: number;
  kind: OrderDisputeKind;
  state: "OPEN" | "BANK_DETAILS" | "MANUAL_REFUND" | "APPROVED" | "REJECTED" | "REFUNDED";
  note: string;
  decisionNote?: string | null;
  createdAt: string;
  bankName?: string | null;
  accountNumber?: string | null;
  accountName?: string | null;
  refundDue?: number | null;
  faultRole?: FaultRole | null;
  incident?: string | null;
  subjectName?: string | null;
  evidence: { id: number; source: "CUSTOMER" | "STAFF" | "DECISION" | "DELIVERY"; note: string; hasPhoto: boolean }[];
};

export type NotificationCategory = "ORDER" | "REVIEW" | "PAYROLL";

export type OrderNotification = {
  id: number;
  orderId: number | null;
  payrollMonth?: string | null;
  exchangeId: number | null;
  category: NotificationCategory;
  kind: string;
  createdAt: string;
  read: boolean;
};

export type NotificationInbox = {
  items: OrderNotification[];
  unread: number;
  nextBefore: number | null;
  unreadByCategory: Partial<Record<NotificationCategory, number>>;
};
export type DeliveryFailureKind = "SHIPPER_PICKUP_UNABLE" | "SHIPPER_UNABLE" | "SHIPPER_ACCIDENT" | "CUSTOMER_RESCHEDULED" | "CUSTOMER_UNREACHABLE" | "CUSTOMER_REFUSED";

export type PayrollTerms = {
  mode: "FIXED" | "MONTHLY" | "DAILY" | "HOURLY";
  pickupRate: number; replacementRate: number; overtimeRate: number; approvedMinutes: number;
  kpiBonus: number; allowance: number; paidLeave: boolean; note?: string | null;
};
export type ShipperPayroll = {
  terms?: PayrollTerms;
  breakdown?: {
    days: number; regularMinutes: number; lateMinutes: number; absences: number;
    extraMinutes: number; pending: number; timePay: number; overtimePay: number;
  };
  shipperId: number;
  shipperName: string;
  role?: "SHIPPER" | "EMPLOYEE";
  fingerprint?: string;
  month: string;
  deliveryCount: number;
  basePay: number;
  perDeliveryPay: number;
  totalPay: number;
  qualityBudget?: number;
  qualityBonus?: number;
  faultCount?: number;
  reductionPercent?: number;
  revision: number;
  paidAt?: string | null;
};
export type CartLine = { productId: number; quantity: number };

export type PurchaseRegister = {
  partners: { id: number; name: string; phone?: string; email?: string; address?: string; contact: string; }[];
  orders: { id: number; supplierId?: number; supplier: string; dueDate: string; cancelled: boolean; receiptId?: number | null; total: number; paid: number }[];
  lines: { purchaseId: number; productId: number; name: string; quantity: number; unitCost: number }[];
  payments: { purchase: number; reference: string; recorded: string; amount: number }[];
};
export type StockBin = { productId: number; sku: string; name: string; lotId?: number | null; code?: string | null;
  made?: string | null; expiry?: string | null; quantity: number; nextDate?: string | null; receiptId?: number | null };
export type StockRegister = { rows: StockBin[]; history: {sku:string;code?:string|null;expected:number;actual:number;note:string;staff:string;recorded:string}[] };
export type Campaign = { code:string; name:string; starts:string; ends:string; percent:boolean; value:number;
  minimum:number; ceiling:number; quota:number; used:number; enabled:boolean };
export type MonthlyFinance = { sales:number; costs:number; wages:number; unpaidWages:number; expenses:number; net:number;
  payable:number; overdue:number; codDue:number; estimatedLines:number;
  entries:{id:number;incurred:string;category:string;amount:number;note:string}[] };
export type CheckoutShipping = {
  recipient: string;
  phone: string;
  address: string;
  deliveryZone: "HCM" | "OTHER";
};
export type ExchangeContact = Pick<CheckoutShipping, "recipient" | "phone" | "address">;

export type StaffReport = {
  sales: { actor: number; name: string; confirmed: number; delivered: number; revenue: number }[];
  entries: { id: number; at: string; actor: number; name: string; role: string;
    action: "CONFIRM" | "CANCEL" | "PRICE"; target: number; detail: string }[];
  more: boolean;
};
