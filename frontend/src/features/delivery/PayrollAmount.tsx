import { useId, type ChangeEvent } from "react";

const digits = ["không", "một", "hai", "ba", "bốn", "năm", "sáu", "bảy", "tám", "chín"];
const scales = ["", "nghìn", "triệu", "tỷ"];
const numberFormat = new Intl.NumberFormat("vi-VN");

function amountInWords(amount: number) {
  if (amount === 0) return "Không đồng";
  const words: string[] = [];
  for (let scale = scales.length - 1; scale >= 0; scale--) {
    const group = Math.floor(amount / 1000 ** scale) % 1000;
    if (!group) continue;
    const hundreds = Math.floor(group / 100);
    const tens = Math.floor(group / 10) % 10;
    const units = group % 10;
    if (hundreds || words.length) words.push(digits[hundreds], "trăm");
    if (tens > 1) words.push(digits[tens], "mươi");
    else if (tens === 1) words.push("mười");
    else if (units && words.length) words.push("lẻ");
    if (units === 1 && tens > 1) words.push("mốt");
    else if (units === 5 && tens) words.push("lăm");
    else if (units) words.push(digits[units]);
    if (scale) words.push(scales[scale]);
  }
  words[0] = words[0][0].toUpperCase() + words[0].slice(1);
  return words.join(" ") + " đồng";
}

function formatAmount(value: string) {
  return value && numberFormat.format(BigInt(value));
}

export function PayrollAmount({ label, value, max, disabled, onChange }: {
  label: string;
  value: string;
  max: number;
  disabled: boolean;
  onChange: (value: string) => void;
}) {
  const id = useId();
  const error = Number(value) > max ? `Tối đa ${numberFormat.format(max)} đồng.` : "";

  function edit(event: ChangeEvent<HTMLInputElement>) {
    const input = event.currentTarget;
    const caret = input.selectionStart ?? input.value.length;
    const action = (event.nativeEvent as InputEvent).inputType;
    let raw = input.value.replaceAll(".", "");
    if (/\D/.test(raw)) return;
    let right = input.value.slice(caret).replaceAll(".", "").length;

    // Deleting a separator should remove the adjacent digit in the same direction.
    if (raw === value && (action === "deleteContentBackward" || action === "deleteContentForward")) {
      const backward = action === "deleteContentBackward";
      const index = raw.length - right - Number(backward);
      raw = raw.slice(0, index) + raw.slice(index + 1);
      if (!backward) right--;
    }
    raw = raw.replace(/^0+(?=\d)/, "");
    onChange(raw);

    // Keep the same digits to the right of the caret when grouping changes.
    const formatted = formatAmount(raw);
    if (input.value === formatted) return;
    input.value = formatted;
    let position = input.value.length;
    while (position && right > 0) {
      if (input.value[--position] !== ".") right--;
    }
    input.setSelectionRange(position, position);
  }

  return (
    <div>
      <label>
        {label} (đồng)
        <input
          inputMode="numeric"
          required
          value={formatAmount(value)}
          disabled={disabled}
          onChange={edit}
          onPaste={event => {
            const text = event.clipboardData.getData("text");
            if (!/^(?:\d+|\d{1,3}(?:\.\d{3})+)$/.test(text)) event.preventDefault();
          }}
          ref={input => input?.setCustomValidity(error)}
          aria-invalid={!!error}
          aria-describedby={id}
        />
      </label>
      <small id={id} aria-live="polite">
        {error || (value && amountInWords(Number(value)))}
      </small>
    </div>
  );
}
