import { useEffect, useRef, useState, type SubmitEvent } from "react";
import { X } from "lucide-react";
import { NEXT_STATUS, type OrderApi, type OrderResponse, type OrderStatus } from "./types";

type Props = {
  api: OrderApi;
  order?: OrderResponse;
  busy: boolean;
  error: string;
  onSave: (operation: () => Promise<OrderResponse>) => void;
  onClose: () => void;
};

export default function OrderDialog({ api, order, busy, error, onSave, onClose }: Props) {
  const ref = useRef<HTMLDialogElement>(null);
  const [validation, setValidation] = useState("");

  useEffect(() => {
    // Le dialogue natif gère le focus, la touche Échap et l'inactivité de l'arrière-plan.
    const element = ref.current!;
    element.showModal();
    return () => element.close();
  }, []);

  function submit(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault();
    const fields = new FormData(event.currentTarget);
    setValidation("");
    if (order) {
      const status = fields.get("status") as OrderStatus;
      const note = String(fields.get("note")).trim();
      if (!note) return setValidation("A note is required.");
      onSave(() => api.updateOrderStatus(order.id, { status, note }));
    } else {
      const orderId = String(fields.get("id")).trim();
      const customerId = String(fields.get("customer")).trim();
      if (!orderId || !customerId) return setValidation("Order ID and Customer ID are required.");
      onSave(() => api.registerOrder({ orderId, customerId }));
    }
  }

  return (
    <dialog ref={ref} aria-labelledby="dialog-title" className="card" onCancel={event => {
      event.preventDefault();
      if (!busy) onClose();
    }}>
      <form className="stacked" onSubmit={submit}>
        <div className="row">
          <h2 id="dialog-title">{order ? "Update Status" : "Register Order"}</h2>
          <button type="button" className="icon" aria-label="Close dialog" disabled={busy} onClick={onClose}><X /></button>
        </div>
        {order ? (
          <>
            <p>{order.id} · {order.status}</p>
            <label>Status
              <select id="update-status" name="status">
                {NEXT_STATUS[order.status].map(status => <option key={status}>{status}</option>)}
              </select>
            </label>
            <label>Note<textarea id="update-note" name="note" rows={3} maxLength={1000} required placeholder="What changed?" /></label>
          </>
        ) : (
          <>
            <label>Order ID<input id="register-order-id" name="id" maxLength={128} required placeholder="ORD-1049" /></label>
            <label>Customer ID<input id="register-customer-id" name="customer" maxLength={128} required placeholder="CUS-25" /></label>
          </>
        )}
        {(validation || error) && <p role="alert">{validation || error}</p>}
        <button disabled={busy}>{busy ? "Saving…" : order ? "Update" : "Register"}</button>
      </form>
    </dialog>
  );
}
