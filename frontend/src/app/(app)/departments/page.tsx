"use client";

import { FormEvent, useCallback, useEffect, useState } from "react";
import { api, ApiError } from "@/lib/api";
import { useSession } from "@/lib/session";

interface Department {
  id: string;
  name: string;
}

export default function DepartmentsPage() {
  const me = useSession();
  const [departments, setDepartments] = useState<Department[] | null>(null);
  const [name, setName] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const load = useCallback(() => {
    api<Department[]>("/departments").then(setDepartments).catch(() => setError("Could not load departments"));
  }, []);

  useEffect(load, [load]);

  async function add(e: FormEvent) {
    e.preventDefault();
    setBusy(true);
    setError(null);
    try {
      await api("/departments", { method: "POST", body: JSON.stringify({ name }) });
      setName("");
      load();
    } catch (err) {
      setError(err instanceof ApiError ? err.fields?.name || err.message : "Something went wrong");
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="max-w-2xl space-y-6">
      <div>
        <h1 className="text-xl font-semibold">Departments</h1>
        <p className="text-sm text-slate-500">Departments of {me.hospitalName}.</p>
      </div>

      {me.role === "ADMIN" && (
        <form onSubmit={add} className="card flex gap-3">
          <input className="input" placeholder="New department name" required maxLength={100}
                 value={name} onChange={(e) => setName(e.target.value)} />
          <button className="btn-primary shrink-0" disabled={busy}>Add</button>
        </form>
      )}
      {error && <p role="alert" className="rounded-md bg-red-50 px-3 py-2 text-sm text-red-700">{error}</p>}

      <div className="card p-0">
        {departments === null ? (
          <p className="p-5 text-sm text-slate-500">Loading…</p>
        ) : departments.length === 0 ? (
          <p className="p-5 text-sm text-slate-500">No departments yet.</p>
        ) : (
          <ul className="divide-y divide-slate-100">
            {departments.map((d) => <li key={d.id} className="px-5 py-3 text-sm">{d.name}</li>)}
          </ul>
        )}
      </div>
    </div>
  );
}
