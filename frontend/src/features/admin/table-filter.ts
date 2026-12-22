type Scalar = string | number | boolean;
type Value = Scalar | readonly string[] | null | undefined;

export type FilterField<Row> = readonly [
  label: string,
  kind: "text" | "number" | "date" | "choice",
  read: (row: Row) => Value,
  options?: Readonly<Record<string, string>>,
];

export type FilterCondition = {
  id: number;
  field: string;
  operator: string;
  value: string;
  endValue?: string;
};

export type TableSortRule = {
  field: string;
  direction: "asc" | "desc";
};

const labels = {
  contains: "Chứa", excludes: "Không chứa", eq: "Bằng", ne: "Khác",
  lt: "Nhỏ hơn", lte: "Nhỏ hơn hoặc bằng", gt: "Lớn hơn", gte: "Lớn hơn hoặc bằng",
  before: "Trước ngày", through: "Đến hết ngày", after: "Sau ngày", since: "Từ ngày",
  between: "Trong khoảng",
  empty: "Để trống", present: "Có giá trị",
};

const byKind = {
  text: ["contains", "excludes", "eq", "ne"],
  number: ["eq", "ne", "lt", "lte", "gt", "gte"],
  date: ["eq", "ne", "before", "through", "after", "since", "between"],
  choice: ["eq", "ne"],
} as const;

export const operatorsFor = (kind: keyof typeof byKind) =>
  ([...byKind[kind], "empty", "present"] as const).map(key => ({ key, label: labels[key] }));
export const needsValue = (operator: string) => operator !== "empty" && operator !== "present";

const vietnamDate = new Intl.DateTimeFormat("sv-SE", {
  timeZone: "Asia/Ho_Chi_Minh", year: "numeric", month: "2-digit", day: "2-digit",
});
const dateOnly = /^\d{4}-\d{2}-\d{2}$/;
const normalize = (value: string) => value.trim().normalize("NFC").toLocaleLowerCase("vi-VN");

function isCalendarDate(value: string) {
  if (!dateOnly.test(value) || value.startsWith("0000")) return false;
  const date = new Date(value + "T00:00:00Z");
  return Number.isFinite(date.getTime()) && date.toISOString().slice(0, 10) === value;
}

function hasValue(value: unknown): value is Scalar {
  return typeof value === "number" || typeof value === "boolean"
    || (typeof value === "string" && !!value.trim());
}

function comparable(value: Scalar, kind: FilterField<never>[1]) {
  if (kind === "number") return Number(value);
  if (kind === "date") {
    const text = String(value);
    if (dateOnly.test(text)) return text;
    const date = new Date(text);
    return Number.isNaN(date.getTime()) ? "" : vietnamDate.format(date);
  }
  return kind === "choice" ? String(value) : normalize(String(value));
}

function compare(actual: string | number, operator: string, expected: string | number) {
  switch (operator) {
    case "contains": return String(actual).includes(String(expected));
    case "excludes": return !String(actual).includes(String(expected));
    case "eq": return actual === expected;
    case "ne": return actual !== expected;
    case "lt": case "before": return actual < expected;
    case "lte": case "through": return actual <= expected;
    case "gt": case "after": return actual > expected;
    case "gte": case "since": return actual >= expected;
    default: return false;
  }
}

type Predicate<Row> = (row: Row) => boolean;

export function compileTableFilter<Row>(
  fields: readonly FilterField<Row>[],
  conditions: readonly FilterCondition[],
  logic: string,
): Predicate<Row> {
  if (!conditions.length) throw new Error("Thêm ít nhất một điều kiện.");
  const predicates = conditions.map(({ field, operator, value, endValue }, index): Predicate<Row> => {
    const definition = field === "" ? undefined : fields[Number(field)];
    if (!definition) throw new Error(`Chọn trường cho điều kiện ${index + 1}.`);
    const [, kind, read, options] = definition;
    if (!operatorsFor(kind).some(entry => entry.key === operator)) {
      throw new Error(`Chọn toán tử cho điều kiện ${index + 1}.`);
    }
    if (operator === "between") {
      if (!isCalendarDate(value) || !endValue || !isCalendarDate(endValue)) {
        throw new Error(`Chọn đủ ngày bắt đầu và ngày kết thúc cho điều kiện ${index + 1}.`);
      }
      if (value > endValue) {
        throw new Error(`Từ ngày phải trước hoặc trùng Đến ngày ở điều kiện ${index + 1}.`);
      }
      const end = endValue;
      return row => {
        const actual = read(row);
        if (!hasValue(actual)) return false;
        const date = comparable(actual, "date");
        return date >= value && date <= end;
      };
    }
    if (needsValue(operator) && (!value.trim()
      || (kind === "number" && !Number.isFinite(Number(value)))
      || (kind === "date" && !isCalendarDate(value))
      || (options && !Object.hasOwn(options, value)))) {
      throw new Error(`Nhập giá trị hợp lệ cho điều kiện ${index + 1}.`);
    }
    const expected = comparable(value, kind);
    return row => {
      const actual = read(row);
      const values = (Array.isArray(actual) ? actual : [actual]).filter(hasValue);
      if (operator === "empty") return !values.length;
      if (operator === "present") return !!values.length;
      if (!values.length) return false;
      const matches = (entry: Scalar) => compare(comparable(entry, kind), operator, expected);
      return operator === "ne" || operator === "excludes" ? values.every(matches) : values.some(matches);
    };
  });

  if (!logic.trim()) return row => predicates.every(predicate => predicate(row));

  const tokens = logic.toUpperCase().match(/\d+|AND|OR|NOT|[()]|[^\s]/g) ?? [];
  let position = 0;
  const invalid = () => new Error("Logic không hợp lệ. Dùng số thứ tự điều kiện, AND, OR, NOT và dấu ngoặc.");
  function operand(): Predicate<Row> {
    const token = tokens[position++];
    if (token === "NOT") {
      const predicate = operand();
      return row => !predicate(row);
    }
    if (token === "(") {
      const predicate = expression();
      if (tokens[position++] !== ")") throw invalid();
      return predicate;
    }
    if (!token || !/^[1-9]\d*$/.test(token) || !predicates[Number(token) - 1]) throw invalid();
    return predicates[Number(token) - 1];
  }
  function expression(): Predicate<Row> {
    let left = operand();
    while (tokens[position] === "AND" || tokens[position] === "OR") {
      const operator = tokens[position++];
      const previous = left;
      const right = operand();
      left = operator === "AND"
        ? row => previous(row) && right(row)
        : row => previous(row) || right(row);
    }
    return left;
  }
  const predicate = expression();
  if (position !== tokens.length) throw invalid();
  return predicate;
}

const textOrder = new Intl.Collator("vi-VN", { numeric: true, sensitivity: "base" });

function sortValue<Row>(row: Row, field: FilterField<Row>): string | number | undefined {
  const [, kind, read, options] = field;
  const raw = read(row);
  const value = Array.isArray(raw) ? raw.filter(hasValue).join(", ") : raw;
  if (!hasValue(value)) return undefined;
  if (kind === "choice") return options?.[String(value)] ?? String(value);
  if (kind === "text") return String(value).trim();
  const order = kind === "number" ? Number(value)
    : Date.parse(dateOnly.test(String(value)) ? `${value}T00:00:00+07:00` : String(value));
  return Number.isFinite(order) ? order : undefined;
}

export function compileTableSort<Row>(
  fields: readonly FilterField<Row>[],
  rules: readonly TableSortRule[],
) {
  const seen = new Set<string>();
  const levels = rules.map(({ field, direction }, index) => {
    const definition = field === "" ? undefined : fields[Number(field)];
    if (!definition) throw new Error(`Chọn trường cho mức ưu tiên ${index + 1}.`);
    if (seen.has(field)) throw new Error("Mỗi trường chỉ được dùng một lần để sắp xếp.");
    seen.add(field);
    return { definition, direction };
  });

  return (rows: readonly Row[]): Row[] => rows
    .map(row => ({ row, keys: levels.map(({ definition }) => sortValue(row, definition)) }))
    .sort((a, b) => {
      for (const [index, { direction }] of levels.entries()) {
        const left = a.keys[index];
        const right = b.keys[index];
        if (left === right) continue;
        if (left === undefined) return 1;
        if (right === undefined) return -1;
        const comparison = typeof left === "number" && typeof right === "number"
          ? left - right : textOrder.compare(String(left), String(right));
        if (comparison) return direction === "desc" ? -comparison : comparison;
      }
      return 0;
    })
    .map(({ row }) => row);
}
