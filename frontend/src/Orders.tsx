import { useState, type SubmitEvent } from "react";
import {
  ArrowRight, Ban, CheckCheck, ChevronLeft, ChevronRight, CirclePlus, Download,
  ListFilter, Package, PackageSearch, Search, Truck
} from "lucide-react";
import { download, toCsv } from "./export";
import { NEXT_STATUS, STATUS_OPTIONS, type ActionEntry, type OrderFilters, type OrderResponse, type OrderStatus } from "./types";

const icons = { CREATED: CirclePlus, PACKED: Package, SHIPPED: Truck, DELIVERED: CheckCheck, CANCELLED: Ban };
const dateFormat = new Intl.DateTimeFormat("en-GB", { day: "numeric", month: "short", year: "numeric", hour: "2-digit", minute: "2-digit" });

function Time({ value }: { value: string }) {
  return <time dateTime={value} title={value}>{dateFormat.format(new Date(value))}</time>;
}

function Badge({ status }: { status: OrderStatus }) {
  const Icon = icons[status];
  return <span className={"badge " + status}><Icon aria-hidden="true" />{status}</span>;
}

type OrdersProps = {
  orders: OrderResponse[];
  selected?: string;
  busy: boolean;
  filters: OrderFilters;
  onList: (filters: OrderFilters) => void;
  onTrack: (id: string) => void;
};

export function Orders({ orders, selected, busy, filters, onList, onTrack }: OrdersProps) {
  const { page = 0, size = 25 } = filters;
  const [more, setMore] = useState(false);

  function search(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault();
    const fields = new FormData(event.currentTarget);
    const from = String(fields.get("from"));
    const to = String(fields.get("to"));
    // datetime-local utilise le fuseau du navigateur. L'API prend un Instant UTC.
    onList({
      orderId: String(fields.get("id")).trim() || undefined,
      customerId: String(fields.get("customer")).trim() || undefined,
      status: (fields.get("status") || undefined) as OrderStatus | undefined,
      updatedFrom: from ? new Date(from).toISOString() : undefined,
      updatedTo: to ? new Date(to).toISOString() : undefined,
      sortBy: fields.get("sortBy") as OrderFilters["sortBy"],
      sortDir: fields.get("sortDir") as OrderFilters["sortDir"],
      page: 0,
      size: Number(fields.get("size"))
    });
  }

  function exportCsv() {
    download("orders.csv", toCsv([
      ["id", "customerId", "status", "createdAt", "updatedAt"],
      ...orders.map(order => [order.id, order.customerId, order.status, order.createdAt, order.updatedAt])
    ]));
  }

  return (
    <section className="card orders" aria-label="All Orders">
      <form className="filters" onSubmit={search}>
        <div className="row">
          <div className="search">
            <Search aria-hidden="true" />
            <input id="list-order-id" name="id" placeholder="Filter by order ID" aria-label="Order ID" />
          </div>
          <select name="status" id="list-status" aria-label="Status">
            <option value="">All statuses</option>
            {STATUS_OPTIONS.map(status => <option key={status}>{status}</option>)}
          </select>
          <button type="button" className="secondary" aria-expanded={more} aria-controls="advanced"
            onClick={() => setMore(!more)}><ListFilter /> Filters</button>
          <button className="dark" disabled={busy}>Fetch Orders</button>
        </div>
        <div className="advanced" id="advanced" hidden={!more}>
          <label>Customer ID<input name="customer" id="list-customer-id" placeholder="CUS-24" /></label>
          <label>Updated From<input type="datetime-local" name="from" /></label>
          <label>Updated To<input type="datetime-local" name="to" /></label>
          <label>Sort By<select name="sortBy">
            <option value="updatedAt">Updated</option><option value="createdAt">Created</option>
          </select></label>
          <label>Sort Direction<select name="sortDir">
            <option value="desc">Newest first</option><option value="asc">Oldest first</option>
          </select></label>
          <label>Page size<input type="number" name="size" defaultValue={25} min={1} max={500} required /></label>
        </div>
      </form>
      <table>
        <thead><tr><th>Order ID</th><th>Customer</th><th>Status</th><th>Updated</th><th aria-label="Track" /></tr></thead>
        <tbody>
          {orders.map(order => (
            <tr key={order.id} aria-current={order.id === selected}>
              <td><button className="order-link" disabled={busy} onClick={() => onTrack(order.id)}>{order.id}</button></td>
              <td>{order.customerId}</td>
              <td><Badge status={order.status} /></td>
              <td><Time value={order.updatedAt} /></td>
              <td><ChevronRight aria-hidden="true" /></td>
            </tr>
          ))}
        </tbody>
      </table>
      {!orders.length && <p className="empty">No orders on this page.</p>}
      <footer className="row">
        <div className="row">
          <button className="secondary" onClick={exportCsv} disabled={!orders.length || busy}><Download /> Export CSV</button>
          <button className="secondary" disabled={!orders.length || busy}
            onClick={() => download("orders.json", JSON.stringify(orders, null, 2))}><Download /> Export JSON</button>
        </div>
        <div className="row">
          <button aria-label="Previous page" className="secondary" disabled={busy || page === 0}
            onClick={() => onList({ ...filters, page: page - 1 })}><ChevronLeft /></button>
          <span>Page {page + 1}</span>
          <button aria-label="Next page" className="secondary" disabled={busy || orders.length < size}
            onClick={() => onList({ ...filters, page: page + 1 })}><ChevronRight /></button>
        </div>
      </footer>
    </section>
  );
}

export function Snapshot({ order, busy, onUpdate }: { order?: OrderResponse; busy: boolean; onUpdate: () => void }) {
  return (
    <section id="snapshot" className="card" aria-labelledby="snapshot-title">
      <h2 id="snapshot-title"><PackageSearch /> Order Snapshot</h2>
      {!order ? <p className="empty">Track or register an order to see its history.</p> : (
        <>
          <div className="detail">
            <div className="row"><strong>{order.id}</strong><Badge status={order.status} /></div>
            <dl>
              <dt>Customer</dt><dd>{order.customerId}</dd>
              <dt>Created</dt><dd><Time value={order.createdAt} /></dd>
              <dt>Updated</dt><dd><Time value={order.updatedAt} /></dd>
            </dl>
            {NEXT_STATUS[order.status].length > 0 &&
              <button onClick={onUpdate} disabled={busy}>Update Status <ArrowRight /></button>}
          </div>
          <div className="history">
            <h3>Tracking history</h3>
            <ol>
              {[...order.history].reverse().map((entry, index) => {
                const Icon = icons[entry.status];
                return (
                  <li key={entry.status}>
                    <span className={entry.status}><Icon aria-hidden="true" /></span>
                    <div><b>{entry.status}</b><Time value={entry.occurredAt} /></div>
                    <p>{entry.note || (index === 0 ? "Latest status" : "")}</p>
                  </li>
                );
              })}
            </ol>
          </div>
        </>
      )}
    </section>
  );
}

export function ActionLog({ actions }: { actions: ActionEntry[] }) {
  const [id, setId] = useState("");
  const [type, setType] = useState("");
  const visible = actions.filter(entry =>
    entry.orderId.toLowerCase().includes(id.trim().toLowerCase()) && entry.label.startsWith(type)
  );

  function exportLog() {
    download("order-actions.csv", toCsv([
      ["timestamp", "action", "orderId", "status"],
      ...visible.map(entry => [entry.timestamp, entry.label, entry.orderId, entry.status])
    ]));
  }

  return (
    <>
      <div className="toolbar"><h1>Action log</h1><p>This session only</p></div>
      <section className="card actions" aria-label="Action log">
        <div className="filters row">
          <label>Filter by Order ID<input value={id} onChange={event => setId(event.target.value)} /></label>
          <label>Action Type
            <select value={type} onChange={event => setType(event.target.value)}>
              <option value="">All</option><option>Created</option><option>Tracked</option><option>Updated</option>
            </select>
          </label>
          <button className="secondary" onClick={exportLog} disabled={!visible.length}><Download /> Export CSV</button>
        </div>
        <table>
          <thead><tr><th>Order ID</th><th>Action</th><th>Status</th><th>Time</th></tr></thead>
          <tbody>
            {visible.map((entry, index) => (
              <tr key={index}>
                <td>{entry.orderId}</td>
                <td>{entry.label}</td>
                <td><Badge status={entry.status} /></td>
                <td><Time value={entry.timestamp} /></td>
              </tr>
            ))}
          </tbody>
        </table>
        {!visible.length && <p className="empty">No matching actions in this session.</p>}
      </section>
    </>
  );
}
