"use client";

import { FormEvent, useCallback, useEffect, useState } from "react";
import { Empty, ErrorBanner, Loading, PageHeader } from "@/components/ui";
import { api, ApiError } from "@/lib/api";
import { formatINR } from "@/lib/format";
import type { ServiceItem } from "@/lib/types";

export default function ServicesPage() {
  const [services, setServices] = useState<ServiceItem[] | null>(null);
  const [newItem, setNewItem] = useState({ name: "", price: "" });
  const [editing, setEditing] = useState<{ id: string; name: string; price: string; active: boolean } | null>(null);
  const [error, setError] = useState<string | null>(null);

  const load = useCallback(() => {
    api<ServiceItem[]>("/services").then(setServices).catch(() => setError("Could not load services"));
  }, []);

  useEffect(load, [load]);

  async function call(path: string, method: string, body: unknown) {
    setError(null);
    try {
      await api(path, { method, body: JSON.stringify(body) });
      return true;
    } catch (err) {
      setError(err instanceof ApiError ? (Object.values(err.fields ?? {})[0] ?? err.message) : "Something went wrong");
      return false;
    }
  }

  async function add(e: FormEvent) {
    e.preventDefault();
    if (await call("/services", "POST", { name: newItem.name, price: Number(newItem.price) })) {
      setNewItem({ name: "", price: "" });
      load();
    }
  }

  async function saveEdit() {
    if (!editing) return;
    if (await call(`/services/${editing.id}`, "PUT", { name: editing.name, price: Number(editing.price), active: editing.active })) {
      setEditing(null);
      load();
    }
  }

  return (
    <div className="max-w-3xl">
      <PageHeader title="Services & fees" subtitle="Billable OPD services. Consultation fees are set on each doctor." />
      <ErrorBanner message={error} />
      <form onSubmit={add} className="card mb-4 flex flex-wrap gap-3">
        <input className="input min-w-56 flex-1" placeholder="Service name, e.g. Dressing" required maxLength={150}
               value={newItem.name} onChange={(e) => setNewItem({ ...newItem, name: e.target.value })} />
        <input className="input w-32" type="number" min={0} step={0.01} placeholder="Price ₹" required
               value={newItem.price} onChange={(e) => setNewItem({ ...newItem, price: e.target.value })} />
        <button className="btn-primary">Add service</button>
      </form>
      <div className="card p-0">
        {services === null ? <Loading /> : services.length === 0 ? <Empty>No services yet.</Empty> : (
          <ul className="divide-y divide-slate-100">
            {services.map((s) => editing?.id === s.id ? (
              <li key={s.id} className="flex flex-wrap items-center gap-2 px-4 py-2">
                <input className="input min-w-48 flex-1" value={editing.name} onChange={(e) => setEditing({ ...editing, name: e.target.value })} />
                <input className="input w-28" type="number" min={0} step={0.01} value={editing.price}
                       onChange={(e) => setEditing({ ...editing, price: e.target.value })} />
                <label className="flex items-center gap-1 text-sm">
                  <input type="checkbox" checked={editing.active} onChange={(e) => setEditing({ ...editing, active: e.target.checked })} /> Active
                </label>
                <button className="btn-primary" onClick={saveEdit}>Save</button>
                <button className="btn-secondary" onClick={() => setEditing(null)}>Cancel</button>
              </li>
            ) : (
              <li key={s.id} className={`flex items-center justify-between px-4 py-3 text-sm ${s.active ? "" : "text-slate-400"}`}>
                <span>{s.name}{!s.active && " (not offered)"}</span>
                <span className="flex items-center gap-4">
                  {formatINR(s.price)}
                  <button className="btn-secondary"
                          onClick={() => setEditing({ id: s.id, name: s.name, price: String(s.price), active: s.active })}>Edit</button>
                </span>
              </li>
            ))}
          </ul>
        )}
      </div>
    </div>
  );
}
