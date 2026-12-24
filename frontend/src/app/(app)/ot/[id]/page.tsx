"use client";

import { Check, FileText, Pencil, Printer, TriangleAlert } from "lucide-react";
import Link from "next/link";
import { useParams } from "next/navigation";
import { FormEvent, useCallback, useEffect, useState } from "react";
import { Badge, ErrorBanner, Field, Loading, PageHeader, SuccessBanner } from "@/components/ui";
import { api } from "@/lib/api";
import {
  anaesthesiaLabel, checklistOptionLabel, istToInstant, longDate, messageOf, nowLocalInput, phaseShort, surgeryBadge,
  surgeryStatusLabel,
} from "@/lib/clinical";
import { ageGender, formatDateTime, formatRupees, formatShortDateTime, formatTime } from "@/lib/format";
import { useSession } from "@/lib/session";
import type { ChecklistPhase, ClinicalAmendment, OperationNote, SurgeryDetail } from "@/lib/types";

export default function SurgeryPage() {
  const { id } = useParams<{ id: string }>();
  const [d, setD] = useState<SurgeryDetail | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  const load = useCallback(() => {
    api<SurgeryDetail>(`/ot/surgeries/${id}`).then(setD).catch((err) => setError(messageOf(err, "Could not load the surgery")));
  }, [id]);
  useEffect(() => {
    load();
    if (typeof window !== "undefined" && window.location.search.includes("booked=1")) setNotice("Surgery booked. It is on the theatre list.");
  }, [load]);

  async function act(path: string, body: object | null, done: string) {
    setError(null);
    try {
      const r = await api<SurgeryDetail>(`/ot/surgeries/${id}/${path}`, { method: "POST", body: body ? JSON.stringify(body) : undefined });
      setD(r); setNotice(done);
      window.scrollTo({ top: 0, behavior: "smooth" });
    } catch (err) {
      setError(messageOf(err, "Could not save"));
      window.scrollTo({ top: 0, behavior: "smooth" });
    }
  }

  if (!d) return error ? <ErrorBanner message={error} /> : <Loading />;
  const s = d.surgery;
  const doneCount = d.checklist.filter((c) => c.completedAt).length;

  return (
    <div>
      <PageHeader
        title={s.plannedProcedure}
        subtitle={<>{s.patientName} · {ageGender(s.age, s.gender)} · {s.uhid} · {s.surgeryNumber}</>}
        actions={<>
          {s.status === "SCHEDULED" && <Link href={`/ot/book?edit=${s.id}`} className="btn-secondary"><Pencil className="h-4 w-4" aria-hidden />Change booking</Link>}
          {d.note && <Link href={`/print/operation-note/${s.id}`} className="btn-secondary"><Printer className="h-4 w-4" aria-hidden />Print operation note</Link>}
          <Link href="/ot" className="btn-secondary">Theatre list</Link>
        </>}
      />
      <SuccessBanner message={notice} />
      <ErrorBanner message={error} />
      {d.allergies && (
        <div className="mb-5 flex items-center gap-2 rounded-md border border-red-200 bg-red-50 px-4 py-2.5 text-sm text-red-800">
          <TriangleAlert className="h-4 w-4 shrink-0" aria-hidden /><span><span className="font-semibold">Allergies:</span> {d.allergies}</span>
        </div>
      )}

      <Steps d={d} />

      <div className="grid items-start gap-6 xl:grid-cols-[1fr_320px]">
        <div className="min-w-0 space-y-5">
          <ConsentCard d={d} onSave={(body, msg) => act("consent", body, msg)} />
          {(s.status === "IN_THEATRE" || s.status === "COMPLETED") && d.checklist.map((phase, i) => (
            <ChecklistCard key={phase.phase} phase={phase} open={s.status === "IN_THEATRE" && !phase.completedAt && (i === 0 || !!d.checklist[i - 1].completedAt)}
                           onSave={(answers, remarks) => act(`checklist/${phase.phase}`, { answers, remarks: remarks || null }, `${phaseShort[phase.phase]} recorded.`)} />
          ))}
          {(s.status === "IN_THEATRE" || s.status === "COMPLETED") && <NoteCard d={d} onSaved={(r, msg) => { setD(r); setNotice(msg); }} onError={setError} />}
          {s.status === "SCHEDULED" && (
            <div className="card text-sm text-slate-500">The WHO safety checklist and the operation note open once the patient is moved into theatre.</div>
          )}
        </div>

        <aside className="card space-y-4 text-sm xl:sticky xl:top-24">
          <div className="flex items-center justify-between">
            <span className="font-condensed text-2xl font-semibold leading-none">{formatTime(s.startTime)}–{formatTime(s.endTime)}</span>
            <Badge value={surgeryBadge[s.status]} label={surgeryStatusLabel[s.status]} />
          </div>
          <p className="text-slate-500">{longDate(s.scheduledDate)} · {s.otRoomName}{s.priority === "EMERGENCY" ? " · emergency" : ""}</p>
          <dl className="space-y-3 border-t border-rule pt-3">
            <Item label="Procedure (from the list)" value={s.procedureName} />
            {d.preOpDiagnosis && <Item label="Pre-operative diagnosis" value={d.preOpDiagnosis} />}
            <Item label="Surgeon" value={s.surgeonName} />
            <Item label="Assistant" value={s.assistantName} />
            <Item label="Anaesthesia" value={`${anaesthesiaLabel[s.anaesthesiaType] ?? s.anaesthesiaType}${s.anaesthetistName ? `, ${s.anaesthetistName}` : ""}`} />
            {d.bloodGroup && <Item label="Blood group" value={d.bloodGroup} />}
            <Item label="Inpatient" value={s.admissionId ? `Bed ${s.bedCode ?? "—"}` : "Not admitted"} />
            {s.startedAt && <Item label="Into theatre" value={formatShortDateTime(s.startedAt)} />}
            {s.completedAt && <Item label="Completed" value={`${formatShortDateTime(s.completedAt)}${d.completedByName ? `, ${d.completedByName}` : ""}`} />}
            <Item label="Theatre charge" value={`${formatRupees(s.chargeAmount)} · ${d.chargePosted ? "on the IPD bill" : s.admissionId ? "goes on the bill when completed" : "not admitted: bill at the counter"}`} />
          </dl>
          {s.admissionId && <Link href={`/ipd/${s.admissionId}`} className="block border-t border-rule pt-3 text-brand-600 hover:underline">Open admission</Link>}
          <Actions d={d} doneCount={doneCount} act={act} />
        </aside>
      </div>
    </div>
  );
}

function Item({ label, value }: { label: string; value: string | null | undefined }) {
  return <div><dt className="text-[13px] text-slate-500">{label}</dt><dd>{value || "—"}</dd></div>;
}

function Steps({ d }: { d: SurgeryDetail }) {
  const s = d.surgery;
  const done = (p: string) => d.checklist.some((c) => c.phase === p && c.completedAt);
  const steps: [string, boolean][] = [
    ["Consent", !!d.consent],
    ["In theatre", s.status === "IN_THEATRE" || s.status === "COMPLETED"],
    ["Sign in", done("SIGN_IN")],
    ["Time out", done("TIME_OUT")],
    ["Sign out", done("SIGN_OUT")],
    ["Completed", s.status === "COMPLETED"],
  ];
  if (s.status === "CANCELLED") {
    return (
      <div className="mb-5 rounded-md border border-rule bg-white px-4 py-3 text-sm">
        <span className="font-medium">Cancelled</span>{d.cancelledByName ? ` by ${d.cancelledByName}` : ""}: {s.cancelReason}
      </div>
    );
  }
  return (
    <ol className="mb-5 grid grid-cols-3 overflow-hidden rounded-lg border border-rule bg-white text-sm sm:grid-cols-6">
      {steps.map(([label, ok], i) => (
        <li key={label} className={`flex items-center gap-2 px-3 py-2.5 ${i > 0 ? "border-l border-rule" : ""} ${ok ? "text-emerald-800" : "text-slate-500"}`}>
          <span className={`flex h-5 w-5 shrink-0 items-center justify-center rounded-full text-[11px] ${ok ? "bg-emerald-600 text-white" : "bg-paper ring-1 ring-inset ring-rule"}`}>
            {ok ? <Check className="h-3 w-3" aria-hidden /> : i + 1}
          </span>
          {label}
        </li>
      ))}
    </ol>
  );
}

function Actions({ d, doneCount, act }: { d: SurgeryDetail; doneCount: number; act: (p: string, b: object | null, m: string) => void }) {
  const s = d.surgery;
  const [cancelling, setCancelling] = useState(false);
  const [reason, setReason] = useState("");
  if (s.status === "COMPLETED" || s.status === "CANCELLED") return null;
  return (
    <div className="space-y-2 border-t border-rule pt-3">
      {s.status === "SCHEDULED" && (
        <button className="btn-primary w-full" disabled={!d.consent} onClick={() => act("start", null, "Patient is in theatre. Do the sign in before induction.")}>
          Move patient into theatre
        </button>
      )}
      {s.status === "SCHEDULED" && !d.consent && <p className="text-xs text-slate-500">Record consent first.</p>}
      {s.status === "IN_THEATRE" && (
        <>
          <button className="btn-primary w-full" disabled={doneCount < 3}
                  onClick={() => act("complete", null, s.admissionId ? "Surgery completed. The theatre charge is on the IPD bill." : "Surgery completed.")}>
            Mark surgery completed
          </button>
          {doneCount < 3 && <p className="text-xs text-slate-500">All three parts of the safety checklist are needed first ({doneCount} of 3 done).</p>}
        </>
      )}
      {!cancelling ? (
        <button className="btn-secondary w-full" onClick={() => setCancelling(true)}>Cancel surgery</button>
      ) : (
        <div className="space-y-2 rounded-md border border-rule bg-paper p-3">
          <Field label="Reason for cancelling">
            <input className="input" maxLength={300} value={reason} onChange={(e) => setReason(e.target.value)} placeholder="For example: patient has fever, postponed" />
          </Field>
          <div className="flex gap-2">
            <button className="btn-primary" disabled={!reason.trim()} onClick={() => act("cancel", { reason }, "Surgery cancelled. The theatre slot is free.")}>Cancel surgery</button>
            <button className="btn-secondary" onClick={() => setCancelling(false)}>Keep it</button>
          </div>
        </div>
      )}
    </div>
  );
}

// ---------------------------------------------------------------- consent

function ConsentCard({ d, onSave }: { d: SurgeryDetail; onSave: (body: object, msg: string) => void }) {
  const c = d.consent;
  const editable = d.surgery.status === "SCHEDULED" || d.surgery.status === "IN_THEATRE";
  const [editing, setEditing] = useState(!c && editable);
  const [f, setF] = useState({ givenBy: c?.givenBy ?? "", relationship: c?.relationship ?? "Self", at: nowLocalInput(), witness: c?.witness ?? "", reason: "" });
  useEffect(() => { setEditing(!d.consent && editable); }, [d.consent, editable]);

  function submit(e: FormEvent) {
    e.preventDefault();
    onSave({ givenBy: f.givenBy, relationship: f.relationship, consentAt: istToInstant(f.at), witness: f.witness, correctionReason: c ? f.reason : null },
      c ? "Consent corrected. The earlier entry is kept." : "Consent recorded.");
  }
  return (
    <section className="card space-y-3">
      <div className="flex items-center justify-between">
        <h2 className="font-semibold">Informed consent</h2>
        {c && editable && !editing && <button className="text-sm text-brand-600 hover:underline" onClick={() => setEditing(true)}>Correct</button>}
      </div>
      {c && !editing && (
        <p className="text-sm">
          Given by <b>{c.givenBy}</b> ({c.relationship}) on {formatDateTime(c.consentAt)}, witnessed by {c.witness}.
          {c.recordedByName && <span className="text-slate-500"> Recorded by {c.recordedByName}.</span>}
        </p>
      )}
      {!c && !editing && <p className="text-sm text-slate-500">No consent recorded.</p>}
      {editing && (
        <form onSubmit={submit} className="grid gap-3 sm:grid-cols-2">
          <Field label="Consent given by"><input className="input" required maxLength={150} value={f.givenBy} onChange={(e) => setF({ ...f, givenBy: e.target.value })} placeholder="Name of the person who signed" /></Field>
          <Field label="Relationship to the patient">
            <select className="input" value={f.relationship} onChange={(e) => setF({ ...f, relationship: e.target.value })}>
              {["Self", "Husband", "Wife", "Father", "Mother", "Son", "Daughter", "Brother", "Sister", "Guardian", "Other relative"].map((x) => <option key={x}>{x}</option>)}
            </select>
          </Field>
          <Field label="Date and time signed"><input type="datetime-local" className="input" required value={f.at} onChange={(e) => setF({ ...f, at: e.target.value })} /></Field>
          <Field label="Witness"><input className="input" required maxLength={150} value={f.witness} onChange={(e) => setF({ ...f, witness: e.target.value })} placeholder="Staff member who witnessed" /></Field>
          {c && <Field label="Reason for the correction" className="sm:col-span-2"><input className="input" required maxLength={500} value={f.reason} onChange={(e) => setF({ ...f, reason: e.target.value })} /></Field>}
          <div className="flex gap-2 sm:col-span-2">
            <button className="btn-primary">{c ? "Save correction" : "Record consent"}</button>
            {c && <button type="button" className="btn-secondary" onClick={() => setEditing(false)}>Cancel</button>}
          </div>
          <p className="text-xs text-slate-500 sm:col-span-2">Keep the signed consent form in the patient's file. This records who signed it and when.</p>
        </form>
      )}
    </section>
  );
}

// ---------------------------------------------------------------- WHO checklist

function ChecklistCard({ phase, open, onSave }: { phase: ChecklistPhase; open: boolean; onSave: (a: Record<string, string>, remarks: string) => void }) {
  const [answers, setAnswers] = useState<Record<string, string>>({});
  const [remarks, setRemarks] = useState("");
  const recorded = !!phase.completedAt;
  const all = phase.items.every((i) => answers[i.key]);
  return (
    <section className={`card space-y-3 ${recorded ? "" : open ? "border-brand-100" : "opacity-70"}`}>
      <div className="flex flex-wrap items-baseline justify-between gap-2">
        <h2 className="font-semibold">{phase.title}</h2>
        {recorded
          ? <span className="text-sm text-emerald-800">Done {formatShortDateTime(phase.completedAt)} · {phase.completedByName}</span>
          : <span className="text-sm text-slate-500">{open ? "To do now" : "Waiting for the part before"}</span>}
      </div>
      <ul className="divide-y divide-rule">
        {phase.items.map((item) => (
          <li key={item.key} className="flex flex-wrap items-center justify-between gap-2 py-2 text-sm">
            <span className="min-w-0 flex-1">{item.label}</span>
            {recorded ? (
              <span className="inline-flex items-center gap-1 text-emerald-800"><Check className="h-4 w-4" aria-hidden />{checklistOptionLabel[phase.answers[item.key]] ?? phase.answers[item.key]}</span>
            ) : (
              <span className="flex flex-wrap gap-1.5">
                {item.options.map((o) => (
                  <button key={o} type="button" disabled={!open} onClick={() => setAnswers({ ...answers, [item.key]: o })}
                          className={`rounded-full border px-3 py-1 text-xs ${answers[item.key] === o ? "border-brand-600 bg-brand-600 text-white" : "border-rule bg-white hover:border-brand-500"} disabled:cursor-not-allowed`}>
                    {checklistOptionLabel[o] ?? o}
                  </button>
                ))}
              </span>
            )}
          </li>
        ))}
      </ul>
      {recorded && phase.remarks && <p className="text-sm"><span className="text-slate-500">Remarks:</span> {phase.remarks}</p>}
      {!recorded && open && (
        <>
          <Field label="Remarks" hint="Needed if there is an allergy or an equipment problem.">
            <input className="input" maxLength={500} value={remarks} onChange={(e) => setRemarks(e.target.value)} />
          </Field>
          <button className="btn-primary" disabled={!all} onClick={() => onSave(answers, remarks)}>Record {phaseShort[phase.phase].toLowerCase()}</button>
        </>
      )}
    </section>
  );
}

// ---------------------------------------------------------------- operation note

const emptyNote = { procedureDone: "", incision: "", findings: "", steps: "", implants: "", bloodLossMl: "", drains: "", specimens: "", complications: "", postOpInstructions: "" };

function noteForm(n: OperationNote | null) {
  if (!n) return emptyNote;
  return {
    procedureDone: n.procedureDone ?? "", incision: n.incision ?? "", findings: n.findings ?? "", steps: n.steps ?? "",
    implants: n.implants ?? "", bloodLossMl: n.bloodLossMl === null ? "" : String(n.bloodLossMl), drains: n.drains ?? "",
    specimens: n.specimens ?? "", complications: n.complications ?? "", postOpInstructions: n.postOpInstructions ?? "",
  };
}

function NoteCard({ d, onSaved, onError }: { d: SurgeryDetail; onSaved: (r: SurgeryDetail, msg: string) => void; onError: (m: string) => void }) {
  const n = d.note;
  const signed = n?.status === "SIGNED";
  const [editing, setEditing] = useState(d.canWriteNote && !signed);
  const [f, setF] = useState(noteForm(n));
  const [reason, setReason] = useState("");
  const [busy, setBusy] = useState(false);
  const [history, setHistory] = useState<ClinicalAmendment[] | null>(null);
  const set = (k: keyof typeof emptyNote, v: string) => setF((x) => ({ ...x, [k]: v }));

  async function save(sign: boolean) {
    setBusy(true);
    try {
      let r = await api<SurgeryDetail>(`/ot/surgeries/${d.surgery.id}/note`, { method: "PUT", body: JSON.stringify({
        ...Object.fromEntries(Object.entries(f).map(([k, v]) => [k, v === "" ? null : v])),
        bloodLossMl: f.bloodLossMl === "" ? null : Number(f.bloodLossMl), amendmentReason: signed ? reason : null,
      }) });
      if (sign) r = await api<SurgeryDetail>(`/ot/surgeries/${d.surgery.id}/note/sign`, { method: "POST" });
      onSaved(r, sign ? "Operation note signed." : signed ? "Correction saved. The earlier version is kept." : "Operation note saved as a draft.");
      setReason("");
      if (sign || signed) setEditing(false);
    } catch (err) {
      onError(messageOf(err, "Could not save the operation note"));
    }
    setBusy(false);
  }

  async function showHistory() {
    setHistory(await api<ClinicalAmendment[]>(`/ot/surgeries/${d.surgery.id}/amendments`).catch(() => []));
  }

  return (
    <section className="card space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h2 className="flex items-center gap-2 font-semibold"><FileText className="h-4 w-4" aria-hidden />Operation note</h2>
        <div className="flex items-center gap-3 text-sm">
          {n && <Badge value={signed ? "FINALIZED" : "DRAFT"} label={signed ? `Signed ${formatShortDateTime(n.signedAt)}` : "Draft"} />}
          {n && n.amendmentCount > 0 && <button className="text-brand-600 hover:underline" onClick={showHistory}>{n.amendmentCount} correction{n.amendmentCount === 1 ? "" : "s"}</button>}
          {signed && d.canWriteNote && !editing && <button className="text-brand-600 hover:underline" onClick={() => setEditing(true)}>Correct</button>}
        </div>
      </div>
      {!editing && !n && <p className="text-sm text-slate-500">{d.canWriteNote ? "" : `The operating surgeon (${d.surgery.surgeonName}) writes the note.`}</p>}
      {!editing && n && <NoteView n={n} />}
      {editing && (
        <div className="grid gap-3 sm:grid-cols-2">
          <Field label="Procedure done" className="sm:col-span-2"><input className="input" maxLength={300} value={f.procedureDone} onChange={(e) => set("procedureDone", e.target.value)} /></Field>
          <Field label="Incision"><input className="input" maxLength={200} value={f.incision} onChange={(e) => set("incision", e.target.value)} /></Field>
          <Field label="Blood loss (ml)"><input className="input" inputMode="numeric" value={f.bloodLossMl} onChange={(e) => set("bloodLossMl", e.target.value.replace(/\D/g, ""))} /></Field>
          <Field label="Findings" className="sm:col-span-2"><textarea className="input min-h-20" maxLength={6000} value={f.findings} onChange={(e) => set("findings", e.target.value)} /></Field>
          <Field label="Steps of the procedure" className="sm:col-span-2"><textarea className="input min-h-24" maxLength={8000} value={f.steps} onChange={(e) => set("steps", e.target.value)} /></Field>
          <Field label="Implants used" hint="Name, size, lot number"><input className="input" maxLength={500} value={f.implants} onChange={(e) => set("implants", e.target.value)} /></Field>
          <Field label="Drains"><input className="input" maxLength={200} value={f.drains} onChange={(e) => set("drains", e.target.value)} /></Field>
          <Field label="Specimens sent"><input className="input" maxLength={300} value={f.specimens} onChange={(e) => set("specimens", e.target.value)} placeholder="For example: gall bladder for histopathology" /></Field>
          <Field label="Complications"><input className="input" maxLength={1000} value={f.complications} onChange={(e) => set("complications", e.target.value)} placeholder="None" /></Field>
          <Field label="Post-operative instructions" className="sm:col-span-2"><textarea className="input min-h-20" maxLength={6000} value={f.postOpInstructions} onChange={(e) => set("postOpInstructions", e.target.value)} /></Field>
          {signed && <Field label="Reason for the correction" className="sm:col-span-2"><input className="input" maxLength={500} value={reason} onChange={(e) => setReason(e.target.value)} /></Field>}
          <div className="flex flex-wrap gap-2 sm:col-span-2">
            <button className="btn-primary" disabled={busy || (signed && !reason.trim())} onClick={() => save(false)}>{signed ? "Save correction" : "Save draft"}</button>
            {!signed && d.surgery.status === "COMPLETED" && <button className="btn-secondary" disabled={busy || !f.procedureDone.trim()} onClick={() => save(true)}>Save and sign</button>}
            {signed && <button className="btn-secondary" onClick={() => { setEditing(false); setF(noteForm(n)); }}>Cancel</button>}
          </div>
          {!signed && d.surgery.status !== "COMPLETED" && <p className="text-xs text-slate-500 sm:col-span-2">You can sign the note once the surgery is marked completed. After signing, any change needs a reason.</p>}
        </div>
      )}
      {history && (
        <div className="space-y-2 border-t border-rule pt-3 text-sm">
          <p className="font-medium">Earlier versions</p>
          {history.length === 0 ? <p className="text-slate-500">None.</p> : history.map((h) => (
            <div key={h.id} className="rounded-md bg-paper px-3 py-2">
              <p>{formatShortDateTime(h.createdAt)} · {h.amendedByName} · <span className="text-slate-500">{h.reason}</span></p>
              <p className="mt-1 text-xs text-slate-500">{Object.entries(h.previous).filter(([, v]) => v !== null && v !== "").map(([k, v]) => `${k}: ${String(v)}`).join(" · ")}</p>
            </div>
          ))}
        </div>
      )}
    </section>
  );
}

function NoteView({ n }: { n: OperationNote }) {
  const rows: [string, string | null][] = [
    ["Procedure done", n.procedureDone], ["Incision", n.incision], ["Findings", n.findings], ["Steps", n.steps],
    ["Implants", n.implants], ["Blood loss", n.bloodLossMl === null ? null : `${n.bloodLossMl} ml`], ["Drains", n.drains],
    ["Specimens", n.specimens], ["Complications", n.complications], ["Post-operative instructions", n.postOpInstructions],
  ];
  return (
    <dl className="grid gap-3 text-sm sm:grid-cols-2">
      {rows.filter(([, v]) => v).map(([k, v]) => (
        <div key={k} className={k === "Findings" || k === "Steps" || k.startsWith("Post") ? "sm:col-span-2" : ""}>
          <dt className="text-[13px] text-slate-500">{k}</dt><dd className="whitespace-pre-line">{v}</dd>
        </div>
      ))}
      <p className="text-xs text-slate-500 sm:col-span-2">Written by {n.writtenByName}{n.signedByName ? `, signed by ${n.signedByName}` : ""}.</p>
    </dl>
  );
}
