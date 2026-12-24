"use client";

import { ChevronLeft, ChevronRight, Plus, Siren } from "lucide-react";
import Link from "next/link";
import { useCallback, useEffect, useState } from "react";
import { Badge, Empty, ErrorBanner, Loading, PageHeader, StatStrip } from "@/components/ui";
import { api } from "@/lib/api";
import { addDays, anaesthesiaLabel, longDate, messageOf, surgeryBadge, surgeryStatusLabel } from "@/lib/clinical";
import { ageGender, formatTime, todayIST } from "@/lib/format";
import { useSession } from "@/lib/session";
import type { OtSchedule, SurgerySummary } from "@/lib/types";

/** The theatre list for one day, a column per theatre, like the board outside the OT. */
export default function OtBoardPage() {
  const me = useSession();
  const clinical = me.role === "DOCTOR" || me.role === "NURSE";
  const [date, setDate] = useState(todayIST());
  const [data, setData] = useState<OtSchedule | null>(null);
  const [error, setError] = useState<string | null>(null);

  const load = useCallback(() => {
    api<OtSchedule>(`/ot/schedule?date=${date}`).then((d) => { setData(d); setError(null); })
      .catch((err) => setError(messageOf(err, "Could not load the theatre list")));
  }, [date]);
  useEffect(() => {
    load();
    const t = setInterval(load, 60000);
    return () => clearInterval(t);
  }, [load]);

  const today = todayIST();
  return (
    <div>
      <PageHeader
        title="Operation theatre"
        subtitle={date === today ? `Today, ${longDate(date)}` : longDate(date)}
        actions={<>
          <div className="flex items-center gap-1">
            <button className="btn-secondary px-2.5" aria-label="Previous day" onClick={() => setDate(addDays(date, -1))}><ChevronLeft className="h-4 w-4" aria-hidden /></button>
            <input type="date" className="input w-40" value={date} onChange={(e) => e.target.value && setDate(e.target.value)} aria-label="Date" />
            <button className="btn-secondary px-2.5" aria-label="Next day" onClick={() => setDate(addDays(date, 1))}><ChevronRight className="h-4 w-4" aria-hidden /></button>
            {date !== today && <button className="btn-secondary" onClick={() => setDate(today)}>Today</button>}
          </div>
          {clinical && <Link href={`/ot/book?date=${date}`} className="btn-primary"><Plus className="h-4 w-4" aria-hidden />Book surgery</Link>}
        </>}
      />
      <ErrorBanner message={error} />
      {!data ? <Loading /> : (
        <div className="space-y-6">
          <StatStrip items={[
            { label: "Scheduled", value: data.scheduled },
            { label: "In theatre now", value: data.inTheatre },
            { label: "Completed", value: data.completed },
            { label: "Cancelled", value: data.cancelled },
          ]} />
          <div className="grid items-start gap-5 lg:grid-cols-2">
            {data.rooms.map(({ room, surgeries }) => (
              <section key={room.id} className="card p-0">
                <div className="border-b border-rule px-5 py-3">
                  <h2 className="font-semibold">{room.name}</h2>
                  {room.description && <p className="text-xs text-slate-500">{room.description}</p>}
                </div>
                {surgeries.length === 0 ? <Empty>Nothing booked in this theatre.</Empty> : (
                  <ol className="divide-y divide-rule">
                    {surgeries.map((s) => <SurgeryRow key={s.id} s={s} link={clinical} />)}
                  </ol>
                )}
              </section>
            ))}
          </div>
          {data.rooms.length === 0 && <div className="card"><Empty>No theatres are set up. The admin adds them under Theatres and procedures.</Empty></div>}
        </div>
      )}
    </div>
  );
}

function SurgeryRow({ s, link }: { s: SurgerySummary; link: boolean }) {
  const body = (
    <div className={`flex gap-4 px-5 py-3 ${s.status === "CANCELLED" ? "opacity-60" : ""} ${link ? "hover:bg-paper" : ""}`}>
      <div className="w-16 shrink-0 text-right">
        <p className="font-condensed text-xl font-semibold leading-none">{formatTime(s.startTime)}</p>
        <p className="mt-1 text-xs text-slate-500">to {formatTime(s.endTime)}</p>
      </div>
      <div className="min-w-0 flex-1">
        <div className="flex flex-wrap items-center gap-2">
          <p className="font-medium">{s.plannedProcedure}</p>
          {s.priority === "EMERGENCY" && (
            <span className="inline-flex items-center gap-1 rounded-full bg-red-50 px-2 py-0.5 text-xs font-medium text-red-700 ring-1 ring-inset ring-red-100">
              <Siren className="h-3 w-3" aria-hidden />Emergency
            </span>
          )}
        </div>
        <p className="text-sm">{s.patientName} <span className="text-slate-500">· {ageGender(s.age, s.gender)} · {s.uhid}{s.bedCode ? ` · bed ${s.bedCode}` : ""}</span></p>
        <p className="text-xs text-slate-500">
          {s.surgeonName}{s.assistantName ? `, assisted by ${s.assistantName}` : ""} · {anaesthesiaLabel[s.anaesthesiaType] ?? s.anaesthesiaType}
          {s.anaesthetistName ? ` (${s.anaesthetistName})` : ""}
        </p>
        {s.status === "CANCELLED" && s.cancelReason && <p className="mt-1 text-xs text-red-700">Cancelled: {s.cancelReason}</p>}
      </div>
      <div className="flex shrink-0 flex-col items-end gap-1.5">
        <Badge value={surgeryBadge[s.status]} label={surgeryStatusLabel[s.status]} />
        {s.status === "IN_THEATRE" && <span className="text-xs text-slate-500">Checklist {s.checklistDone} of 3</span>}
        {s.status === "SCHEDULED" && !s.consentRecorded && <span className="text-xs text-marigold-700">Consent pending</span>}
      </div>
    </div>
  );
  return <li>{link ? <Link href={`/ot/${s.id}`} className="block">{body}</Link> : body}</li>;
}
