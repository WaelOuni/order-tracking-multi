import { useEffect, useRef, useState, type SubmitEvent } from "react";
import { X } from "lucide-react";
import { NEXT_STATUS, type OrderApi, type OrderResponse, type OrderStatus } from "./types";

type Props = {
  api: OrderApi;
  order?: OrderResponse;
  batch?: string[];
  onPack: (note: string) => void;
  busy: boolean;
  error: string;
  onSave: (operation: () => Promise<OrderResponse>) => void;
  onClose: () => void;
};

const instructions: Partial<Record<OrderStatus, string>> = {
  SHIPPED: "Record the handover. Add both shipping fields or leave both empty.",
  DELIVERED: "Confirm the parcel reached the customer.",
  CANCELLED: "Give the reason for cancellation. This closes the order permanently.",
  RETURN_REQUESTED: "Describe why the customer wants to return the parcel.",
  RETURNED: "Confirm the returned parcel was received. This closes the request without issuing a refund.",
  RETURN_DECLINED: "Explain the refusal. This closes the return request permanently."
};

export default function OrderDialog({ api, order, batch, busy, error, onSave, onPack, onClose }: Props) {
  const [status, setStatus] = useState<OrderStatus>(order ? NEXT_STATUS[order.status][0] : "CREATED");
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
    const note = String(fields.get("note") ?? "").trim();
    if ((order || batch) && !note) return setValidation("A note is required.");
    if (batch) {
      onPack(note);
    } else if (order) {
      const carrier = String(fields.get("carrier") ?? "").trim();
      const trackingNumber = String(fields.get("trackingNumber") ?? "").trim();
      if (status === "SHIPPED" && (carrier || trackingNumber)) {
        if (!carrier || !trackingNumber) return setValidation("Enter both carrier and tracking number.");
        onSave(() => api.updateOrderStatus(order.id, { status, note, shipment: { carrier, trackingNumber } }));
      } else {
        onSave(() => api.updateOrderStatus(order.id, { status, note }));
      }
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
          <h2 id="dialog-title">{batch ? "Pack selected orders" : order ? "Update Status" : "Register Order"}</h2>
          <button type="button" className="icon" aria-label="Close dialog" disabled={busy} onClick={onClose}><X /></button>
        </div>
        {batch ? (
          <>
            <p>Confirm that these orders are packed. The same note will appear in each order’s history.</p>
            <ul className="selection">{batch.map(id => <li key={id}>{id}</li>)}</ul>
          </>
        ) : order ? (
          <>
            <p>{order.id} · {order.status}</p>
            <label>Status
              <select id="update-status" name="status" value={status} onChange={event => {
                setValidation("");
                setStatus(event.target.value as OrderStatus);
              }}>
                {NEXT_STATUS[order.status].map(status => <option key={status}>{status}</option>)}
              </select>
            </label>
            {instructions[status] && <p>{instructions[status]}</p>}
            {status === "SHIPPED" && <>
              <label>Carrier<input name="carrier" maxLength={80} placeholder="Colissimo" /></label>
              <label>Tracking number<input name="trackingNumber" maxLength={100} placeholder="00123456789" /></label>
            </>}
          </>
        ) : (
          <>
            <label>Order ID<input id="register-order-id" name="id" maxLength={128} required placeholder="ORD-1049" /></label>
            <label>Customer ID<input id="register-customer-id" name="customer" maxLength={128} required placeholder="CUS-25" /></label>
          </>
        )}
        {(order || batch) && <label>Note<textarea id="update-note" name="note" rows={3} maxLength={1000}
          required placeholder={batch ? "Packing station or batch reference" : "What changed?"} /></label>}
        {(validation || error) && <p role="alert">{validation || error}</p>}
        <button disabled={busy}>{busy ? "Saving…" : batch ? "Confirm packing" : order ? "Update" : "Register"}</button>
      </form>
    </dialog>
  );
}
