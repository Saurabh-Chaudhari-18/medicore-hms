"use client";

import { ChevronLeft, ChevronRight, ClipboardList, Pill, TriangleAlert, Utensils } from "lucide-react";
import Link from "next/link";
import { FormEvent, useCallback, useEffect, useState } from "react";
import { Empty, ErrorBanner, Field, Loading, PageHeader, StatStrip, SuccessBanner } from "@/components/ui";
import { HandoverNoteCard } from "@/components/ward/HandoverHistory";
import { News2Badge } from "@/components/ward/News2Badge";
import { dietText } from "@/components/ward/AdmissionDietCard";
import { api } from "@/lib/api";
import { addDays, longDate, messageOf, routeLabel } from "@/lib/clinical";
import { ageGender, formatShortDateTime } from "@/lib/format";
import { useSession } from "@/lib/session";
import type { HandoverBoard, HandoverNote, HandoverPatient, ShiftName, ShiftSlot, WardInfo, WardTask } from "@/lib/types";
import { consciousnessShort, istClock, shiftLabel, shiftMarathi } from "@/lib/ward";

const doseChip: Record<string, string> = {
  GIVEN: "border-emerald-200 bg-emerald-50 text-emerald-800",
  HELD: "border-marigold-100 bg-marigold-50 text-marigold-700",
  REFUSED: "border-marigold-100 bg-marigold-50 text-marigold-700",
  OVERDUE: "border-red-300 bg-red-50 font-semibold text-red-700",
  DUE: "border-brand-500 bg-brand-50 font-medium text-brand-700",
  UPCOMING: "border-rule bg-white text-slate-600",
};
const doseWord: Record<string, string> = { GIVEN: "given", HELD: "held", REFUSED: "refused", OVERDUE: "missed", DUE: "due now", UPCOMING: "" };

function previous(s: ShiftSlot): { date: string; shift: ShiftName } {
  if (s.shift === "MORNING") return { date: addDays(s.date, -1), shift: "NIGHT" };
  return { date: s.date, shift: s.shift === "EVENING" ? "MORNING" : "EVENING" };
}
function next(s: ShiftSlot): { date: string; shift: ShiftName } {
  if (s.shift === "NIGHT") return { date: addDays(s.date, 1), shift: "MORNING" };
  return { date: s.date, shift: s.shift === "MORNING" ? "EVENING" : "NIGHT" };
}

/** Nurse shift handover for one ward: each patient's state, and the outgoing nurse's SBAR note for the incoming nurse. */
export default function HandoverPage() {
  const me = useSession();
  const [wards, setWards] = useState<WardInfo[] | null>(null);
  const [wardId, setWardId] = useState<string>("");
  const [slot, setSlot] = useState<{ date: string; shift: ShiftName } | null>(null);
  const [board, setBoard] = useState<HandoverBoard | null>(null);
  const [onlyOpen, setOnlyOpen] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  useEffect(() => {
    api<WardInfo[]>("/ward/wards").then((w) => {
      setWards(w);
      const saved = typeof window !== "undefined" ? window.localStorage.getItem("ward.handover.ward") : null;
      setWardId(w.find((x) => x.id === saved)?.id ?? w.find((x) => x.patients > 0)?.id ?? w[0]?.id ?? "");
    }).catch((err) => setError(messageOf(err, "Could not load the wards")));
  }, []);

  const load = useCallback(() => {
    if (!wardId) return;
    const q = slot ? `?date=${slot.date}&shift=${slot.shift}` : "";
    api<HandoverBoard>(`/ward/wards/${wardId}/handover${q}`).then((b) => { setBoard(b); setError(null); })
      .catch((err) => setError(messageOf(err, "Could not load the handover")));
  }, [wardId, slot]);
  useEffect(load, [load]);

  async function receiveAll() {
    if (!board) return;
    setError(null); setNotice(null);
    try {
      const r = await api<{ received: number }>(`/ward/wards/${board.wardId}/handover/receive-all`, {
        method: "POST", body: JSON.stringify({ shiftDate: board.shift.date, shift: board.shift.shift }),
      });
      setNotice(r.received === 0 ? "Nothing left to receive." : `${r.received} handover notes marked received by you.`);
      load();
    } catch (err) { setError(messageOf(err, "Could not mark them received")); }
  }

  if (!wards) return error ? <ErrorBanner message={error} /> : <Loading />;
  const isCurrent = board && board.shift.date === board.currentShift.date && board.shift.shift === board.currentShift.shift;
  const raised = board?.patients.filter((p) => !p.news2Note && (p.lastFullNews2?.risk === "MEDIUM" || p.lastFullNews2?.risk === "HIGH")).length ?? 0;
  const overdue = board?.patients.filter((p) => p.vitalsOverdue).length ?? 0;
  const missed = board?.patients.reduce((s, p) => s + p.medicines.filter((d) => d.state === "OVERDUE").length, 0) ?? 0;
  const toReceive = board?.patients.filter((p) => p.note?.canReceive).length ?? 0;
  const shown = board?.patients.filter((p) => !onlyOpen || !p.note || !p.note.receivedAt) ?? [];

  return (
    <div>
      <PageHeader title="Ward handover"
                  subtitle={board ? <>{board.wardName}: {shiftLabel[board.shift.shift]} shift ({shiftMarathi[board.shift.shift]}), {longDate(board.shift.date)}, {istClock(board.shift.start)} to {istClock(board.shift.end)}</> : "Choose a ward"}
                  actions={<>
                    <select className="input w-auto" value={wardId} aria-label="Ward" onChange={(e) => {
                      setWardId(e.target.value); setSlot(null); window.localStorage.setItem("ward.handover.ward", e.target.value);
                    }}>
                      {wards.map((w) => <option key={w.id} value={w.id}>{w.name} ({w.patients})</option>)}
                    </select>
                    {board && <>
                      <button className="btn-secondary px-2.5" aria-label="Previous shift" onClick={() => setSlot(previous(board.shift))}><ChevronLeft className="h-4 w-4" aria-hidden /></button>
                      <button className="btn-secondary px-2.5" aria-label="Next shift" disabled={!!isCurrent} onClick={() => setSlot(next(board.shift))}><ChevronRight className="h-4 w-4" aria-hidden /></button>
                      {!isCurrent && <button className="btn-secondary" onClick={() => setSlot(null)}>This shift</button>}
                      {board.canReceive && toReceive > 0 && <button className="btn-primary" onClick={receiveAll}>Mark all {toReceive} received</button>}
                    </>}
                  </>} />
      <SuccessBanner message={notice} />
      <ErrorBanner message={error} />
      {!board ? <Loading /> : (
        <div className="space-y-5">
          <StatStrip items={[
            { label: "Patients", value: board.patients.length, hint: `${board.written} notes written, ${board.received} received` },
            { label: "NEWS2 medium or high", value: <span className={raised ? "text-red-700" : ""}>{raised}</span> },
            { label: "Vitals overdue", value: <span className={overdue ? "text-red-700" : ""}>{overdue}</span> },
            { label: "Doses missed this shift", value: <span className={missed ? "text-red-700" : ""}>{missed}</span> },
          ]} />
          <div className="flex flex-wrap items-center justify-between gap-3 text-sm">
            <p className="text-slate-600">
              {board.canWrite ? "Write one SBAR note per patient before you hand over. The nurse taking over marks each one received."
                : me.role === "NURSE" ? "Notes can be written for this shift and the one just ended." : "Doctors can read the handover; nurses write it."}
            </p>
            <label className="inline-flex items-center gap-2"><input type="checkbox" checked={onlyOpen} onChange={(e) => setOnlyOpen(e.target.checked)} />Only patients still to hand over or receive</label>
          </div>
          {shown.length === 0 && <div className="card"><Empty>{board.patients.length === 0 ? "No patients in this ward." : "Every note is written and received."}</Empty></div>}
          {shown.map((p) => <PatientRow key={p.admissionId} p={p} board={board} onSaved={load} />)}
        </div>
      )}
    </div>
  );
}

function PatientRow({ p, board, onSaved }: { p: HandoverPatient; board: HandoverBoard; onSaved: () => void }) {
  const risk = p.lastFullNews2?.risk;
  const alert = !p.news2Note && (risk === "MEDIUM" || risk === "HIGH");
  const v = p.latest;
  return (
    <section className={`overflow-hidden rounded-sheet border bg-white ${alert ? "border-red-300 border-l-4 border-l-red-700" : "border-rule"}`}>
      <div className="grid gap-0 lg:grid-cols-[230px_1fr_1.1fr]">
        <div className="border-b border-rule px-4 py-3 lg:border-b-0 lg:border-r">
          <p className="figure text-3xl">{p.bedCode}</p>
          <Link href={`/ipd/${p.admissionId}?tab=ward`} className="mt-1 block font-semibold text-brand-700 hover:underline">{p.patientName}</Link>
          <p className="text-sm text-slate-600">{ageGender(p.age, p.gender)} · {p.uhid}</p>
          <p className="mt-1 text-sm">{p.diagnosis}</p>
          <p className="text-xs text-slate-500">{p.doctorName}, since {formatShortDateTime(p.admittedAt)}</p>
          {p.allergies && <p className="mt-1.5 rounded bg-red-50 px-2 py-1 text-xs font-medium text-red-800">Allergy: {p.allergies}</p>}
        </div>

        <div className="space-y-2.5 border-b border-rule px-4 py-3 text-sm lg:border-b-0 lg:border-r">
          <div>
            <div className="flex flex-wrap items-center gap-2">
              <span className="text-[13px] text-slate-500">{v?.source === "ICU" ? "ICU chart" : "Latest vitals"}{v && `, ${istClock(v.takenAt)}`}</span>
              {v?.news2 && !p.inIcu && <News2Badge news2={p.lastFullNews2 ?? v.news2} muted={!!p.news2Note} />}
              {p.vitalsOverdue && <span className="inline-flex items-center gap-1 rounded-full bg-red-50 px-2 py-0.5 text-xs font-semibold text-red-700"><TriangleAlert className="h-3.5 w-3.5" aria-hidden />Vitals overdue</span>}
            </div>
            {v ? (
              <p className="mt-0.5 tabular-nums">
                {[v.temperatureC !== null && `T ${Number(v.temperatureC).toFixed(1)}`, v.pulse !== null && `P ${v.pulse}`,
                  v.bpSystolic !== null && `BP ${v.bpSystolic}/${v.bpDiastolic ?? "–"}`, v.respRate !== null && `RR ${v.respRate}`,
                  v.spo2 !== null && `SpO₂ ${v.spo2}%${v.onOxygen ? " on O₂" : v.onOxygen === false ? " air" : ""}`,
                  v.consciousness && consciousnessShort[v.consciousness], v.bloodSugar !== null && `Sugar ${v.bloodSugar}`].filter(Boolean).join(" · ")}
              </p>
            ) : <p className="text-slate-500">None recorded.</p>}
          </div>
          <div>
            <p className="flex items-center gap-1.5 text-[13px] text-slate-500"><Pill className="h-3.5 w-3.5" aria-hidden />Medicines this shift{p.dosesNextShift > 0 && `, ${p.dosesNextShift} doses next shift`}</p>
            {p.medicines.length === 0 ? <p className="text-slate-500">None scheduled.</p> : (
              <ul className="mt-1 flex flex-wrap gap-1.5">
                {p.medicines.map((d) => (
                  <li key={d.orderId + d.scheduledAt} className={`rounded border px-2 py-0.5 text-xs ${doseChip[d.state] ?? doseChip.UPCOMING}`} title={d.note ?? undefined}>
                    {istClock(d.scheduledAt)} {d.medicineName} {d.dose} {routeLabel[d.route] ?? d.route}{doseWord[d.state] ? `, ${doseWord[d.state]}` : ""}
                  </li>
                ))}
              </ul>
            )}
          </div>
          <div className="flex flex-wrap gap-x-6 gap-y-1">
            <p><span className="mr-1 inline-flex items-center gap-1 text-[13px] text-slate-500"><Utensils className="h-3.5 w-3.5" aria-hidden />Diet</span>
              {p.diet ? <span className={p.diet.diet === "NIL_BY_MOUTH" ? "font-semibold text-red-700" : ""}>{dietText(p.diet)}{p.diet.nbmFrom ? ` from ${formatShortDateTime(p.diet.nbmFrom)}` : ""}</span> : <span className="text-slate-500">not ordered</span>}</p>
            {!p.inIcu && <p><span className="mr-1 text-[13px] text-slate-500">I/O this shift</span>
              {p.fluids ? <span className="tabular-nums">in {p.fluids.totalIn}, out {p.fluids.totalOut} ml</span> : <span className="text-slate-500">not recorded yet</span>}</p>}
          </div>
          <Tasks p={p} />
        </div>

        <div className="px-4 py-3">
          {p.note ? <HandoverNoteCard note={p.note} canAmend={board.canWrite} onChanged={onSaved} /> : board.canWrite ? (
            <NoteForm p={p} board={board} onSaved={onSaved} />
          ) : <p className="text-sm text-slate-500">No handover note for this shift.</p>}
          {p.previousNote && !p.note && (
            <details className="mt-2 text-sm">
              <summary className="cursor-pointer text-slate-600">Last handover: {shiftLabel[p.previousNote.shift]}, {longDate(p.previousNote.shiftDate)}</summary>
              <div className="mt-1.5"><HandoverNoteCard note={p.previousNote} /></div>
            </details>
          )}
        </div>
      </div>
    </section>
  );
}

function Tasks({ p }: { p: HandoverPatient }) {
  const [tasks, setTasks] = useState<WardTask[]>(p.tasks);
  const [text, setText] = useState("");
  const [adding, setAdding] = useState(false);
  const [error, setError] = useState<string | null>(null);
  useEffect(() => setTasks(p.tasks), [p.tasks]);
  async function add(e: FormEvent) {
    e.preventDefault(); setError(null);
    try {
      const t = await api<WardTask>(`/ward/admissions/${p.admissionId}/tasks`, { method: "POST", body: JSON.stringify({ description: text }) });
      setTasks([...tasks, t]); setText(""); setAdding(false);
    } catch (err) { setError(messageOf(err, "Could not add the task")); }
  }
  async function done(id: string) {
    try {
      const t = await api<WardTask>(`/ward/tasks/${id}/done`, { method: "POST" });
      setTasks(tasks.map((x) => (x.id === id ? t : x)));
    } catch (err) { setError(messageOf(err, "Could not mark it done")); }
  }
  return (
    <div>
      <p className="flex items-center gap-1.5 text-[13px] text-slate-500"><ClipboardList className="h-3.5 w-3.5" aria-hidden />Pending
        {!adding && <button className="ml-2 text-brand-600 hover:underline" onClick={() => setAdding(true)}>Add task</button>}</p>
      <ErrorBanner message={error} />
      <ul className="mt-0.5 space-y-0.5">
        {p.pending.map((x) => <li key={x} className="text-amber-900">{x}</li>)}
        {tasks.map((t) => (
          <li key={t.id} className="flex items-start gap-2">
            <input type="checkbox" className="mt-1" checked={!!t.doneAt} disabled={!!t.doneAt} onChange={() => done(t.id)} aria-label={`Mark done: ${t.description}`} />
            <span className={t.doneAt ? "text-slate-400 line-through" : t.overdue ? "font-medium text-red-700" : ""}>
              {t.description}{t.dueAt && !t.doneAt && `, by ${istClock(t.dueAt)}`}{t.doneAt && ` (done by ${t.doneByName})`}
            </span>
          </li>
        ))}
        {p.pending.length === 0 && tasks.length === 0 && !adding && <li className="text-slate-500">Nothing pending.</li>}
      </ul>
      {adding && (
        <form onSubmit={add} className="mt-1 flex gap-2">
          <input className="input" maxLength={300} value={text} onChange={(e) => setText(e.target.value)} placeholder="Repeat sugar at 10 pm" autoFocus />
          <button className="btn-primary">Add</button>
          <button type="button" className="btn-secondary" onClick={() => setAdding(false)}>Cancel</button>
        </form>
      )}
    </div>
  );
}

function NoteForm({ p, board, onSaved }: { p: HandoverPatient; board: HandoverBoard; onSaved: () => void }) {
  const [d, setD] = useState({ situation: "", background: "", assessment: "", recommendation: "" });
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  function fromChart() {
    const v = p.latest;
    const vitals = v ? [v.temperatureC !== null && `T ${Number(v.temperatureC).toFixed(1)} °C`, v.pulse !== null && `pulse ${v.pulse}`,
      v.bpSystolic !== null && `BP ${v.bpSystolic}/${v.bpDiastolic ?? "–"}`, v.respRate !== null && `RR ${v.respRate}`,
      v.spo2 !== null && `SpO₂ ${v.spo2}%${v.onOxygen ? " on oxygen" : ""}`].filter(Boolean).join(", ") : "";
    const news = p.lastFullNews2 && !p.news2Note ? ` NEWS2 ${p.lastFullNews2.score}.` : "";
    const missed = p.medicines.filter((x) => x.state === "OVERDUE").map((x) => `${x.medicineName} ${istClock(x.scheduledAt)}`);
    setD({
      situation: d.situation || (vitals ? `${vitals}.${news}` : ""),
      background: d.background || `${p.diagnosis ?? ""}. Admitted ${formatShortDateTime(p.admittedAt)} under ${p.doctorName}.`,
      assessment: d.assessment,
      recommendation: d.recommendation || [missed.length ? `Missed doses: ${missed.join(", ")}.` : "", ...p.pending, ...p.tasks.filter((t) => !t.doneAt).map((t) => t.description)].filter(Boolean).join(" "),
    });
  }
  async function save(e: FormEvent) {
    e.preventDefault(); setBusy(true); setError(null);
    try {
      await api<HandoverNote>(`/ward/admissions/${p.admissionId}/handovers`, { method: "POST", body: JSON.stringify({ ...d, shiftDate: board.shift.date, shift: board.shift.shift }) });
      onSaved();
    } catch (err) { setError(messageOf(err, "Could not save the handover note")); }
    setBusy(false);
  }
  const box = (k: keyof typeof d, label: string, hint: string) => (
    <Field label={label}><textarea className="input min-h-14 text-sm" maxLength={1000} value={d[k]} placeholder={hint} onChange={(e) => setD({ ...d, [k]: e.target.value })} /></Field>
  );
  return (
    <form onSubmit={save} className="space-y-2">
      <div className="flex items-center justify-between">
        <p className="text-sm font-medium">SBAR handover note</p>
        <button type="button" className="text-sm text-brand-600 hover:underline" onClick={fromChart}>Start from the chart</button>
      </div>
      <ErrorBanner message={error} />
      <div className="grid gap-2 sm:grid-cols-2">
        {box("situation", "Situation *", "How the patient is now")}
        {box("background", "Background", "Diagnosis, day of stay, what was done")}
        {box("assessment", "Assessment", "Stable, better, worse; your concerns")}
        {box("recommendation", "Recommendation", "What the next shift must do and watch")}
      </div>
      <button className="btn-primary" disabled={busy}>{busy ? "Saving…" : "Save handover note"}</button>
    </form>
  );
}
