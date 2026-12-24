"use client";

import Link from "next/link";
import { Phone } from "lucide-react";
import { useCallback, useEffect, useState } from "react";
import { Empty, ErrorBanner, Loading, PageHeader, StatStrip } from "@/components/ui";
import { WhatsAppButton } from "@/components/WhatsAppButton";
import { api, ApiError } from "@/lib/api";
import { formatDate, formatShortDateTime, formatTime } from "@/lib/format";
import type { DeskItem, DeskOutcome, FollowUpDesk } from "@/lib/types";

const outcomeLabel: Record<DeskOutcome, string> = {
  CONTACTED: "Contacted", BOOKED: "Booked", NOT_REACHABLE: "Not reachable", COLLECTED: "Collected",
};
const outcomeStyle: Record<DeskOutcome, string> = {
  CONTACTED: "bg-brand-50 text-brand-700 ring-brand-100",
  BOOKED: "bg-emerald-50 text-emerald-800 ring-emerald-100",
  NOT_REACHABLE: "bg-marigold-50 text-marigold-700 ring-marigold-100",
  COLLECTED: "bg-emerald-50 text-emerald-800 ring-emerald-100",
};

/** Still on reception's to-do list: nobody has reached the patient yet. */
const toDo = (it: DeskItem) => it.outcome === null || it.outcome === "NOT_REACHABLE";

export default function FollowUpDeskPage() {
  const [desk, setDesk] = useState<FollowUpDesk | null>(null);
  const [overdueDays, setOverdueDays] = useState(7);
  const [showAll, setShowAll] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const load = useCallback(() => {
    api<FollowUpDesk>(`/follow-up-desk?overdueDays=${overdueDays}`).then(setDesk)
      .catch((err) => setError(err instanceof ApiError ? err.message : "Could not load the follow-up list"));
  }, [overdueDays]);
  useEffect(() => { load(); }, [load]);

  async function mark(it: DeskItem, outcome: DeskOutcome, note?: string) {
    setError(null);
    try {
      await api("/follow-up-desk/marks", { method: "POST", body: JSON.stringify({ itemType: it.itemType, refId: it.refId, outcome, note }) });
      load();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Could not save the mark");
    }
  }

  if (!desk) return error ? <ErrorBanner message={error} /> : <Loading />;
  const visible = (list: DeskItem[]) => (showAll ? list : list.filter(toDo));
  const dueToday = desk.followUps.filter((f) => f.date === desk.today);
  const dueTomorrow = desk.followUps.filter((f) => f.date === desk.tomorrow);
  const overdue = desk.followUps.filter((f) => f.overdueDays > 0);
  const tomorrowAll = [...desk.appointments, ...desk.onlineBookings]
    .sort((a, b) => (a.time ?? "99").localeCompare(b.time ?? "99"));

  return (
    <div>
      <PageHeader title="Follow-ups & reminders"
                  subtitle={<>Today, {formatDate(desk.today)}. Call or send a WhatsApp reminder, then mark what happened.</>}
                  actions={<>
                    <div role="tablist" className="flex gap-1 rounded-md border border-rule bg-white p-0.5">
                      {[false, true].map((all) => (
                        <button key={String(all)} role="tab" aria-selected={showAll === all} type="button" onClick={() => setShowAll(all)}
                                className={`rounded px-3 py-1.5 text-sm ${showAll === all ? "bg-ink text-white" : "text-slate-600 hover:bg-paper"}`}>
                          {all ? "Everything" : "Still to do"}
                        </button>
                      ))}
                    </div>
                    <select className="input w-52" value={overdueDays} onChange={(e) => setOverdueDays(Number(e.target.value))} aria-label="Overdue follow-ups to show">
                      <option value={7}>Overdue up to 7 days</option>
                      <option value={14}>Overdue up to 14 days</option>
                      <option value={30}>Overdue up to 30 days</option>
                    </select>
                  </>} />
      <ErrorBanner message={error} />

      <div className="mb-6">
        <StatStrip items={[
          { label: "Follow-ups due today", value: dueToday.filter(toDo).length, hint: `${dueToday.length} in all` },
          { label: "Overdue follow-ups", value: overdue.filter(toDo).length, hint: `not yet reached, last ${overdueDays} days` },
          { label: "Tomorrow's visits to remind", value: tomorrowAll.filter(toDo).length + dueTomorrow.filter(toDo).length,
            hint: `${desk.appointments.length} booked, ${desk.onlineBookings.length} online, ${dueTomorrow.length} follow-ups` },
          { label: "Lab reports at the counter", value: desk.labReports.length, hint: "released, not yet collected" },
        ]} />
      </div>

      <Section title="Follow-ups due" count={visible(desk.followUps).length}
               note="From the follow-up date the doctor wrote at an OPD visit or on discharge. A patient who has booked or come since is not listed.">
        <Group title="Due today" items={visible(dueToday)} onMark={mark} />
        <Group title="Overdue" items={visible(overdue)} onMark={mark} />
        <Group title="Due tomorrow" items={visible(dueTomorrow)} onMark={mark} />
      </Section>

      <Section title={`Tomorrow's appointments, ${formatDate(desk.tomorrow)}`} count={visible(tomorrowAll).length}
               note="Booked at the desk or on the online booking page. Online bookings can get WhatsApp only when the number is a registered patient who agreed; otherwise call.">
        <Group items={visible(tomorrowAll)} onMark={mark} />
      </Section>

      <Section title="Lab reports waiting to be collected" count={desk.labReports.length}
               note="OPD reports the lab has released in the last two weeks. The WhatsApp message says the report is ready; it never includes the tests or results.">
        <Group items={desk.labReports} onMark={mark} lab />
      </Section>
    </div>
  );
}

function Section({ title, count, note, children }: { title: string; count: number; note: string; children: React.ReactNode }) {
  return (
    <section className="mb-6">
      <div className="mb-2 flex flex-wrap items-baseline justify-between gap-2">
        <h2 className="text-lg font-semibold">{title} <span className="font-normal text-slate-500">· {count}</span></h2>
        <p className="max-w-2xl text-xs text-slate-500">{note}</p>
      </div>
      <div className="card overflow-x-auto p-0">{children}</div>
    </section>
  );
}

function Group({ title, items, onMark, lab = false }: {
  title?: string; items: DeskItem[]; onMark: (it: DeskItem, o: DeskOutcome, note?: string) => void; lab?: boolean;
}) {
  if (items.length === 0) {
    return title ? <p className="border-b border-rule px-4 py-2.5 text-sm text-slate-500 last:border-b-0"><b className="font-medium text-ink">{title}:</b> nothing to do.</p>
      : <Empty>Nothing to do here.</Empty>;
  }
  return (
    <table className="w-full border-b border-rule text-left text-sm last:border-b-0">
      {title && <caption className="bg-paper px-4 py-1.5 text-left text-[13px] font-medium text-slate-600">{title}</caption>}
      <thead className="register-head">
        <tr>
          <th className="px-4">{lab ? "Released" : "When"}</th>
          <th className="px-4">Patient</th>
          <th className="px-4">{lab ? "Report" : "Doctor"}</th>
          <th className="px-4">Reminder</th>
          <th className="px-4">What happened</th>
        </tr>
      </thead>
      <tbody className="divide-y divide-rule">
        {items.map((it) => <Row key={`${it.itemType}-${it.refId}`} it={it} onMark={onMark} lab={lab} />)}
      </tbody>
    </table>
  );
}

function Row({ it, onMark, lab }: { it: DeskItem; onMark: (it: DeskItem, o: DeskOutcome, note?: string) => void; lab: boolean }) {
  const [noting, setNoting] = useState<DeskOutcome | null>(null);
  const [note, setNote] = useState("");
  const options: DeskOutcome[] = lab ? ["CONTACTED", "NOT_REACHABLE", "COLLECTED"] : ["CONTACTED", "BOOKED", "NOT_REACHABLE"];
  const when = it.itemType === "FOLLOW_UP"
    ? it.overdueDays > 0 ? `${it.overdueDays} day${it.overdueDays === 1 ? "" : "s"} overdue` : it.overdueDays === 0 ? "Today" : "Tomorrow"
    : lab ? (it.overdueDays === 0 ? "Today" : `${it.overdueDays} day${it.overdueDays === 1 ? "" : "s"} ago`) : it.time ? formatTime(it.time) : "Any time";
  return (
    <tr className={toDo(it) ? "" : "text-slate-500"}>
      <td className="whitespace-nowrap px-4 py-2.5 align-top">
        <p className={`font-medium ${it.itemType === "FOLLOW_UP" && it.overdueDays > 0 ? "text-red-700" : ""}`}>{when}</p>
        <p className="text-xs text-slate-500">{formatDate(it.date)}</p>
      </td>
      <td className="px-4 py-2.5 align-top">
        {it.patientId
          ? <Link href={`/patients/${it.patientId}`} className="font-medium text-brand-600 hover:underline">{it.patientName}</Link>
          : <span className="font-medium">{it.patientName}</span>}
        <p className="text-xs text-slate-500">
          {it.uhid ? `${it.uhid} · ` : "Not registered yet · "}
          <a href={`tel:${it.phone}`} className="inline-flex items-center gap-0.5 hover:text-brand-600"><Phone className="h-3 w-3" aria-hidden />{it.phone}</a>
          {" · "}{it.language === "mr" ? "मराठी" : "English"}
        </p>
      </td>
      <td className="px-4 py-2.5 align-top">
        {lab ? <span>{it.detail}</span> : <span>{it.doctorName}</span>}
        <p className="text-xs text-slate-500">{lab ? `Referred by ${it.doctorName ?? "—"}` : `${it.detail} · ${it.source}`}</p>
      </td>
      <td className="px-4 py-2.5 align-top">
        <WhatsAppButton type={it.messageType} refId={it.refId} allowed={it.whatsappAllowed} reason={it.whatsappReason} small
                        label={lab ? "Report ready" : "Send reminder"} />
        {it.lastMessageAt && <p className="mt-1 text-[11px] text-emerald-800">Sent {formatShortDateTime(it.lastMessageAt)}</p>}
      </td>
      <td className="px-4 py-2.5 align-top">
        {it.outcome && (
          <p className="mb-1.5">
            <span className={`rounded px-1.5 py-0.5 text-xs font-medium ring-1 ring-inset ${outcomeStyle[it.outcome]}`}>{outcomeLabel[it.outcome]}</span>
            <span className="ml-1.5 text-[11px] text-slate-500">{it.outcomeByName} · {formatShortDateTime(it.outcomeAt)}</span>
            {it.outcomeNote && <span className="block text-xs text-slate-600">“{it.outcomeNote}”</span>}
          </p>
        )}
        {noting ? (
          <div className="flex flex-wrap items-center gap-1.5">
            <input className="input w-48 py-1 text-xs" autoFocus maxLength={300} placeholder="Note (optional)" value={note}
                   onChange={(e) => setNote(e.target.value)} />
            <button type="button" className="btn-primary px-2.5 py-1 text-xs" onClick={() => { onMark(it, noting, note); setNoting(null); setNote(""); }}>
              Save “{outcomeLabel[noting]}”
            </button>
            <button type="button" className="btn-secondary px-2.5 py-1 text-xs" onClick={() => setNoting(null)}>Back</button>
          </div>
        ) : (
          <div className="flex flex-wrap gap-1.5">
            {options.map((o) => (
              <button key={o} type="button" className="btn-secondary px-2.5 py-1 text-xs" onClick={() => setNoting(o)}>{outcomeLabel[o]}</button>
            ))}
            {it.itemType === "FOLLOW_UP" && it.patientId && (
              <Link href={`/appointments/new?patientId=${it.patientId}`} className="px-1 py-1 text-xs text-brand-600 hover:underline">Book visit</Link>
            )}
          </div>
        )}
      </td>
    </tr>
  );
}
