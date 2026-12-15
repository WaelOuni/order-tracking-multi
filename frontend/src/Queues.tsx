import { useEffect, useState } from "react";
import { Boxes, Layers, PackageOpen, Truck, Undo2 } from "lucide-react";
import type { OrderApi, OrderResponse, OrderStatus, StatusCounts } from "./types";

const queues = [
  { title: "Total orders", status: undefined, Icon: Layers },
  { title: "To pack", status: "CREATED", Icon: PackageOpen },
  { title: "To ship", status: "PACKED", Icon: Boxes },
  { title: "In transit", status: "SHIPPED", Icon: Truck },
  { title: "Return requests", status: "RETURN_REQUESTED", Icon: Undo2 }
] as const;

type Props = {
  api: OrderApi;
  orders: OrderResponse[];
  status?: OrderStatus;
  busy: boolean;
  onSelect: (status?: OrderStatus) => void;
};

export default function Queues({ api, orders, status, busy, onSelect }: Props) {
  const [counts, setCounts] = useState<StatusCounts | null>(null);

  // La liste reste utilisable même si l'agrégation échoue. Chaque nouvelle
  // page invalide la réponse en vol pour éviter d'afficher des totaux périmés.
  useEffect(() => {
    let current = true;
    api.countByStatus().catch(() => null).then(result => {
      if (current) setCounts(result);
    });
    return () => { current = false; };
  }, [api, orders]);

  const total = counts && Object.values(counts).reduce((sum, n) => sum + n, 0);
  return (
    <section className="queues" aria-label="Order queues">
      {queues.map(({ title, status: stage, Icon }) => {
        const count = (stage ? counts?.[stage] : total)?.toLocaleString("en-GB");
        return (
          <button key={title} aria-pressed={status === stage} disabled={busy}
            aria-label={title + " " + (count ?? "count unavailable")} onClick={() => onSelect(stage)}>
            <span className={stage ?? "total"}><Icon aria-hidden="true" /></span>
            <span>{title}</span>
            <b>{count ?? "–"}</b>
          </button>
        );
      })}
    </section>
  );
}
