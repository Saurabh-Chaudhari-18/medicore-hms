"use client";

import { FormEvent, useCallback, useEffect, useMemo, useState } from "react";
import { Empty, ErrorBanner, Loading, PageHeader, SuccessBanner } from "@/components/ui";
import { api, ApiError } from "@/lib/api";
import { formatINR } from "@/lib/format";
import type { OtProcedure, OtRoom } from "@/lib/types";

const SPECIALITIES = ["Obstetrics & Gynaecology", "General Surgery", "Orthopaedics", "Paediatrics", "ENT", "Ophthalmology", "General Medicine"];

type ProcForm = { id?: string; name: string; speciality: string; typicalMinutes: string; defaultCharge: string; active: boolean };
type RoomForm = { id?: string; name: string; description: string; active: boolean };

/** The admin keeps the theatres and the procedure list with each procedure's usual time and charge. */
export default function OtSettingsPage() {
  const [rooms, setRooms] = useState<OtRoom[] | null>(null);
  const [procedures, setProcedures] = useState<OtProcedure[] | null>(null);
  const [proc, setProc] = useState<ProcForm>({ name: "", speciality: SPECIALITIES[0], typicalMinutes: "60", defaultCharge: "", active: true });
  const [room, setRoom] = useState<RoomForm>({ name: "", description: "", active: true });
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  const load = useCallback(() => {
    api<OtRoom[]>("/ot/rooms?all=true").then(setRooms).catch(() => setError("Could not load the theatres"));
    api<OtProcedure[]>("/ot/procedures?all=true").then(setProcedures).catch(() => setError("Could not load the procedures"));
  }, []);
  useEffect(load, [load]);

  async function send(path: string, method: string, body: unknown, done: string) {
    setError(null); setNotice(null);
    try {
      await api(path, { method, body: JSON.stringify(body) });
      setNotice(done);
      load();
      return true;
    } catch (err) {
      setError(err instanceof ApiError ? (Object.values(err.fields ?? {})[0] ?? err.message) : "Something went wrong");
      return false;
    }
  }

  async function saveProc(e: FormEvent) {
    e.preventDefault();
    const body = { name: proc.name, speciality: proc.speciality, typicalMinutes: Number(proc.typicalMinutes), defaultCharge: Number(proc.defaultCharge), active: proc.active };
    if (await send(proc.id ? `/ot/procedures/${proc.id}` : "/ot/procedures", proc.id ? "PUT" : "POST", body,
      proc.id ? `${proc.name} updated. New bookings use the new charge.` : `${proc.name} added to the list.`)) {
      setProc({ name: "", speciality: proc.speciality, typicalMinutes: "60", defaultCharge: "", active: true });
    }
  }

  async function saveRoom(e: FormEvent) {
    e.preventDefault();
    if (await send(room.id ? `/ot/rooms/${room.id}` : "/ot/rooms", room.id ? "PUT" : "POST",
      { name: room.name, description: room.description || null, active: room.active }, room.id ? "Theatre updated." : "Theatre added.")) {
      setRoom({ name: "", description: "", active: true });
    }
  }

  const grouped = useMemo(() => {
    const g = new Map<string, OtProcedure[]>();
    (procedures ?? []).forEach((p) => g.set(p.speciality, [...(g.get(p.speciality) ?? []), p]));
    return [...g.entries()];
  }, [procedures]);

  return (
    <div className="max-w-5xl">
      <PageHeader title="Theatres and procedures" subtitle="The charge is copied to a surgery when it is booked, and goes on the IPD bill when the surgery is completed." />
      <SuccessBanner message={notice} />
      <ErrorBanner message={error} />

      <section className="mb-8">
        <h2 className="mb-3 font-semibold">Operation theatres</h2>
        <form onSubmit={saveRoom} className="card mb-3 flex flex-wrap items-center gap-3">
          <input className="input w-44" required maxLength={60} placeholder="Name, e.g. OT-3" value={room.name} onChange={(e) => setRoom({ ...room, name: e.target.value })} />
          <input className="input min-w-56 flex-1" maxLength={200} placeholder="What it is used for" value={room.description} onChange={(e) => setRoom({ ...room, description: e.target.value })} />
          {room.id && <label className="flex items-center gap-1 text-sm"><input type="checkbox" checked={room.active} onChange={(e) => setRoom({ ...room, active: e.target.checked })} /> In use</label>}
          <button className="btn-primary">{room.id ? "Save theatre" : "Add theatre"}</button>
          {room.id && <button type="button" className="btn-secondary" onClick={() => setRoom({ name: "", description: "", active: true })}>Cancel</button>}
        </form>
        <div className="card p-0">
          {rooms === null ? <Loading /> : rooms.length === 0 ? <Empty>No theatres yet.</Empty> : (
            <ul className="divide-y divide-rule">
              {rooms.map((r) => (
                <li key={r.id} className={`flex items-center justify-between px-4 py-3 text-sm ${r.active ? "" : "text-slate-400"}`}>
                  <span><span className="font-medium">{r.name}</span>{r.description && <span className="ml-2 text-slate-500">{r.description}</span>}{!r.active && " (not in use)"}</span>
                  <button className="btn-secondary" onClick={() => setRoom({ id: r.id, name: r.name, description: r.description ?? "", active: r.active })}>Edit</button>
                </li>
              ))}
            </ul>
          )}
        </div>
      </section>

      <section>
        <h2 className="mb-3 font-semibold">Procedure list</h2>
        <form onSubmit={saveProc} className="card mb-3 grid gap-3 sm:grid-cols-[2fr_1.4fr_0.7fr_0.9fr_auto]">
          <input className="input" required maxLength={150} placeholder="Procedure name" value={proc.name} onChange={(e) => setProc({ ...proc, name: e.target.value })} aria-label="Procedure name" />
          <select className="input" value={proc.speciality} onChange={(e) => setProc({ ...proc, speciality: e.target.value })} aria-label="Speciality">
            {SPECIALITIES.map((s) => <option key={s}>{s}</option>)}
          </select>
          <input className="input" required inputMode="numeric" placeholder="Minutes" value={proc.typicalMinutes} onChange={(e) => setProc({ ...proc, typicalMinutes: e.target.value.replace(/\D/g, "") })} aria-label="Typical minutes" />
          <input className="input" required type="number" min={0} step={1} placeholder="Charge ₹" value={proc.defaultCharge} onChange={(e) => setProc({ ...proc, defaultCharge: e.target.value })} aria-label="Charge in rupees" />
          <div className="flex items-center gap-2">
            {proc.id && <label className="flex items-center gap-1 text-sm"><input type="checkbox" checked={proc.active} onChange={(e) => setProc({ ...proc, active: e.target.checked })} /> Offered</label>}
            <button className="btn-primary">{proc.id ? "Save" : "Add"}</button>
            {proc.id && <button type="button" className="btn-secondary" onClick={() => setProc({ name: "", speciality: SPECIALITIES[0], typicalMinutes: "60", defaultCharge: "", active: true })}>Cancel</button>}
          </div>
        </form>
        <div className="card p-0">
          {procedures === null ? <Loading /> : procedures.length === 0 ? <Empty>No procedures yet.</Empty> : (
            <table className="w-full text-left text-sm">
              <thead className="register-head"><tr><th className="px-4">Procedure</th><th className="px-4 text-right">Usual time</th><th className="px-4 text-right">Charge</th><th className="px-4" /></tr></thead>
              {grouped.map(([sp, list]) => (
                <tbody key={sp} className="divide-y divide-rule">
                  <tr><td colSpan={4} className="bg-paper px-4 py-1.5 text-[13px] font-medium text-slate-500">{sp}</td></tr>
                  {list.map((p) => (
                    <tr key={p.id} className={p.active ? "" : "text-slate-400"}>
                      <td className="px-4 py-2">{p.name}{!p.active && " (not offered)"}</td>
                      <td className="px-4 py-2 text-right tabular-nums">{p.typicalMinutes} min</td>
                      <td className="px-4 py-2 text-right tabular-nums">{formatINR(p.defaultCharge)}</td>
                      <td className="px-4 py-2 text-right">
                        <button className="text-brand-600 hover:underline" onClick={() => { setProc({ id: p.id, name: p.name, speciality: p.speciality, typicalMinutes: String(p.typicalMinutes), defaultCharge: String(p.defaultCharge), active: p.active }); window.scrollTo({ top: 0, behavior: "smooth" }); }}>Edit</button>
                      </td>
                    </tr>
                  ))}
                </tbody>
              ))}
            </table>
          )}
        </div>
      </section>
    </div>
  );
}
