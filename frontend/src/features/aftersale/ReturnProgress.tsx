import type { Exchange } from "@/types";

function ReturnProgress({ step, lastLabel, stopped = false }: {
  step: number;
  lastLabel: string;
  stopped?: boolean;
}) {
  return (
    <ol className="return-progress" aria-label="Tiến trình trả hàng">
      {["Trả hàng", "Kiểm tra hàng hoàn", lastLabel].map((label, index) => {
        const current = index === step && !stopped;
        return (
          <li key={label} className={index < step ? "done" : current ? "current" : undefined}
            aria-current={current ? "step" : undefined}>
            <span className="return-progress-marker" aria-hidden="true">{index < step ? "✓" : index + 1}</span>
            <span>{label}</span>
          </li>
        );
      })}
    </ol>
  );
}

export function ExchangeProgress({ request }: { request: Exchange }) {
  const step = request.status === "COMPLETED" ? 3
    : request.returnInspectedAt ? 2
      : request.returnPickedUpAt ? 1 : 0;
  return <ReturnProgress step={step} lastLabel="Gửi hàng thay thế" stopped={request.status !== "APPROVED"} />;
}
