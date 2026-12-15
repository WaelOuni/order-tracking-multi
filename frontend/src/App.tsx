import { useEffect, useState, type SubmitEvent } from "react";
import { ArrowRight, Boxes, CircleCheck, History, LogOut, Package, Plus, ScanLine, X } from "lucide-react";
import { apiBase, createHttpApi } from "./api/client";
import { createDemoApi } from "./api/demo";
import { ActionLog, Orders, Snapshot } from "./Orders";
import Queues from "./Queues";
import OrderDialog from "./OrderDialog";
import type { ActionEntry, OrderApi, OrderFilters, OrderResponse, OrderStatus, PackResult } from "./types";

const demo = import.meta.env.VITE_DEMO === "true";
const initialFilters = { page: 0, size: 25, sortBy: "updatedAt", sortDir: "desc" } as const;

type Session = { api: OrderApi; orders: OrderResponse[] };
type DialogMode = "register" | "update" | "pack";

function Brand() {
  return <div className="brand"><Package aria-hidden="true" size={29} /> Order Tracking</div>;
}

export default function App() {
  const [session, setSession] = useState<Session | null>(null);
  const [error, setError] = useState("");
  const [loading, setLoading] = useState(false);

  useEffect(() => {
    if (!demo) return;
    const api = createDemoApi();
    let mounted = true;
    api.listOrders(initialFilters).then(orders => {
      if (mounted) setSession({ api, orders });
    });
    return () => { mounted = false; };
  }, []);

  async function connect(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault();
    const fields = new FormData(event.currentTarget);
    setLoading(true);
    setError("");
    try {
      // La première lecture valide les identifiants et remplit le tableau en un seul appel.
      const api = createHttpApi(String(fields.get("username")), String(fields.get("password")));
      setSession({ api, orders: await api.listOrders(initialFilters) });
    } catch (reason) {
      setError((reason as Error).message);
    } finally {
      setLoading(false);
    }
  }

  if (session) return <Workspace session={session} onSignOut={() => setSession(null)} />;
  if (demo) return <p role="status">Loading sample orders…</p>;
  return (
    <main className="login">
      <form className="card stacked" onSubmit={connect}>
        <Brand />
        <h1>Operator sign in</h1>
        <p>Use your API credentials to manage orders.</p>
        <label>Username<input name="username" required autoComplete="username" /></label>
        <label>Password<input name="password" type="password" required autoComplete="current-password" /></label>
        {error && <p role="alert">{error}</p>}
        <button disabled={loading}>{loading ? "Connecting…" : "Sign in"} <ArrowRight /></button>
        <small>API · {apiBase || window.location.origin}</small>
      </form>
    </main>
  );
}

function Workspace({ session, onSignOut }: { session: Session; onSignOut: () => void }) {
  const { api } = session;
  const [orders, setOrders] = useState(session.orders);
  const [active, setActive] = useState<OrderResponse | undefined>(session.orders[0]);
  const [filters, setFilters] = useState<OrderFilters>(initialFilters);
  const [checked, setChecked] = useState<string[]>([]);
  const [queueVersion, setQueueVersion] = useState(0);
  const [actions, setActions] = useState<ActionEntry[]>([]);
  const [showLog, setShowLog] = useState(false);
  const [dialog, setDialog] = useState<DialogMode | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");

  // Une seule opération à la fois pour éviter de remplacer la fiche par une réponse plus ancienne.
  async function run(task: () => Promise<void>) {
    setBusy(true);
    setError("");
    setNotice("");
    try {
      await task();
    } catch (reason) {
      setError((reason as Error).message);
    } finally {
      setBusy(false);
    }
  }

  async function list(query: OrderFilters, keepSaved = false) {
    const results = await api.listOrders(query);
    setOrders(results);
    setFilters(query);
    setChecked([]);
    setActive(current => keepSaved ? results.find(order => order.id === current?.id) ?? current : results[0]);
  }

  function selectQueue(status?: OrderStatus) {
    run(async () => {
      await list(status ? { ...initialFilters, status, sortDir: "asc" } : initialFilters);
      // Remonter le formulaire efface aussi les filtres saisis mais non appliqués.
      setQueueVersion(version => version + 1);
    });
  }

  function record(label: ActionEntry["label"], order: OrderResponse) {
    const entry = { label, orderId: order.id, status: order.status, timestamp: new Date().toISOString() };
    setActive(order);
    setActions(previous => [entry, ...previous]);
    setNotice(label + " · " + order.id + " · " + order.status);
  }

  function track(id: string) {
    run(async () => {
      record("Tracked order", await api.getOrderById(id));
      document.getElementById("snapshot")?.scrollIntoView?.({ block: "nearest" });
    });
  }

  function save(operation: () => Promise<OrderResponse>) {
    run(async () => {
      record(dialog === "register" ? "Created order" : "Updated order", await operation());
      setDialog(null);
      // L'écriture a déjà réussi. Une erreur de relecture ne doit pas inviter à la rejouer.
      try {
        await list(filters, true);
      } catch {
        setError("Order saved. Could not refresh the table. Click Fetch Orders to retry.");
      }
    });
  }

  function pack(note: string) {
    run(async () => {
      let results: PackResult[];
      try {
        results = await api.packOrders(checked, note);
      } catch {
        // Une coupure peut survenir après la première écriture. Ne pas rejouer le lot.
        setDialog(null);
        setChecked([]);
        setActive(undefined);
        setError("Packing unconfirmed. Refresh the queue and check each order before trying again.");
        return;
      }

      const timestamp = new Date().toISOString();
      const packed = results.filter(result => result.outcome === "PACKED");
      const entries: ActionEntry[] = packed.map(({ orderId }) => ({
        label: "Updated order", orderId, status: "PACKED", timestamp
      }));
      setActions(log => [...entries, ...log]);
      const refused = results.filter(result => result.outcome !== "PACKED").map(result =>
        result.orderId + (result.outcome === "NOT_FOUND" ? " (not found)" : " (status changed)")
      );
      setNotice("Packed " + packed.length + " of " + results.length + " orders.");
      setDialog(null);
      setChecked([]);
      setActive(undefined);
      const issues = refused.length ? ["Skipped " + refused.join(", ") + "."] : [];
      try {
        await list({ ...filters, page: 0 });
      } catch {
        issues.push("Could not refresh the table. Click Fetch Orders to retry.");
      }
      setError(issues.join(" "));
    });
  }

  function open(mode: DialogMode | null) {
    setError("");
    setDialog(mode);
  }

  return (
    <>
      <header className="top">
        <div className="container">
          <Brand />
          <nav>
            <button aria-pressed={!showLog} onClick={() => setShowLog(false)}><Boxes /> Orders</button>
            <button aria-pressed={showLog} onClick={() => setShowLog(true)}><History /> Action log</button>
          </nav>
          {demo
            ? <span className="demo">Demo · Local data</span>
            : <button className="logout" onClick={onSignOut}><LogOut /> Sign out</button>}
        </div>
      </header>
      <main className="container">
        {showLog && <ActionLog actions={actions} />}
        <div hidden={showLog}>
          <div className="toolbar">
            <h1>All Orders</h1>
            <form className="track" onSubmit={event => {
              event.preventDefault();
              track(String(new FormData(event.currentTarget).get("id")).trim());
            }}>
              <ScanLine aria-hidden="true" />
              <input id="track-order-id" aria-label="Track by Order ID" name="id" placeholder="Enter order ID" required maxLength={128} />
              <button disabled={busy}>Track</button>
            </form>
            <button onClick={() => open("register")} disabled={busy}><Plus /> Register Order</button>
          </div>
          <Queues api={api} orders={orders} status={filters.status} busy={busy} onSelect={selectQueue} />
          {notice && <div className="notice" role="status"><CircleCheck /> {notice}
            <button aria-label="Dismiss" onClick={() => setNotice("")}><X /></button>
          </div>}
          {error && !dialog && <p role="alert">{error}</p>}
          <div className="workspace" aria-busy={busy}>
            <Orders key={queueVersion} orders={orders} checked={checked} onCheck={setChecked} onPack={() => open("pack")} busy={busy} filters={filters} selected={active?.id}
              onList={query => run(() => list(query))} onTrack={track} />
            <Snapshot order={active} busy={busy} onUpdate={() => open("update")} />
          </div>
        </div>
        {dialog && <OrderDialog api={api} order={dialog === "update" ? active : undefined}
          batch={dialog === "pack" ? checked : undefined} onPack={pack}
          busy={busy} error={error} onSave={save} onClose={() => open(null)} />}
      </main>
    </>
  );
}
