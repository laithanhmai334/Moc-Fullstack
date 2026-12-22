import { useEffect, useId, useRef, useState, type KeyboardEvent } from "react";
import { api } from "@/lib/api";
import type { PayrollBank } from "@/types";

function searchText(value: string) {
  return value.toLowerCase().normalize("NFD").replace(/\p{M}/gu, "").replace(/đ/g, "d").trim();
}

export function PayrollBankField({ initialName = "" }: { initialName?: string }) {
  const id = useId();
  const [banks, setBanks] = useState<PayrollBank[]>();
  const [failed, setFailed] = useState(false);
  const [attempt, setAttempt] = useState(0);
  const [selected, setSelected] = useState(initialName);
  const [query, setQuery] = useState<string | null>(null);
  const [open, setOpen] = useState(false);
  const [active, setActive] = useState(-1);
  const activeOption = useRef<HTMLLIElement>(null);
  const needle = searchText(query ?? "");
  const matches = banks?.filter(({ shortName, name, code }) => searchText(`${shortName} ${name} ${code}`).includes(needle)) ?? [];
  const showList = open && !!banks;

  useEffect(() => {
    const request = new AbortController();
    void api<PayrollBank[]>("/payroll/banks", { signal: request.signal })
      .then(setBanks)
      .catch(() => { if (!request.signal.aborted) setFailed(true); });
    return () => request.abort();
  }, [attempt]);

  useEffect(() => {
    activeOption.current?.scrollIntoView({ block: "nearest" });
  }, [active]);

  function close() {
    setOpen(false);
    setQuery(null);
    setActive(-1);
  }

  function select(bank: PayrollBank) {
    setSelected(bank.shortName);
    close();
  }

  function onKeyDown(event: KeyboardEvent<HTMLInputElement>) {
    if (event.nativeEvent.isComposing) return;
    if (event.key === "Escape" && open) {
      event.preventDefault();
      close();
    } else if (event.key === "ArrowDown" || event.key === "ArrowUp") {
      event.preventDefault();
      setOpen(true);
      const last = matches.length - 1;
      setActive(event.key === "ArrowDown" ? Math.min(active + 1, last) : active < 0 ? last : Math.max(active - 1, 0));
    } else if (event.key === "Enter" && open) {
      event.preventDefault();
      const bank = matches[active] ?? (matches.length === 1 ? matches[0] : undefined);
      if (bank) select(bank);
    }
  }

  return <div className="staff-bank-field">
    <label>Ngân hàng
      <input id={id} role="combobox" aria-autocomplete="list" aria-expanded={showList}
      aria-controls={showList ? id + "-banks" : undefined}
      aria-activedescendant={showList && matches[active] ? id + "-" + matches[active].code : undefined}
      aria-describedby={showList && !matches.length ? id + "-empty" : undefined}
      autoComplete="off" required maxLength={100} placeholder="Tìm tên hoặc mã ngân hàng"
      value={query ?? selected}
      onClick={() => setOpen(true)} onFocus={event => { event.currentTarget.select(); setOpen(true); }}
      onBlur={close} onKeyDown={onKeyDown}
      onChange={event => { setQuery(event.target.value); setOpen(true); setActive(-1); }} />
    </label>
    <input type="hidden" name="bankName" value={selected} />
    {showList && <div className="staff-bank-dropdown">
      <ul id={id + "-banks"} role="listbox" aria-label="Danh sách ngân hàng">
        {matches.map((bank, index) => <li key={bank.code} id={id + "-" + bank.code}
          ref={index === active ? activeOption : undefined}
          role="option" aria-selected={selected === bank.shortName} data-active={index === active}
          onMouseDown={event => event.preventDefault()} onClick={() => select(bank)}>
          <strong>{bank.shortName}</strong><span>{bank.name}</span>
        </li>)}
      </ul>
      {!matches.length && <p id={id + "-empty"} role="status">Không tìm thấy ngân hàng.</p>}
    </div>}
    {!banks && !failed && <small role="status">Đang tải danh sách ngân hàng…</small>}
    {failed && <div className="staff-bank-error">
      <small role="status">Chưa tải được danh sách ngân hàng.</small>
      <button type="button" className="chip" onClick={() => { setFailed(false); setAttempt(attempt + 1); }}>Thử lại</button>
    </div>}
  </div>;
}
