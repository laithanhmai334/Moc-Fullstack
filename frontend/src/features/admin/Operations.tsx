"use client";

import { AdminProducts } from "./AdminProducts";
import Link from "next/link";
import {
  useEffect,
  useRef,
  useState,
  type FormEvent,
  type ReactNode,
} from "react";
import { DashboardTable } from "@/components/layout/DashboardTable";
import { api, json, message, money } from "@/lib/api";
import { useStore } from "@/providers/StoreProvider";
import type {
  Campaign,
  MonthlyFinance,
  Product,
  PurchaseRegister,
  StockBin,
  StockRegister,
} from "@/types";
import { adminSections } from "./admin-navigation";
import styles from "./operations.module.css";

type Tab = "inventory" | "purchases" | "promotions" | "finance";
type Data = StockRegister | PurchaseRegister | Campaign[] | MonthlyFinance;
type Submit = (
  event: FormEvent<HTMLFormElement>,
  path: string,
  body: object,
  method?: string,
) => void;

const localDate = (days = 0) =>
  new Intl.DateTimeFormat("sv-SE", { timeZone: "Asia/Ho_Chi_Minh" }).format(
    Date.now() + days * 86400000,
  );
const date = (s: string) => s.slice(0, 10).split("-").reverse().join("/");
const fields = (e: FormEvent<HTMLFormElement>) =>
  Object.fromEntries(new FormData(e.currentTarget)) as Record<string, string>;

export function Operations({ tab, productId }: { tab: Tab; productId?: string }) {
  const { user } = useStore();
  const [month, setMonth] = useState(localDate().slice(0, 7));
  const [data, setData] = useState<Data>();
  const [products, setProducts] = useState<Product[]>([]);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const [busy, setBusy] = useState(false);
  const [version, refresh] = useState(0);
  const pending = useRef(false);
  const retry = useRef<{ text: string; id: string } | null>(null);
  const allowed =
    user?.role === "ADMIN" ||
    (tab === "inventory" && user?.role === "EMPLOYEE");
  const endpoint =
    "/admin/" + tab + (tab === "finance" ? "?month=" + month : "");
  useEffect(() => {
    if (!allowed || !month) return;
    const request = new AbortController();
    const options = { signal: request.signal };
    setError("");
    Promise.all([
      api<Data>(endpoint, options),
      tab === "purchases"
        ? api<Product[]>("/admin/products", options)
        : Promise.resolve([]),
    ])
      .then(([result, catalog]) => {
        if (!request.signal.aborted) {
          setData(result);
          setProducts(catalog);
        }
      })
      .catch((err) => {
        if (!request.signal.aborted) setError(message(err));
      });
    return () => request.abort();
  }, [endpoint, version, allowed, tab, month]);
  const submit: Submit = async (event, path, body, method = "POST") => {
    event.preventDefault();
    if (pending.current) return;
    pending.current = true;
    setBusy(true);
    setError("");
    setNotice("");
    try {
      const text = JSON.stringify([path, body]);
      if (retry.current?.text !== text)
        retry.current = { text, id: crypto.randomUUID() };
      const payload = [
        "purchases",
        "inventory/lots",
        "finance/expenses",
      ].includes(path)
        ? { ...body, requestKey: retry.current.id }
        : body;
      await api("/admin/" + path, json(method, payload));
      retry.current = null;
      setNotice("Đã lưu thay đổi.");
      setData(undefined);
      refresh((v) => v + 1);
    } catch (err) {
      setError(message(err));
    } finally {
      pending.current = false;
      setBusy(false);
    }
  };
  if (!allowed) return <p role="alert">Mục này dành cho quản trị viên.</p>;
  return (
    <section className={"dashboard-section " + styles.root}>
      <div className="dashboard-toolbar">
        <h2>{adminSections[tab].label}</h2>
        {tab === "finance" && (
          <label>
            Tháng báo cáo
            <input
              type="month"
              min="2000-01"
              max={localDate().slice(0,7)}
              required
              value={month}
              disabled={busy}
              onChange={(e) => {
                if (e.target.value) {
                  setMonth(e.target.value);
                  setData(undefined);
                  setNotice("");
                }
              }}
            />
          </label>
        )}
        <button
          className="chip"
          disabled={busy}
          onClick={() => {
            setData(undefined);
            setNotice("");
            refresh((v) => v + 1);
          }}
        >
          Tải lại
        </button>
      </div>
      {error && (
        <p className={"error " + styles.alert} role="alert">
          {error}
        </p>
      )}
      {notice && <p role="status">{notice}</p>}
      {!data && !error && <p role="status">Đang tải…</p>}
      <fieldset disabled={busy}>
        {data && tab === "finance" && (
          <Finance
            data={data as MonthlyFinance}
            month={month}
            submit={submit}
          />
        )}
        {data && tab === "promotions" && (
          <Promotions rows={data as Campaign[]} submit={submit} />
        )}
        {data && tab === "purchases" && (
          <Purchases
            initialProduct={products.find((product) => String(product.id) === productId)}
            data={data as PurchaseRegister}
            products={products}
            addProduct={(product) => setProducts((rows) => [product, ...rows])}
            submit={submit}
          />
        )}
        {data && tab === "inventory" && (
          <Warehouse data={data as StockRegister} submit={submit} />
        )}
      </fieldset>
    </section>
  );
}

function Stats({ items }: { items: [string, number][] }) {
  return (
    <dl className={styles.stats}>
      {items.map(([label, value]) => (
        <div key={label}>
          <dt>{label}</dt>
          <dd>{money(value)}</dd>
        </div>
      ))}
    </dl>
  );
}

function Grid({
  title,
  columns,
  children,
}: {
  title: string;
  columns: string[];
  children: ReactNode[];
}) {
  return (
    <>
      {children.length ? (
        <DashboardTable label={title} columns={columns} wide>
          {children}
        </DashboardTable>
      ) : (
        <p>Chưa có dữ liệu cho mục này.</p>
      )}
    </>
  );
}

function Finance({
  data: d,
  submit,
  month,
}: {
  data: MonthlyFinance;
  submit: Submit;
  month: string;
}) {
  return (
    <>
      <Stats
        items={[
          ["Doanh thu đã giao", d.sales],
          ["Giá vốn", d.costs],
          ["Lương đã lập", d.wages],
          ["Chi phí vận hành", d.expenses],
          ["Lợi nhuận ròng ước tính", d.net],
        ]}
      />
      <p>
        Doanh thu sau giảm giá trừ giá vốn, lương đã lập và chi phí đã ghi.{" "}
        {d.estimatedLines > 0 &&
          "Có " + d.estimatedLines + " dòng đơn cũ dùng giá vốn hiện tại."}
      </p>
      <h3>Công nợ</h3>
      <Stats
        items={[
          ["Phải trả nhà cung cấp hiện tại", d.payable],
          ["Trong đó quá hạn", d.overdue],
          ["COD còn phải thu hiện tại", d.codDue],
          ["Lương chưa trả trong kỳ", d.unpaidWages],
        ]}
      />
      <div className="dashboard-toolbar">
        <Link className="chip" href="/admin?tab=purchases">
          Đối chiếu đơn mua
        </Link>
        <Link className="chip" href="/admin/shipper-payroll">
          Bảng lương nhân viên & shipper
        </Link>
      </div>
      <h3>Chi phí vận hành</h3>
      <p>
        Chỉ nhập chi phí ngoài giá vốn và lương, ví dụ tiền thuê, điện nước,
        quảng cáo hoặc thuế.
      </p>
      <form
        className={styles.form}
        onSubmit={(e) => {
          const f = fields(e);
          submit(e, "finance/expenses", { ...f, amount: +f.amount });
        }}
      >
        <label>
          Ngày chi
          <input
            required
            type="date"
            name="incurred"
            min={month + "-01"}
            max={
              month +
              "-" +
              new Date(+month.slice(0, 4), +month.slice(5), 0).getDate()
            }
            defaultValue={
              localDate().startsWith(month) ? localDate() : month + "-01"
            }
          />
        </label>
        <label>
          Khoản chi
          <input name="category" required maxLength={100} />
        </label>
        <label>
          Số tiền (₫)
          <input
            name="amount"
            required
            type="number"
            min="1"
            max="1000000000000"
          />
        </label>
        <label>
          Ghi chú
          <input name="note" maxLength={500} />
        </label>
        <button className="primary">Ghi chi phí</button>
      </form>
      <Grid
        title="Chi phí"
        columns={["Ngày", "Khoản chi", "Số tiền", "Ghi chú"]}
      >
        {d.entries.map((x) => (
          <tr key={x.id}>
            <td>{date(x.incurred)}</td>
            <th>{x.category}</th>
            <td>{money(x.amount)}</td>
            <td>{x.note}</td>
          </tr>
        ))}
      </Grid>
    </>
  );
}

function Promotions({ rows, submit }: { rows: Campaign[]; submit: Submit }) {
  const [percent, setPercent] = useState(true);
  return (
    <>
      <form
        className={styles.form}
        onSubmit={(e) => {
          const f = fields(e);
          submit(e, "promotions", {
            ...f,
            percent,
            value: +f.value,
            minimum: +f.minimum,
            quota: +f.quota,
            ceiling: +f.ceiling,
          });
        }}
      >
        <label>
          Tên chiến dịch
          <input required name="name" maxLength={120} />
        </label>
        <label>
          Mã giảm giá
          <input
            required
            name="code"
            pattern={"[a-zA-Z0-9_\\-]{3,32}"}
            placeholder="MOC15"
            maxLength={32}
          />
        </label>
        <label>
          Từ ngày
          <input
            type="date"
            name="starts"
            required
            defaultValue={localDate()}
          />
        </label>
        <label>
          Đến hết ngày
          <input
            type="date"
            name="ends"
            required
            defaultValue={localDate(30)}
          />
        </label>
        <label>
          Hình thức
          <select
            value={String(percent)}
            onChange={(e) => setPercent(e.target.value === "true")}
          >
            <option value="true">Phần trăm</option>
            <option value="false">Số tiền</option>
          </select>
        </label>
        <label>
          Mức giảm ({percent ? "%" : "₫"})
          <input
            required
            type="number"
            name="value"
            min="1"
            max={percent ? 100 : 1000000000}
          />
        </label>
        <label>
          Đơn tối thiểu (₫)
          <input
            type="number"
            name="minimum"
            defaultValue={0}
            min="0"
            required
          />
        </label>
        <label>
          Giảm tối đa (0 là không giới hạn)
          <input
            type="number"
            name="ceiling"
            defaultValue={0}
            min="0"
            required
          />
        </label>
        <label>
          Tổng lượt sử dụng
          <input type="number" name="quota" required min="1" />
        </label>
        <button className="primary">Tạo chiến dịch</button>
      </form>
      <p>
        Mỗi đơn dùng một mã hoặc một voucher giao trễ. Hạn áp dụng theo giờ Việt
        Nam.
      </p>
      <Grid
        title="Chiến dịch"
        columns={["Chiến dịch", "Hiệu lực", "Ưu đãi", "Đã dùng", "Trạng thái"]}
      >
        {rows.map((c) => (
          <tr key={c.code}>
            <th>
              {c.code}
              <small>{c.name}</small>
            </th>
            <td>
              {date(c.starts)} – {date(c.ends)}
            </td>
            <td>
              {c.percent ? c.value + "%" : money(c.value)}
              <small>
                Đơn từ {money(c.minimum)}
                {c.ceiling > 0 && " · Tối đa " + money(c.ceiling)}
              </small>
            </td>
            <td>
              {c.used}/{c.quota}
            </td>
            <td>
              {!c.enabled
                ? "Đã dừng"
                : c.ends < localDate()
                  ? "Hết hạn"
                  : c.starts > localDate()
                    ? "Sắp chạy"
                    : c.used >= c.quota
                      ? "Hết lượt"
                      : "Đang chạy"}
              <form
                onSubmit={(e) =>
                  submit(
                    e,
                    "promotions/" + c.code + "?enabled=" + !c.enabled,
                    {},
                    "PUT",
                  )
                }
              >
                <button className="chip">
                  {c.enabled ? "Tạm dừng" : "Kích hoạt"}
                </button>
              </form>
            </td>
          </tr>
        ))}
      </Grid>
    </>
  );
}

function LotFields({ id }: { id: number }) {
  return (
    <>
      <label>
        Mã lô
        <input name={"code" + id} maxLength={80} required />
      </label>
      <label>
        Ngày sản xuất
        <input name={"made" + id} type="date" max={localDate()} required />
      </label>
      <label>
        Hạn sử dụng
        <input name={"expiry" + id} type="date" min={localDate()} required />
      </label>
    </>
  );
}
const lotFields = (f: Record<string, string>, id: number) => ({
  productId: id,
  code: f["code" + id],
  made: f["made" + id],
  expiry: f["expiry" + id],
});

type Partner = PurchaseRegister["partners"][number];

function PartnerContact({ partner: { phone, email, address, contact } }: { partner: Partner }) {
  if (!phone && !email && !address && !contact) return <>Chưa cập nhật</>;
  return (
    <>
      {phone && <div><a className={styles.contact} href={"tel:" + phone.replace(/[^+\d]/g, "")}>{phone}</a></div>}
      {email && <div><a className={styles.contact} href={"mailto:" + email}>{email}</a></div>}
      {address && <div>{address}</div>}
      {contact && <small>Ghi chú: {contact}</small>}
    </>
  );
}

function PartnerForm({ partner, partners, edit, setEdit, submit }: {
  partner?: Partner;
  partners: Partner[];
  edit: string;
  setEdit: (id: string) => void;
  submit: Submit;
}) {
  const [phone, setPhone] = useState(partner?.phone ?? "");
  const [email, setEmail] = useState(partner?.email ?? "");
  return (
    <form
      onSubmit={(e) =>
        submit(e, partner ? "partners/" + edit : "partners", fields(e), partner ? "PUT" : "POST")
      }
    >
      <p>Cần ít nhất điện thoại hoặc email. Địa chỉ và ghi chú có thể bỏ trống.</p>
      <div className={styles.form}>
        <label>
          Nhà cung cấp
          <select value={edit} onChange={(e) => setEdit(e.target.value)}>
            <option value="">Thêm mới</option>
            {partners.map((p) => (
              <option key={p.id} value={p.id}>
                {p.name}
              </option>
            ))}
          </select>
        </label>
        <label>
          Tên nhà cung cấp
          <input name="name" maxLength={150} required defaultValue={partner?.name} />
        </label>
        <label>
          Điện thoại
          <input name="phone" type="tel" maxLength={20} required={!email.trim()}
            pattern="\s*(?=(?:[^0-9]*[0-9]){8,15}[^0-9]*$)[+0-9 \(\).\-]{8,20}\s*"
            title="Từ 8 đến 15 chữ số, ví dụ 0901 234 567 hoặc 1900 1234"
            value={phone} onChange={(e) => setPhone(e.target.value)} />
        </label>
        <label>
          Email
          <input name="email" type="email" maxLength={254} required={!phone.trim()}
            pattern="\S+@\S+\.\S+" title="Ví dụ lienhe@congty.vn"
            value={email} onChange={(e) => setEmail(e.target.value)} />
        </label>
        <label>
          Địa chỉ
          <input name="address" maxLength={300} defaultValue={partner?.address} />
        </label>
        <label>
          Ghi chú liên hệ
          <input name="contact" maxLength={200} placeholder="Người liên hệ, giờ gọi"
            defaultValue={partner?.contact} />
        </label>
        <button className="chip">
          {partner ? "Cập nhật" : "Thêm nhà cung cấp"}
        </button>
      </div>
    </form>
  );
}

function Purchases({
  initialProduct,
  data,
  products,
  addProduct,
  submit,
}: {
  initialProduct?: Product;
  data: PurchaseRegister;
  products: Product[];
  addProduct: (product: Product) => void;
  submit: Submit;
}) {
  const [supplier, select] = useState(initialProduct?.supplier ? String(initialProduct.supplier.id) : "");
  const [edit, setEdit] = useState("");
  const [lineKeys, update] = useState([1]);
  const [active, setActive] = useState<number>();
  const partner = data.partners.find((p) => p.id === Number(edit));
  const [productQuery, setProductQuery] = useState("");
  const [creating, setCreating] = useState(false);
  const searchInput = useRef<HTMLInputElement>(null);
  const currentSupplier = data.partners.find((p) => p.id === Number(supplier));
  const choices = products.filter((p) => p.supplier?.id === Number(supplier));
  const full = lineKeys.length >= 50 && lineKeys.every((k) => draft["p" + k]);
  const visible = choices.filter((p) =>
    [p.sku, p.name, p.supplier?.name].join(" ").toLowerCase().includes(productQuery.trim().toLowerCase()),
  );
  const selected = data.orders.find((o) => o.id === active);
  const lines = data.lines.filter((l) => l.purchaseId === active);
  const seller = data.partners.find((p) => p.id === selected?.supplierId);
  function openOrder(id: number, receive = false) {
    setActive(id);
    requestAnimationFrame(() => {
      const section = document.getElementById(receive ? "purchase-receipt-form" : "purchase-detail");
      section?.scrollIntoView({ block: "start" });
      if (receive) section?.querySelector("input")?.focus({ preventScroll: true });
    });
  }
  const [filter, setFilter] = useState("");
  const [draft, setDraft] = useState<Record<string, string>>(initialProduct?.supplier ? { p1: String(initialProduct.id) } : {});
  function chooseProduct(id: string, row?: number) {
    const key = row ?? lineKeys.find((k) => !draft["p" + k]) ?? Math.max(...lineKeys) + 1;
    if (!lineKeys.includes(key)) update([...lineKeys, key]);
    setDraft({ ...draft, ["p" + key]: id });
  }
  const subtotal = (k: number) =>
    Number(draft["q" + k] ?? 1) * Number(draft["c" + k] || 0);
  const total = lineKeys.reduce((sum, k) => sum + subtotal(k), 0);
  const [query, setQuery] = useState("");
  const today = localDate();
  const orders = data.orders.filter((o) => {
    if (!("#" + o.id + " " + o.supplier).toLowerCase().includes(query.trim().toLowerCase()))
      return false;
    const debt = !!o.receiptId && o.total > o.paid;
    switch (filter) {
      case "open": return !o.cancelled && !o.receiptId;
      case "debt": return debt;
      case "overdue": return debt && o.dueDate < today;
      case "paid": return !!o.receiptId && o.total === o.paid;
      case "cancelled": return o.cancelled;
      default: return true;
    }
  });
  return (
    <>
      <details>
        <summary>Danh bạ nhà cung cấp · {data.partners.length}</summary>
        <Grid title="Danh bạ nhà cung cấp" columns={["Nhà cung cấp", "Liên hệ", "Sản phẩm", "Thao tác"]}>
          {data.partners.map((p) => (
            <tr key={p.id}>
              <th scope="row">{p.name}</th>
              <td><PartnerContact partner={p} /></td>
              <td>{products.filter((item) => item.supplier?.id === p.id).length}</td>
              <td><button type="button" className="chip" onClick={() => setEdit(String(p.id))}>Chỉnh sửa</button></td>
            </tr>
          ))}
        </Grid>
        <PartnerForm key={edit} partner={partner} partners={data.partners} edit={edit} setEdit={setEdit} submit={submit} />
      </details>
      <details open={initialProduct ? true : undefined}>
        <summary>Lập đơn mua hàng</summary>
        {creating && currentSupplier && (
          <AdminProducts purchase={{
            supplier: currentSupplier,
            onCancel: () => setCreating(false),
            onCreated: (product) => {
              addProduct(product);
              chooseProduct(String(product.id));
              setProductQuery("");
              setCreating(false);
            },
          }} />
        )}
        <form
          style={creating && currentSupplier ? { display: "none" } : undefined}
          className={styles.stack}
          onSubmit={(e) => {
            e.preventDefault();
            const f = fields(e);
            const name = data.partners.find((p) => p.id === +supplier)?.name;
            if (!window.confirm(`Tạo đơn mua từ ${name} gồm ${lineKeys.length} mặt hàng, tổng ${money(total)}, hạn thanh toán ${date(f.dueDate)}?`)) return;
            submit(e, "purchases", {
              supplierId: +supplier,
              dueDate: f.dueDate,
              lines: lineKeys.map((k) => ({
                productId: +f["p" + k],
                quantity: +f["q" + k],
                unitCost: +f["c" + k],
              })),
            });
          }}
        >
          <div className={styles.form}>
            <label>
              Nhà cung cấp
              <select
                required
                value={supplier}
                onChange={(e) => {
                  if (lineKeys.some((k) => draft["p" + k]) &&
                      !window.confirm("Đổi nhà cung cấp sẽ xóa các dòng đang lập. Tiếp tục?")) return;
                  select(e.target.value);
                  setDraft({});
                  setProductQuery("");
                  update([1]);
                }}
              >
                <option value="">Chọn nhà cung cấp</option>
                {data.partners.map((p) => (
                  <option key={p.id} value={p.id}>
                    {p.name} ({products.filter((item) => item.supplier?.id === p.id).length})
                  </option>
                ))}
              </select>
            </label>
            <label>
              Hạn thanh toán
              <input
                name="dueDate" min={today}
                type="date"
                required
                defaultValue={localDate(30)}
              />
            </label>
          </div>
          <section className={styles.detail}>
            <strong>Sản phẩm</strong>
            <div className="dashboard-toolbar">
              <button type="button" className="chip active" disabled={!choices.length}
                onClick={() => searchInput.current?.focus()}>
                Chọn từ danh sách ({choices.length})
              </button>
              <button type="button" className="chip" disabled={!supplier || full}
                onClick={() => setCreating(true)}>+ Tạo sản phẩm mới</button>
            </div>
            {!supplier ? <p>Chọn nhà cung cấp để xem hoặc tạo sản phẩm.</p> :
              !choices.length ? <p>Nhà cung cấp này chưa có sản phẩm. Chọn “Tạo sản phẩm mới” để bắt đầu.</p> :
              <input ref={searchInput} type="search" aria-label="Tìm sản phẩm" placeholder="Tìm theo SKU hoặc tên sản phẩm"
                value={productQuery} onChange={(e) => setProductQuery(e.target.value)} />}
            <div className={styles.productList}>
              {visible.map((p) => {
                const added = lineKeys.some((k) => draft["p" + k] === String(p.id));
                return (
                  <div key={p.id}>
                    <span><strong>{p.name}</strong><small>{p.sku} · {p.supplier?.name} · Tồn {p.stock}</small></span>
                    <button type="button" className="chip"
                      disabled={added || full}
                      onClick={() => chooseProduct(String(p.id))}>
                      {added ? "Đã chọn" : "Chọn"}
                    </button>
                  </div>
                );
              })}
              {!visible.length && choices.length > 0 && <p>Không tìm thấy sản phẩm phù hợp.</p>}
            </div>
          </section>
          {lineKeys.map((k) => (
            <div className={styles.form} key={k}>
              <label>
                Sản phẩm
                <select disabled={!choices.length} name={"p" + k} required value={draft["p" + k] ?? ""}
                  onChange={(e) => chooseProduct(e.target.value, k)}>
                  <option value="">Chọn sản phẩm</option>
                  {choices.map((p) => (
                    <option key={p.id} value={p.id}
                      disabled={lineKeys.some((other) => other !== k && draft["p" + other] === String(p.id))}>
                      {p.sku} · {p.name}
                    </option>
                  ))}
                </select>
              </label>
              <label>
                Số lượng
                <input
                  name={"q" + k}
                  type="number"
                  value={draft["q" + k] ?? "1"}
                  onChange={(e) => setDraft({ ...draft, ["q" + k]: e.target.value })}
                  min="1"
                  max="100000"
                  required
                />
              </label>
              <label>
                Đơn giá mua (₫)
                <input
                  name={"c" + k}
                  value={draft["c" + k] ?? ""}
                  onChange={(e) => setDraft({ ...draft, ["c" + k]: e.target.value })}
                  type="number"
                  required
                  min="1"
                  max="1000000000"
                />
              </label>
              <strong>Thành tiền {money(subtotal(k))}</strong>
              {lineKeys.length > 1 && (
                <button
                  type="button"
                  className="chip"
                  onClick={() => {
                    const next = { ...draft };
                    for (const prefix of ["p", "q", "c"]) delete next[prefix + k];
                    setDraft(next);
                    update(lineKeys.filter((x) => x !== k));
                  }}
                >
                  Xóa dòng
                </button>
              )}
            </div>
          ))}
          <div className="dashboard-toolbar">
            <button
              type="button"
              className="chip"
              disabled={!supplier || lineKeys.length >= Math.min(50, choices.length)}
              onClick={() => update([...lineKeys, Math.max(...lineKeys) + 1])}
            >
              Thêm dòng
            </button>
            <strong>Tổng đơn {money(total)}</strong>
            <button className="primary" disabled={!choices.length}>
              Tạo đơn mua
            </button>
          </div>
        </form>
      </details>
      <div className="dashboard-toolbar">
        <h3>Đơn mua & công nợ ({orders.length})</h3>
        <input type="search" aria-label="Tìm đơn mua" placeholder="Mã đơn hoặc nhà cung cấp"
          value={query} onChange={(e) => { setQuery(e.target.value); setActive(undefined); }} />
        <select
          aria-label="Lọc đơn mua"
          value={filter}
          onChange={(e) => {
            setFilter(e.target.value);
            setActive(undefined);
          }}
        >
          <option value="">Tất cả</option>
          <option value="open">Chờ nhập kho</option>
          <option value="debt">Còn nợ</option>
          <option value="overdue">Quá hạn</option>
          <option value="paid">Đã trả đủ</option>
          <option value="cancelled">Đã hủy</option>
        </select>
      </div>
      {orders.length === 0 && <p>Không có đơn mua phù hợp.</p>}
      {selected && (
        <section id="purchase-detail" className={styles.detail}>
          <div className="dashboard-toolbar">
            <h3>
              Đơn mua #{active} · {selected.supplier}
            </h3>
            <button className="chip" onClick={() => setActive(undefined)}>
              Đóng
            </button>
          </div>
          <p>Tổng đơn {money(selected.total)} · Đã trả {money(selected.paid)} · Hạn thanh toán {date(selected.dueDate)}</p>
          {seller && <div>Liên hệ nhà cung cấp <PartnerContact partner={seller} /></div>}
          {lines.map((l) => (
            <p key={l.productId}>
              {l.name} · {l.quantity} × {money(l.unitCost)} ={" "}
              {money(l.quantity * l.unitCost)}
            </p>
          ))}
          {selected.receiptId ? (
            <>
              <p>
                Phiếu nhập #{selected.receiptId} · Còn nợ{" "}
                {money(selected.total - selected.paid)}
              </p>
              {data.payments
                .filter((p) => p.purchase === active)
                .map((p) => (
                  <p key={p.reference}>
                    {new Date(p.recorded).toLocaleDateString("vi-VN")} ·{" "}
                    {p.reference} · {money(p.amount)}
                  </p>
                ))}
              {selected.paid < selected.total && (
                <form
                  key={active}
                  className={styles.form}
                  onSubmit={(e) => {
                    const f = fields(e);
                    e.preventDefault();
                    if (!window.confirm(`Ghi nhận đã trả ${money(+f.amount)} cho ${selected.supplier}, đơn #${active}, chứng từ ${f.reference}? Còn nợ ${money(selected.total - selected.paid - Number(f.amount))}.`)) return;
                    submit(e, "purchases/" + active + "/pay", {
                      amount: +f.amount,
                      reference: f.reference,
                    });
                  }}
                >
                  <label>
                    Đã trả ngoài hệ thống (₫)
                    <input
                      type="number"
                      name="amount"
                      min="1"
                      max={selected.total - selected.paid}
                      required
                    />
                  </label>
                  <label>
                    Mã chứng từ
                    <input name="reference" maxLength={100} required />
                  </label>
                  <button className="primary">Ghi nhận trả nợ</button>
                </form>
              )}
            </>
          ) : (
            !selected.cancelled && (
              <>
                <form
                  key={active}
                  className={styles.stack}
                  id="purchase-receipt-form"
                  onSubmit={(e) => {
                    const f = fields(e);
                    e.preventDefault();
                    if (!window.confirm(`Nhập đủ ${lines.reduce((sum, l) => sum + l.quantity, 0)} sản phẩm từ ${selected.supplier} cho đơn #${active}? Kho sẽ tăng và phát sinh công nợ ${money(selected.total)}.`)) return;
                    submit(e, "purchases/" + active + "/receive", {
                      lots: lines.map((l) => lotFields(f, l.productId)),
                    });
                  }}
                >
                  {lines.map((l) => (
                    <div key={l.productId}>
                      <strong>
                        {l.name} · {l.quantity} sản phẩm
                      </strong>
                      <div className={styles.form}>
                        <LotFields id={l.productId} />
                      </div>
                    </div>
                  ))}
                  <button className="primary">
                    Xác nhận nhận đủ và tạo phiếu nhập
                  </button>
                </form>
                <form
                  onSubmit={(e) => {
                    e.preventDefault();
                    if (window.confirm("Hủy đơn mua #" + active + "?"))
                      submit(e, "purchases/" + active + "/cancel", {});
                  }}
                >
                  <button className="chip">Hủy đơn mua</button>
                </form>
              </>
            )
          )}
        </section>
      )}
      <Grid
        title="Đơn mua"
        columns={[
          "Đơn mua",
          "Sản phẩm · Số lượng",
          "Giá trị",
          "Hạn thanh toán",
          "Còn nợ",
          "Trạng thái",
        ]}
      >
        {orders.map((o) => (
          <tr key={o.id}>
            <th>
              <button
                className="textlink"
                onClick={() => openOrder(o.id)}
              >
                #{o.id} · {o.supplier}
              </button>
            </th>
            <td>{data.lines.filter((line) => line.purchaseId === o.id).map((line) => (
              <div key={line.productId}>{line.name} × {line.quantity}</div>
            ))}</td>
            <td>{money(o.total)}</td>
            <td>{date(o.dueDate)}</td>
            <td>{o.receiptId ? money(o.total - o.paid) : "—"}</td>
            <td>
              {o.cancelled
                ? "Đã hủy"
                : !o.receiptId
                  ? "Chờ nhập"
                  : o.total === o.paid
                    ? "Đã trả đủ"
                    : o.dueDate < localDate()
                      ? "Quá hạn"
                      : "Còn nợ"}
              {!o.cancelled && !o.receiptId && (
                <div><button type="button" className="chip" onClick={() => openOrder(o.id, true)}>Tạo phiếu nhập</button></div>
              )}
            </td>
          </tr>
        ))}
      </Grid>
    </>
  );
}

function Warehouse({ data, submit }: { data: StockRegister; submit: Submit }) {
  const [search, find] = useState("");
  const [filter, setFilter] = useState("");
  const [selected, select] = useState<StockBin>();
  const [limit, setLimit] = useState(20);
  const today = localDate();
  const soon = localDate(30);
  const due = (r: StockBin) => !r.nextDate || r.nextDate <= today;
  const rows = data.rows.filter(
    (r) =>
      (!search ||
        [r.sku, r.name, r.code]
          .join(" ")
          .toLowerCase()
          .includes(search.trim().toLowerCase())) &&
      (!filter ||
        (filter === "due"
          ? due(r)
          : filter === "unknown"
            ? !r.code && r.quantity > 0
            : !!r.expiry &&
              r.quantity > 0 &&
              (filter === "expired"
                ? r.expiry < today
                : r.expiry >= today && r.expiry <= soon))),
  );
  return (
    <>
      <p>
        Hàng đã phân lô được xuất theo hạn gần nhất. Hàng quá hạn bị loại khỏi
        tồn bán. Hàng chưa phân lô vẫn có thể bán.
      </p>
      <div className={styles.form}>
        <label>
          Tìm theo SKU, tên hoặc mã lô
          <input
            type="search"
            value={search}
            onChange={(e) => find(e.target.value)}
          />
        </label>
        <label>
          Lọc tồn kho
          <select value={filter} onChange={(e) => setFilter(e.target.value)}>
            <option value="">Tất cả</option>
            <option value="soon">Hết hạn trong 30 ngày</option>
            <option value="expired">Đã hết hạn</option>
            <option value="unknown">Còn hàng chưa phân lô</option>
            <option value="due">Chưa kiểm hoặc đến kỳ</option>
          </select>
        </label>
      </div>
      {selected && (
        <section
          key={selected.productId + "-" + selected.lotId}
          className={styles.detail}
        >
          <div className="dashboard-toolbar">
            <h3>
              {selected.name} · {selected.code || "Chưa phân lô"}
            </h3>
            <button className="chip" onClick={() => select(undefined)}>
              Đóng
            </button>
          </div>
          {!selected.lotId && selected.quantity > 0 && (
            <>
              <h4>Phân lô từ tồn hiện có</h4>
              <form
                className={styles.form}
                onSubmit={(e) => {
                  const f = fields(e);
                  submit(e, "inventory/lots", {
                    lot: lotFields(f, selected.productId),
                    quantity: +f.quantity,
                  });
                }}
              >
                <LotFields id={selected.productId} />
                <label>
                  Số lượng
                  <input
                    type="number"
                    name="quantity"
                    required
                    min="1"
                    max={selected.quantity}
                  />
                </label>
                <button className="chip">Ghi lô</button>
              </form>
            </>
          )}
          <h4>Kiểm kê · Sổ kho {selected.quantity}</h4>
          <form
            className={styles.form}
            onSubmit={(e) => {
              const f = fields(e);
              submit(e, "inventory/checks", {
                productId: selected.productId,
                lotId: selected.lotId,
                expected: selected.quantity,
                actual: +f.actual,
                note: f.note,
                nextDate: f.nextDate,
              });
            }}
          >
            <label>
              Thực đếm
              <input name="actual" type="number" min="0" required />
            </label>
            <label>
              Kỳ kiểm tiếp theo
              <input
                type="date"
                name="nextDate"
                defaultValue={localDate(30)}
                min={localDate(1)}
                required
              />
            </label>
            <label>
              Biên bản / lý do
              <input name="note" required maxLength={300} />
            </label>
            <button className="primary">Chốt tồn thực tế</button>
          </form>
        </section>
      )}
      <Grid
        title="Lô hàng"
        columns={[
          "Sản phẩm",
          "Lô / phiếu nhập",
          "Sản xuất",
          "Hạn dùng",
          "Tồn",
          "Kỳ kiểm tiếp",
        ]}
      >
        {rows.slice(0, limit).map((r) => (
          <tr key={r.productId + "-" + r.lotId}>
            <th>
              <button
                className="textlink"
                onClick={() => {
                  select(r);
                  document
                    .querySelector("." + styles.root)
                    ?.scrollIntoView({ block: "start" });
                }}
              >
                {r.sku}
                <small>{r.name}</small>
              </button>
            </th>
            <td>
              {r.code || "Chưa phân lô"}
              {r.receiptId && <small>Phiếu #{r.receiptId}</small>}
            </td>
            <td>{r.made ? date(r.made) : "—"}</td>
            <td>
              {r.expiry ? date(r.expiry) : "—"}
              {r.expiry && r.expiry <= soon && (
                <strong className="error">
                  {r.expiry < today ? " · Quá hạn" : " · Sắp hết hạn"}
                </strong>
              )}
            </td>
            <td>{r.quantity}</td>
            <td>
              {r.nextDate ? date(r.nextDate) : "Chưa kiểm"}
              <small>
                <button
                  className="chip"
                  onClick={() => {
                    select(r);
                    document
                      .querySelector("." + styles.root)
                      ?.scrollIntoView({ block: "start" });
                  }}
                >
                  Kiểm kê
                </button>
              </small>
            </td>
          </tr>
        ))}
      </Grid>
      {rows.length > limit && (
        <button className="chip" onClick={() => setLimit(limit + 20)}>
          Xem thêm ({rows.length - limit})
        </button>
      )}
      <details>
        <summary>Lịch sử kiểm kê · 100 lần gần nhất</summary>
        <Grid
          title="Biên bản"
          columns={[
            "Ngày",
            "SKU / lô",
            "Sổ → thực tế",
            "Người kiểm",
            "Ghi chú",
          ]}
        >
          {data.history.map((r, i) => (
            <tr key={i}>
              <td>{new Date(r.recorded).toLocaleDateString("vi-VN")}</td>
              <th>
                {r.sku} · {r.code || "Chưa phân lô"}
              </th>
              <td>
                {r.expected} → {r.actual}
              </td>
              <td>{r.staff}</td>
              <td>{r.note}</td>
            </tr>
          ))}
        </Grid>
      </details>
    </>
  );
}
