"use client";

import Link from "next/link";
import { FormEvent, useCallback, useEffect, useRef, useState } from "react";
import { ErrorBanner, Field, Loading, PageHeader, SuccessBanner } from "@/components/ui";
import { cleanPhone } from "@/components/PatientFormFields";
import { api, ApiError } from "@/lib/api";
import { formatShortDateTime } from "@/lib/format";
import { messageTypeLabel } from "@/lib/whatsapp";
import type { MessageTemplate, MessageType, MessagingSettings, PatientLanguage, WhatsAppLogEntry } from "@/lib/types";

const placeholderHelp: Record<string, string> = {
  patient: "Patient's name", doctor: "Doctor's name", department: "Department", date: "Date (with the day)",
  time: "Time", token: "Token number", hospital: "Hospital name", hospital_phone: "Hospital phone",
  medicines: "Medicines with directions, one per line", follow_up: "Next check-up date", report_no: "Lab report number",
  amount: "Amount paid", receipt_no: "Receipt number", bill_no: "Bill number", total: "Bill total", paid: "Paid so far",
  balance: "Balance due", admission_no: "Admission number", advice: "Discharge advice (shortened)",
  summary: "The day's figures",
};

export default function WhatsAppSettingsPage() {
  const [templates, setTemplates] = useState<MessageTemplate[] | null>(null);
  const [type, setType] = useState<MessageType>("APPOINTMENT_CONFIRMATION");
  const [lang, setLang] = useState<PatientLanguage>("mr");
  const [body, setBody] = useState("");
  const [sample, setSample] = useState<string>("");
  const [settings, setSettings] = useState<MessagingSettings | null>(null);
  const [recent, setRecent] = useState<WhatsAppLogEntry[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [settingsErrors, setSettingsErrors] = useState<Record<string, string>>({});
  const area = useRef<HTMLTextAreaElement>(null);

  const load = useCallback(() => {
    api<MessageTemplate[]>("/whatsapp/templates").then(setTemplates).catch(() => setError("Could not load the message wording"));
  }, []);
  useEffect(() => {
    load();
    api<MessagingSettings>("/whatsapp/settings").then(setSettings).catch(() => undefined);
    api<WhatsAppLogEntry[]>("/whatsapp/messages").then(setRecent).catch(() => setRecent([]));
  }, [load]);

  const current = templates?.find((t) => t.type === type && t.language === lang) ?? null;
  useEffect(() => { if (current) setBody(current.body); }, [current?.type, current?.language, current?.body]); // eslint-disable-line react-hooks/exhaustive-deps

  // The wording filled in with made-up values, as the patient would read it.
  useEffect(() => {
    if (!body.trim()) { setSample(""); return; }
    const timer = setTimeout(() => {
      api<{ text: string }>("/whatsapp/templates/preview", { method: "POST", body: JSON.stringify({ type, language: lang, body }) })
        .then((r) => setSample(r.text)).catch(() => undefined);
    }, 300);
    return () => clearTimeout(timer);
  }, [body, type, lang]);

  function insert(p: string) {
    const el = area.current;
    const token = `{${p}}`;
    if (!el) { setBody(body + token); return; }
    const start = el.selectionStart ?? body.length;
    const end = el.selectionEnd ?? body.length;
    setBody(body.slice(0, start) + token + body.slice(end));
    requestAnimationFrame(() => { el.focus(); el.setSelectionRange(start + token.length, start + token.length); });
  }

  async function saveWording() {
    setError(null); setNotice(null);
    try {
      await api(`/whatsapp/templates/${type}/${lang}`, { method: "PUT", body: JSON.stringify({ body }) });
      setNotice("Wording saved. The next message uses it.");
      load();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Could not save the wording");
    }
  }

  async function resetWording() {
    setError(null); setNotice(null);
    try {
      await api(`/whatsapp/templates/${type}/${lang}`, { method: "DELETE" });
      setNotice("Back to the built-in wording.");
      load();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Could not reset the wording");
    }
  }

  async function saveSettings(e: FormEvent) {
    e.preventDefault();
    if (!settings) return;
    setError(null); setNotice(null); setSettingsErrors({});
    try {
      setSettings(await api<MessagingSettings>("/whatsapp/settings", { method: "PUT", body: JSON.stringify(settings) }));
      setNotice("Settings saved.");
    } catch (err) {
      if (err instanceof ApiError) { setError(err.message); setSettingsErrors(err.fields ?? {}); }
    }
  }

  const types = Array.from(new Set((templates ?? []).map((t) => t.type)));
  const changed = current !== null && body !== current.body;

  return (
    <div className="max-w-6xl">
      <PageHeader title="WhatsApp messages"
                  subtitle="The wording of each message to patients, in Marathi and English, and the owner's number for the daily summary." />
      <SuccessBanner message={notice} />
      <ErrorBanner message={error} />
      <p className="mb-5 rounded-md border border-brand-100 bg-brand-50 px-4 py-2.5 text-sm text-brand-700">
        Messages open in WhatsApp on this computer with the text ready; a staff member presses send. They go only to patients who
        agreed, at their registered number. The Marathi wording was written for patients around Chopda: have a native Marathi
        speaker at the hospital read each message once before it is used.
      </p>

      {templates === null ? <Loading /> : (
        <div className="mb-6 grid items-start gap-5 lg:grid-cols-[240px_1fr]">
          <nav className="card p-2" aria-label="Messages">
            {types.map((t) => {
              const own = templates.filter((x) => x.type === t && x.customised).length;
              return (
                <button key={t} type="button" onClick={() => setType(t)}
                        className={`flex w-full items-center justify-between rounded-md px-3 py-2 text-left text-sm ${t === type ? "bg-brand-50 font-medium text-brand-700" : "hover:bg-paper"}`}>
                  <span>{messageTypeLabel[t]}</span>
                  {own > 0 && <span className="text-[11px] text-slate-500">edited</span>}
                </button>
              );
            })}
          </nav>
          <section className="card">
            <div className="mb-3 flex flex-wrap items-center justify-between gap-3">
              <h2 className="text-base font-semibold">{messageTypeLabel[type]}</h2>
              <div role="tablist" className="flex gap-1 rounded-md border border-rule p-0.5">
                {(["mr", "en"] as PatientLanguage[]).map((l) => (
                  <button key={l} role="tab" aria-selected={lang === l} type="button" onClick={() => setLang(l)}
                          className={`rounded px-3 py-1 text-sm ${lang === l ? "bg-ink text-white" : "text-slate-600 hover:bg-paper"}`}>
                    {l === "mr" ? "मराठी" : "English"}
                  </button>
                ))}
              </div>
            </div>
            <div className="grid gap-5 xl:grid-cols-2">
              <div>
                <Field label="Wording" hint="Click a name below to put it where the cursor is. Curly brackets are filled in for each patient.">
                  <textarea ref={area} className="input min-h-64 font-sans" lang={lang} maxLength={2000} value={body}
                            onChange={(e) => setBody(e.target.value)} />
                </Field>
                <div className="mt-3 flex flex-wrap gap-1.5">
                  {current?.placeholders.map((p) => (
                    <button key={p} type="button" onClick={() => insert(p)} title={placeholderHelp[p]}
                            className="rounded border border-rule bg-paper px-2 py-0.5 font-mono text-xs text-slate-700 hover:border-brand-500">
                      {`{${p}}`}
                    </button>
                  ))}
                </div>
                <div className="mt-4 flex flex-wrap items-center gap-2">
                  <button type="button" className="btn-primary" disabled={!changed || !body.trim()} onClick={saveWording}>Save wording</button>
                  {current?.customised && <button type="button" className="btn-secondary" onClick={resetWording}>Go back to the built-in wording</button>}
                  {changed && <button type="button" className="btn-secondary" onClick={() => current && setBody(current.body)}>Undo changes</button>}
                </div>
                {current?.customised && (
                  <p className="mt-2 text-xs text-slate-500">Hospital&apos;s own wording{current.updatedByName ? `, changed by ${current.updatedByName}` : ""}{current.updatedAt ? ` on ${formatShortDateTime(current.updatedAt)}` : ""}.</p>
                )}
              </div>
              <div>
                <p className="mb-1 text-sm font-medium">How the patient sees it</p>
                <p className="mb-2 text-xs text-slate-500">With made-up sample details</p>
                <pre lang={lang} className="min-h-64 whitespace-pre-wrap rounded-lg border border-rule bg-paper p-4 font-sans text-sm text-ink">{sample}</pre>
              </div>
            </div>
          </section>
        </div>
      )}

      <div className="grid items-start gap-5 lg:grid-cols-2">
        <form onSubmit={saveSettings} className="card space-y-4">
          <h2 className="text-base font-semibold">Hospital and owner</h2>
          {settings === null ? <Loading /> : (
            <>
              <Field label="Hospital name in Marathi" hint="Used in Marathi messages. Leave empty to use the English name." error={settingsErrors.hospitalNameMr}>
                <input className="input" lang="mr" maxLength={200} value={settings.hospitalNameMr ?? ""}
                       onChange={(e) => setSettings({ ...settings, hospitalNameMr: e.target.value })} />
              </Field>
              <div className="grid gap-4 sm:grid-cols-2">
                <Field label="Owner's name" error={settingsErrors.ownerName}>
                  <input className="input" maxLength={150} value={settings.ownerName ?? ""}
                         onChange={(e) => setSettings({ ...settings, ownerName: e.target.value })} />
                </Field>
                <Field label="Owner's WhatsApp number" hint="10 digits. Receives the daily summary." error={settingsErrors.ownerPhone}>
                  <input className="input" inputMode="tel" value={settings.ownerPhone ?? ""}
                         onChange={(e) => setSettings({ ...settings, ownerPhone: e.target.value })}
                         onBlur={(e) => setSettings({ ...settings, ownerPhone: cleanPhone(e.target.value) })} />
                </Field>
              </div>
              <Field label="Daily summary language">
                <select className="input" value={settings.ownerLanguage}
                        onChange={(e) => setSettings({ ...settings, ownerLanguage: e.target.value as PatientLanguage })}>
                  <option value="en">English</option>
                  <option value="mr">मराठी (Marathi)</option>
                </select>
              </Field>
              <div className="flex items-center gap-3">
                <button className="btn-primary">Save settings</button>
                <Link href="/daily-summary" className="text-sm text-brand-600 hover:underline">Open the daily summary</Link>
              </div>
            </>
          )}
        </form>

        <section className="card p-0">
          <h2 className="border-b border-rule px-5 py-3 text-base font-semibold">Latest messages</h2>
          {recent === null ? <Loading /> : recent.length === 0 ? <p className="px-5 py-6 text-sm text-slate-500">No messages yet.</p> : (
            <ul className="max-h-96 divide-y divide-rule overflow-y-auto text-sm">
              {recent.slice(0, 40).map((m) => (
                <li key={m.id} className="px-5 py-2">
                  <p>
                    <span className="font-medium">{messageTypeLabel[m.type] ?? m.label}</span>
                    {m.patientId && <> · <Link href={`/patients/${m.patientId}`} className="text-brand-600 hover:underline">{m.patientName}</Link></>}
                  </p>
                  <p className="text-xs text-slate-500">{formatShortDateTime(m.sentAt)} · {m.sentByName ?? "—"} · to {m.phone} · {m.language === "mr" ? "Marathi" : "English"}</p>
                </li>
              ))}
            </ul>
          )}
        </section>
      </div>
    </div>
  );
}
