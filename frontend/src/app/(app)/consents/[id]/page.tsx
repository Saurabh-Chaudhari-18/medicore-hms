"use client";

import { Pencil, Printer } from "lucide-react";
import Link from "next/link";
import { useParams } from "next/navigation";
import { FormEvent, useCallback, useEffect, useState } from "react";
import { Badge, ErrorBanner, Field, Loading, PageHeader, SuccessBanner } from "@/components/ui";
import { api } from "@/lib/api";
import { istToInstant, messageOf, nowLocalInput } from "@/lib/clinical";
import { ageGender, formatDateTime } from "@/lib/format";
import { consentBadge, consentStatusLabel, RELATIONSHIPS } from "@/lib/legal";
import type { ConsentBlank, ConsentDetail, ConsentWitness } from "@/lib/types";

/** One consent: its text as printed, recording the signed paper form, and withdrawal. */
export default function ConsentPage() {
  const { id } = useParams<{ id: string }>();
  const [d, setD] = useState<ConsentDetail | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [editing, setEditing] = useState(false);
  const [withdrawing, setWithdrawing] = useState(false);

  const load = useCallback(() => {
    api<ConsentDetail>(`/consents/${id}`).then(setD).catch((err) => setError(messageOf(err, "Could not load the consent")));
  }, [id]);
  useEffect(() => {
    load();
    if (window.location.search.includes("prepared=1")) setNotice("Consent prepared. Print it, have it signed, then record the signature here.");
  }, [load]);

  async function post(path: string, body: object, done: string) {
    setError(null);
    try {
      setD(await api<ConsentDetail>(`/consents/${id}/${path}`, { method: "POST", body: JSON.stringify(body) }));
      setNotice(done);
      setWithdrawing(false);
    } catch (err) { setError(messageOf(err, "Could not save")); }
    window.scrollTo({ top: 0, behavior: "smooth" });
  }

  if (!d) return error ? <ErrorBanner message={error} /> : <Loading />;
  const c = d.consent;
  const back = c.surgeryId ? `/ot/${c.surgeryId}` : c.admissionId ? `/ipd/${c.admissionId}` : `/patients/${c.patientId}`;

  return (
    <div className="max-w-6xl">
      <PageHeader
        title={c.title}
        subtitle={<span className="inline-flex flex-wrap gap-x-4 gap-y-1"><span>{c.patientName}, {c.uhid}, {ageGender(d.age, d.gender)}</span>
          <span>{c.consentNumber}</span>{c.surgeryNumber && <span>For {c.surgeryNumber}</span>}{c.admissionNumber && !c.surgeryNumber && <span>Admission {c.admissionNumber}</span>}</span>}
        actions={<>
          <Link href={`/print/consent/${c.id}`} className={c.status === "PREPARED" && c.printCount === 0 ? "btn-primary" : "btn-secondary"}>
            <Printer className="h-4 w-4" aria-hidden />{c.printCount === 0 ? "Print for signing" : "Print again"}
          </Link>
          {c.status === "PREPARED" && d.canRecord && !editing && <button className="btn-secondary" onClick={() => setEditing(true)}><Pencil className="h-4 w-4" aria-hidden />Change blanks</button>}
          <Link href={back} className="btn-secondary">Back</Link>
        </>}
      />
      <SuccessBanner message={notice} />
      <ErrorBanner message={error} />

      <div className="grid items-start gap-6 lg:grid-cols-[1fr_340px]">
        <div className="min-w-0 space-y-5">
          {editing ? <EditBlanks d={d} onSaved={(n) => { setD(n); setEditing(false); setNotice("Blanks changed. Print the form again before it is signed."); }} onCancel={() => setEditing(false)} onError={setError} />
            : (
              <section className="card">
                <p lang={c.language} className="whitespace-pre-line text-[15px] leading-relaxed">{d.body}</p>
                <p className="mt-4 border-t border-rule pt-3 text-xs text-slate-500">
                  Form version {c.templateVersion}, {c.language === "mr" ? "Marathi" : "English"}. This is the text as printed; later changes to the form do not change it.
                </p>
              </section>
            )}
        </div>
        <aside className="space-y-4">
          <section className="card space-y-3 text-sm">
            <div className="flex items-center justify-between">
              <span className="font-semibold">Status</span>
              <Badge value={consentBadge[c.status]} label={consentStatusLabel[c.status]} />
            </div>
            <dl className="space-y-2">
              <Item label="Prepared" value={`${formatDateTime(c.createdAt)}${c.createdByName ? `, ${c.createdByName}` : ""}`} />
              <Item label="Printed" value={c.printCount ? `${c.printCount} time${c.printCount === 1 ? "" : "s"}, first ${formatDateTime(d.firstPrintedAt)}` : "Not yet"} />
              {c.signedAt && <Item label="Signed" value={`${formatDateTime(c.signedAt)} by ${c.signerName} (${c.signerRelationship})`} />}
              {d.witnessName && <Item label="Witness" value={d.witnessName} />}
              {d.interpreterName && <Item label="Interpreter" value={d.interpreterName} />}
              {d.signedRecordedByName && <Item label="Recorded by" value={`${d.signedRecordedByName}, ${formatDateTime(d.signedRecordedAt)}`} />}
              {c.withdrawnAt && <Item label="Withdrawn" value={`${formatDateTime(c.withdrawnAt)}${d.withdrawnByName ? `, ${d.withdrawnByName}` : ""}: ${c.withdrawnReason}`} />}
            </dl>
            {c.status === "SIGNED" && <p className="text-xs text-slate-500">Signed consents are locked. If it no longer stands, withdraw it with a reason and prepare a new one.</p>}
          </section>
          {c.status === "PREPARED" && d.canRecord && <RecordSigned d={d} onSave={(body) => post("signed", body, "Recorded as signed. The consent is now locked.")} />}
          {d.canWithdraw && (
            <section className="card space-y-2 text-sm">
              {!withdrawing ? (
                <button className="btn-secondary w-full" onClick={() => setWithdrawing(true)}>{c.status === "SIGNED" ? "Withdraw consent" : "Withdraw this form"}</button>
              ) : <Withdraw onSave={(reason) => post("withdraw", { reason }, "Consent withdrawn. It stays on record with the reason.")} onCancel={() => setWithdrawing(false)} />}
            </section>
          )}
        </aside>
      </div>
    </div>
  );
}

function Item({ label, value }: { label: string; value: string | null }) {
  return <div><dt className="text-[13px] text-slate-500">{label}</dt><dd>{value || "—"}</dd></div>;
}

function RecordSigned({ d, onSave }: { d: ConsentDetail; onSave: (body: object) => void }) {
  const [witnesses, setWitnesses] = useState<ConsentWitness[]>([]);
  const self = d.fields.guardianRelationship === "Self" || d.fields.guardianRelationship === "स्वतः";
  const [f, setF] = useState({ signerName: d.fields.guardianName ?? "", signerRelationship: self || !d.fields.guardianRelationship ? "Self" : "Other relative",
    witnessUserId: "", at: nowLocalInput(), interpreterName: "" });
  useEffect(() => { api<ConsentWitness[]>("/consents/witnesses").then(setWitnesses).catch(() => setWitnesses([])); }, []);
  const printed = d.consent.printCount > 0;
  function submit(e: FormEvent) {
    e.preventDefault();
    onSave({ signerName: f.signerName, signerRelationship: f.signerRelationship, witnessUserId: f.witnessUserId, signedAt: istToInstant(f.at),
      interpreterName: f.interpreterName || null });
  }
  return (
    <form onSubmit={submit} className="card space-y-3 text-sm">
      <h2 className="font-semibold">Record the signed form</h2>
      {!printed && <p className="text-marigold-700">Print the form first: the patient or guardian signs the printed paper.</p>}
      <Field label="Signed by"><input className="input" required maxLength={150} value={f.signerName} onChange={(e) => setF({ ...f, signerName: e.target.value })} /></Field>
      <Field label="Relationship to the patient">
        <select className="input" value={f.signerRelationship} onChange={(e) => setF({ ...f, signerRelationship: e.target.value })}>
          {RELATIONSHIPS.map((r) => <option key={r}>{r}</option>)}
        </select>
      </Field>
      <Field label="Witness (staff)">
        <select className="input" required value={f.witnessUserId} onChange={(e) => setF({ ...f, witnessUserId: e.target.value })}>
          <option value="">Choose…</option>
          {witnesses.map((w) => <option key={w.id} value={w.id}>{w.fullName}</option>)}
        </select>
      </Field>
      <Field label="Date and time signed"><input type="datetime-local" className="input" required value={f.at} onChange={(e) => setF({ ...f, at: e.target.value })} /></Field>
      {d.interpreterNeeded && (
        <Field label="Interpreter" hint={`The form is in ${d.consent.language === "mr" ? "Marathi" : "English"} and the patient reads ${d.patientLanguage === "mr" ? "Marathi" : "English"}. Who explained it?`}>
          <input className="input" required maxLength={150} value={f.interpreterName} onChange={(e) => setF({ ...f, interpreterName: e.target.value })} />
        </Field>
      )}
      <button className="btn-primary w-full" disabled={!printed}>Record as signed</button>
      <p className="text-xs text-slate-500">Keep the signed paper in the patient&apos;s file. Once recorded, the consent is locked.</p>
    </form>
  );
}

function Withdraw({ onSave, onCancel }: { onSave: (reason: string) => void; onCancel: () => void }) {
  const [reason, setReason] = useState("");
  return (
    <div className="space-y-2">
      <Field label="Reason"><input className="input" maxLength={500} value={reason} onChange={(e) => setReason(e.target.value)} placeholder="For example: patient refused after talking to the family" /></Field>
      <div className="flex gap-2">
        <button className="btn-primary" disabled={!reason.trim()} onClick={() => onSave(reason)}>Withdraw</button>
        <button className="btn-secondary" onClick={onCancel}>Keep it</button>
      </div>
    </div>
  );
}

function EditBlanks({ d, onSaved, onCancel, onError }: { d: ConsentDetail; onSaved: (d: ConsentDetail) => void; onCancel: () => void; onError: (m: string) => void }) {
  const [labels, setLabels] = useState<ConsentBlank[]>([]);
  const [fields, setFields] = useState<Record<string, string>>(d.fields);
  const [language, setLanguage] = useState(d.consent.language);
  useEffect(() => { api<ConsentBlank[]>("/consent-templates/blanks").then(setLabels).catch(() => setLabels([])); }, []);
  async function save(e: FormEvent) {
    e.preventDefault();
    try {
      onSaved(await api<ConsentDetail>(`/consents/${d.consent.id}`, { method: "PUT", body: JSON.stringify({ language, fields }) }));
    } catch (err) { onError(messageOf(err, "Could not save the blanks")); }
  }
  return (
    <form onSubmit={save} className="card space-y-3">
      <h2 className="font-semibold">Change the blanks</h2>
      <Field label="Language">
        <select className="input" value={language} onChange={(e) => setLanguage(e.target.value as "en" | "mr")}><option value="mr">मराठी (Marathi)</option><option value="en">English</option></select>
      </Field>
      {labels.filter((b) => d.blanks.includes(b.key)).map((b) => (
        <Field key={b.key} label={b.label}>
          <input className="input" maxLength={2000} value={fields[b.key] ?? ""} onChange={(e) => setFields({ ...fields, [b.key]: e.target.value })} />
        </Field>
      ))}
      <p className="text-xs text-slate-500">The same version of the form is used. Anything left empty prints as a line to fill by hand.</p>
      <div className="flex gap-2"><button className="btn-primary">Save blanks</button><button type="button" className="btn-secondary" onClick={onCancel}>Cancel</button></div>
    </form>
  );
}
