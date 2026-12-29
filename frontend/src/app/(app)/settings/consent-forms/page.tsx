"use client";

import { useCallback, useEffect, useState } from "react";
import { ErrorBanner, Field, Loading, PageHeader, SuccessBanner } from "@/components/ui";
import { api } from "@/lib/api";
import { messageOf } from "@/lib/clinical";
import { formatDateTime } from "@/lib/format";
import type { ConsentBlank, ConsentTemplate } from "@/lib/types";

const AUTO = ["patientName", "age", "gender", "uhid", "hospitalName"];

/**
 * The hospital's consent wording, in English and Marathi. Saving makes a new version; every consent already made keeps
 * the text it was printed with.
 */
export default function ConsentFormsPage() {
  const [templates, setTemplates] = useState<ConsentTemplate[] | null>(null);
  const [blanks, setBlanks] = useState<ConsentBlank[]>([]);
  const [kind, setKind] = useState("GENERAL");
  const [versions, setVersions] = useState<ConsentTemplate[]>([]);
  const [viewing, setViewing] = useState<ConsentTemplate | null>(null);
  const [f, setF] = useState({ titleEn: "", titleMr: "", bodyEn: "", bodyMr: "", changeNote: "" });
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  const load = useCallback(() => {
    api<ConsentTemplate[]>("/consent-templates").then(setTemplates).catch((err) => setError(messageOf(err, "Could not load the forms")));
  }, []);
  useEffect(() => {
    load();
    api<ConsentBlank[]>("/consent-templates/blanks").then(setBlanks).catch(() => undefined);
  }, [load]);
  const current = templates?.find((t) => t.kind === kind) ?? null;
  useEffect(() => {
    if (!current) return;
    setF({ titleEn: current.titleEn, titleMr: current.titleMr, bodyEn: current.bodyEn, bodyMr: current.bodyMr, changeNote: "" });
    setViewing(null);
    api<ConsentTemplate[]>(`/consent-templates/${kind}/versions`).then(setVersions).catch(() => setVersions([]));
  }, [current, kind]);

  async function save() {
    setError(null);
    try {
      const t = await api<ConsentTemplate>(`/consent-templates/${kind}`, { method: "PUT", body: JSON.stringify({ ...f, changeNote: f.changeNote || null }) });
      setNotice(`Saved as version ${t.version}. New consents use it; consents already made keep their own text.`);
      load();
    } catch (err) { setError(messageOf(err, "Could not save the wording")); }
    window.scrollTo({ top: 0, behavior: "smooth" });
  }

  if (!templates) return error ? <ErrorBanner message={error} /> : <Loading />;
  const changed = current && (f.titleEn !== current.titleEn || f.titleMr !== current.titleMr || f.bodyEn !== current.bodyEn || f.bodyMr !== current.bodyMr);
  return (
    <div>
      <PageHeader title="Consent forms" subtitle="The wording printed on each consent form, in English and Marathi. Saving keeps the earlier version: consents already made keep their own text." />
      <SuccessBanner message={notice} />
      <ErrorBanner message={error} />
      <p className="mb-5 rounded-md border border-amber-200 border-l-4 border-l-amber-500 bg-amber-50 px-4 py-2.5 text-sm text-amber-900">
        The built-in Marathi wording is a careful draft, not a legal text. Have it checked by the hospital&apos;s legal adviser and by Marathi readers before use.
      </p>
      <div className="grid items-start gap-6 lg:grid-cols-[260px_1fr]">
        <nav className="card p-2">
          <ul>
            {templates.map((t) => (
              <li key={t.kind}>
                <button onClick={() => { setKind(t.kind); setNotice(null); }}
                        className={`w-full rounded px-3 py-2 text-left text-sm ${kind === t.kind ? "bg-brand-50 font-medium text-brand-800" : "hover:bg-paper"}`}>
                  {t.kindLabel}<span className="block text-xs text-slate-500">Version {t.version}</span>
                </button>
              </li>
            ))}
          </ul>
        </nav>
        {current && (
          <div className="space-y-5">
            {viewing ? (
              <section className="card space-y-3">
                <div className="flex items-center justify-between"><h2 className="font-semibold">Version {viewing.version} (read only)</h2>
                  <button className="text-sm text-brand-600 hover:underline" onClick={() => setViewing(null)}>Back to editing</button></div>
                <div className="grid gap-4 md:grid-cols-2">
                  <p className="whitespace-pre-line text-sm">{viewing.bodyEn}</p>
                  <p lang="mr" className="whitespace-pre-line text-sm">{viewing.bodyMr}</p>
                </div>
              </section>
            ) : (
              <section className="card space-y-4">
                <div className="grid gap-4 md:grid-cols-2">
                  <Field label="Title (English)"><input className="input" maxLength={200} value={f.titleEn} onChange={(e) => setF({ ...f, titleEn: e.target.value })} /></Field>
                  <Field label="Title (Marathi)"><input lang="mr" className="input" maxLength={200} value={f.titleMr} onChange={(e) => setF({ ...f, titleMr: e.target.value })} /></Field>
                  <Field label="Wording (English)"><textarea className="input min-h-[28rem] text-sm" maxLength={20000} value={f.bodyEn} onChange={(e) => setF({ ...f, bodyEn: e.target.value })} /></Field>
                  <Field label="Wording (Marathi)"><textarea lang="mr" className="input min-h-[28rem] text-sm" maxLength={20000} value={f.bodyMr} onChange={(e) => setF({ ...f, bodyMr: e.target.value })} /></Field>
                </div>
                <div className="rounded-md bg-paper px-3 py-2 text-xs text-slate-600">
                  <p className="mb-1 font-medium text-ink">Blanks you can use</p>
                  <p>Filled from the records: {AUTO.map((b) => <code key={b} className="mr-2">{`{{${b}}}`}</code>)}</p>
                  <p>Filled by staff: {blanks.map((b) => <span key={b.key} className="mr-3 inline-block"><code>{`{{${b.key}}}`}</code> {b.label.toLowerCase()}</span>)}</p>
                </div>
                <Field label="What changed" hint="Kept with the version, for the record">
                  <input className="input" maxLength={300} value={f.changeNote} onChange={(e) => setF({ ...f, changeNote: e.target.value })} />
                </Field>
                <button className="btn-primary" disabled={!changed} onClick={save}>Save as version {current.version + 1}</button>
              </section>
            )}
            <section className="card space-y-2 text-sm">
              <h2 className="font-semibold">Versions</h2>
              <ul className="divide-y divide-rule">
                {versions.map((v) => (
                  <li key={v.id} className="flex flex-wrap items-center justify-between gap-2 py-2">
                    <span><b>Version {v.version}</b>, {formatDateTime(v.createdAt)}{v.createdByName ? `, ${v.createdByName}` : ""}
                      {v.changeNote && <span className="block text-xs text-slate-500">{v.changeNote}</span>}</span>
                    <span className="flex items-center gap-3 text-slate-500">{v.consentsMade} consent{v.consentsMade === 1 ? "" : "s"} made
                      <button className="text-brand-600 hover:underline" onClick={() => setViewing(v)}>Read</button></span>
                  </li>
                ))}
              </ul>
            </section>
          </div>
        )}
      </div>
    </div>
  );
}
