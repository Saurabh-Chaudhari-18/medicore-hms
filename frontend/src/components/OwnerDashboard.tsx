"use client";

import { TrendingDown, TrendingUp } from "lucide-react";
import Link from "next/link";
import { useEffect, useState } from "react";
import {
  Bar, BarChart, CartesianGrid, Line, LineChart, ResponsiveContainer, Tooltip, XAxis, YAxis,
} from "recharts";
import { StatStrip } from "@/components/ui";
import { api } from "@/lib/api";
import { formatINR, paymentModeLabel } from "@/lib/format";
import type { BedBoard, LabOrderSummary, PaymentMode, PharmacyAlerts, ReportOverview, TodaySummary } from "@/lib/types";

// Chart palette. One series = one blue. Payment modes are categorical slots 1-3, always in this order,
// so UPI is the same colour on every screen whatever the mix.
const SERIES = "#257de0";
const MODE_COLOUR: Record<PaymentMode, string> = { UPI: "#257de0", CASH: "#f47230", CARD: "#00b894" };
const MODE_ORDER: PaymentMode[] = ["UPI", "CASH", "CARD"];
const STREAM_COLOUR: Record<string, string> = { OPD: "#257de0", IPD: "#f47230", PHARMACY: "#00b894" };
const STREAM_LABEL: Record<string, string> = { OPD: "OPD bills", IPD: "Inpatient deposits and bills", PHARMACY: "Pharmacy counter" };
const AXIS = { fontSize: 12, fill: "#64748b" };
const GRID = "#E2E6EE";

const shortINR = new Intl.NumberFormat("en-IN", { notation: "compact", maximumFractionDigits: 1 });
const wholeINR = new Intl.NumberFormat("en-IN", { style: "currency", currency: "INR", maximumFractionDigits: 0 });

function dayLabel(iso: string) {
  const d = new Date(iso + "T00:00:00");
  return d.toLocaleDateString("en-IN", { day: "numeric", month: "short" });
}

function weekday(iso: string) {
  return new Date(iso + "T00:00:00").toLocaleDateString("en-IN", { weekday: "short", day: "numeric", month: "short" });
}

function change(now: number, before: number): number | null {
  if (!before) return null;
  return ((now - before) / before) * 100;
}

function Delta({ now, before, lowerIsBetter = false, days }: { now: number | null; before: number | null; lowerIsBetter?: boolean; days: number }) {
  if (now === null || before === null) return <span>No earlier period to compare</span>;
  const pct = change(now, before);
  if (pct === null) return <span>No earlier period to compare</span>;
  const up = pct >= 0;
  const good = lowerIsBetter ? !up : up;
  const Icon = up ? TrendingUp : TrendingDown;
  return (
    <span className="inline-flex items-center gap-1">
      <Icon className={`h-3.5 w-3.5 ${good ? "text-emerald-700" : "text-red-700"}`} aria-hidden />
      <span className={good ? "text-emerald-800" : "text-red-800"}>{up ? "+" : "−"}{Math.abs(pct).toFixed(0)}%</span>
      <span>vs previous {days} days</span>
    </span>
  );
}

function Panel({ title, note, children, className = "" }: { title: string; note?: string; children: React.ReactNode; className?: string }) {
  return (
    <section className={`card ${className}`}>
      <div className="mb-4 flex items-baseline justify-between gap-3">
        <h3 className="text-[15px] font-semibold">{title}</h3>
        {note && <p className="text-xs text-slate-500">{note}</p>}
      </div>
      {children}
    </section>
  );
}

function TipBox({ title, lines }: { title: string; lines: string[] }) {
  return (
    <div className="rounded-md border border-rule bg-white px-3 py-2 text-xs shadow-md">
      <p className="font-medium text-ink">{title}</p>
      {lines.map((l) => <p key={l} className="mt-0.5 text-slate-600">{l}</p>)}
    </div>
  );
}

/** A labelled horizontal bar list: names stay readable at any length, values sit at the bar's end. */
function BarList({ rows, format, colour = SERIES }: {
  rows: { key: string; label: string; sub?: string; value: number; colour?: string }[];
  format: (v: number) => string;
  colour?: string;
}) {
  const max = Math.max(1, ...rows.map((r) => r.value));
  return (
    <ul className="space-y-3">
      {rows.map((r) => (
        <li key={r.key} title={`${r.label}: ${format(r.value)}`}>
          <div className="mb-1 flex items-baseline justify-between gap-3 text-sm">
            <span className="truncate">{r.label}{r.sub && <span className="ml-1.5 text-xs text-slate-500">{r.sub}</span>}</span>
            <span className="shrink-0 tabular-nums text-slate-700">{format(r.value)}</span>
          </div>
          <div className="h-2.5 rounded bg-paper">
            <div className="h-2.5 rounded" style={{ width: `${(r.value / max) * 100}%`, background: r.colour ?? colour }} />
          </div>
        </li>
      ))}
    </ul>
  );
}

export function OwnerDashboard() {
  const [today, setToday] = useState<TodaySummary | null>(null);
  const [days, setDays] = useState(30);
  const [report, setReport] = useState<ReportOverview | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [beds, setBeds] = useState<BedBoard | null>(null);
  const [lab, setLab] = useState<LabOrderSummary[] | null>(null);
  const [pharmacy, setPharmacy] = useState<PharmacyAlerts | null>(null);

  useEffect(() => {
    api<BedBoard>("/ipd/board").then(setBeds).catch(() => undefined);
    api<LabOrderSummary[]>("/lab/orders").then(setLab).catch(() => undefined);
    api<PharmacyAlerts>("/pharmacy/alerts").then(setPharmacy).catch(() => undefined);
  }, []);

  useEffect(() => {
    const load = () => api<TodaySummary>("/summary/today").then(setToday).catch(() => undefined);
    load();
    const timer = setInterval(load, 30000);
    return () => clearInterval(timer);
  }, []);

  useEffect(() => {
    setError(null);
    api<ReportOverview>(`/reports/overview?days=${days}`)
      .then(setReport)
      .catch(() => setError("The trend report could not be loaded. Check that the backend is running the latest version."));
  }, [days]);

  const t = report?.totals;
  const p = report?.previous;
  // A comparison is only shown when the earlier period has a fair amount of records behind it.
  const comparable = !!t && !!p && p.visits >= t.visits * 0.3;
  const compare = (delta: React.ReactNode) => (comparable ? delta : <span>Not enough earlier records to compare</span>);
  const modeTotal = report ? report.paymentModes.reduce((s, m) => s + Number(m.amount), 0) : 0;
  const modes = report ? MODE_ORDER.map((mode) => ({
    mode, amount: Number(report.paymentModes.find((m) => m.mode === mode)?.amount ?? 0),
  })) : [];

  return (
    <div className="space-y-8">
      {today && today.pendingDiscounts > 0 && (
        <Link href="/billing" className="flex items-center justify-between rounded-lg border border-marigold-100 bg-marigold-50 px-4 py-3 text-sm text-marigold-700 hover:border-marigold-400">
          <span><strong className="font-semibold">{today.pendingDiscounts} discount{today.pendingDiscounts > 1 ? "s" : ""}</strong> waiting for your approval</span>
          <span className="font-medium">Open billing</span>
        </Link>
      )}

      <section>
        <div className="mb-3 flex items-baseline justify-between">
          <h2 className="text-lg font-semibold">Today so far</h2>
          <p className="text-xs text-slate-500">Updates every 30 seconds</p>
        </div>
        {today ? (
          <StatStrip items={[
            { label: "Visits", value: today.appointments - today.cancelled, hint: `${today.registrations} new registrations` },
            { label: "Waiting right now", value: today.waiting, hint: `${today.inConsultation} with a doctor` },
            { label: "Collected", value: wholeINR.format(Number(today.collections)),
              hint: MODE_ORDER.filter((m) => Number(today.collectionsByMode[m] ?? 0) > 0)
                .map((m) => `${paymentModeLabel[m]} ${wholeINR.format(Number(today.collectionsByMode[m]))}`).join(", ") || "No payments yet" },
            { label: "Outstanding, all days", value: wholeINR.format(Number(today.outstanding)), hint: `${today.invoicesRaised} bills raised today` },
          ]} />
        ) : <p className="text-sm text-slate-500">Loading today&apos;s figures…</p>}
      </section>

      {(beds || lab || pharmacy) && (
        <section>
          <h2 className="mb-3 text-lg font-semibold">Wards, lab and pharmacy</h2>
          <div className="grid gap-4 md:grid-cols-3">
            <Link href="/ipd" className="card block hover:border-brand-500">
              <p className="text-[13px] text-slate-500">Bed occupancy</p>
              {beds ? (
                <>
                  <p className="mt-1 font-condensed text-[34px] font-semibold leading-none">{Math.round((beds.occupied / Math.max(1, beds.totalBeds)) * 100)}%</p>
                  <div className="mt-3 flex h-2 gap-[2px] overflow-hidden rounded" aria-hidden>
                    <span className="bg-brand-600" style={{ width: `${(beds.occupied / Math.max(1, beds.totalBeds)) * 100}%` }} />
                    <span className="flex-1 bg-paper" />
                  </div>
                  <p className="mt-2 text-xs text-slate-500">{beds.occupied} of {beds.totalBeds} beds · {beds.admittedToday} admitted, {beds.dischargedToday} discharged today</p>
                </>
              ) : <p className="mt-1 text-sm text-slate-500">Loading…</p>}
            </Link>
            <Link href="/lab" className="card block hover:border-brand-500">
              <p className="text-[13px] text-slate-500">Lab work pending</p>
              {lab ? (
                <>
                  <p className="mt-1 font-condensed text-[34px] font-semibold leading-none">{lab.filter((o) => o.status !== "COMPLETED").length}</p>
                  <p className="mt-2 text-xs text-slate-500">
                    {lab.filter((o) => o.status === "ORDERED").length} samples to collect · {lab.filter((o) => o.status === "COMPLETED").length} reports released today
                    {lab.some((o) => o.priority === "URGENT" && o.status !== "COMPLETED") && <span className="text-red-700"> · urgent waiting</span>}
                  </p>
                </>
              ) : <p className="mt-1 text-sm text-slate-500">Loading…</p>}
            </Link>
            <Link href="/pharmacy" className="card block hover:border-brand-500">
              <p className="text-[13px] text-slate-500">Pharmacy stock alerts</p>
              {pharmacy ? (
                <>
                  <p className="mt-1 font-condensed text-[34px] font-semibold leading-none">{pharmacy.lowStock + pharmacy.outOfStock + pharmacy.expiringSoon}</p>
                  <p className="mt-2 text-xs text-slate-500">{pharmacy.lowStock + pharmacy.outOfStock} low or out of stock · {pharmacy.expiringSoon} batches expiring within 60 days</p>
                </>
              ) : <p className="mt-1 text-sm text-slate-500">Loading…</p>}
            </Link>
          </div>
        </section>
      )}

      <section>
        <div className="mb-3 flex flex-wrap items-center justify-between gap-3">
          <h2 className="text-lg font-semibold">How the hospital is doing</h2>
          <div role="radiogroup" aria-label="Period" className="inline-flex rounded-md border border-rule bg-white p-0.5 text-sm">
            {[7, 30, 90].map((d) => (
              <button key={d} role="radio" aria-checked={days === d} onClick={() => setDays(d)}
                      className={`rounded px-3 py-1.5 ${days === d ? "bg-ink font-medium text-white" : "text-slate-600 hover:text-ink"}`}>
                {d} days
              </button>
            ))}
          </div>
        </div>
        {error && <p className="mb-4 rounded-md border border-red-200 bg-red-50 px-3 py-2 text-sm text-red-800">{error}</p>}
        {!report || !t || !p ? (!error && <p className="text-sm text-slate-500">Loading the last {days} days…</p>) : (
          <div className="space-y-5">
            <StatStrip items={[
              { label: "OPD visits", value: t.visits.toLocaleString("en-IN"), hint: compare(<Delta now={t.visits} before={p.visits} days={days} />) },
              { label: "New patients", value: t.newPatients.toLocaleString("en-IN"), hint: compare(<Delta now={t.newPatients} before={p.newPatients} days={days} />) },
              { label: "Collections, all desks", value: `₹${shortINR.format(Number(t.revenue))}`, hint: compare(<Delta now={Number(t.revenue)} before={Number(p.revenue)} days={days} />) },
              { label: "Average wait to see a doctor", value: t.averageWaitMinutes === null ? "—" : `${Math.round(t.averageWaitMinutes)} min`,
                hint: compare(<Delta now={t.averageWaitMinutes} before={p.averageWaitMinutes} lowerIsBetter days={days} />) },
            ]} />

            <div className="grid gap-5 lg:grid-cols-2">
              <Panel title="Visits per day" note="OPD is closed on Sundays">
                <div className="h-60">
                  <ResponsiveContainer width="100%" height="100%">
                    <BarChart data={report.daily} margin={{ top: 4, right: 4, bottom: 0, left: -18 }} barCategoryGap={2}>
                      <CartesianGrid vertical={false} stroke={GRID} />
                      <XAxis dataKey="date" tickFormatter={dayLabel} tick={AXIS} tickLine={false} axisLine={{ stroke: GRID }} minTickGap={24} />
                      <YAxis allowDecimals={false} tick={AXIS} tickLine={false} axisLine={false} />
                      <Tooltip cursor={{ fill: "rgba(18,32,58,0.05)" }} content={({ active, payload }) => {
                        if (!active || !payload?.length) return null;
                        const d = payload[0].payload as ReportOverview["daily"][number];
                        return <TipBox title={weekday(d.date)} lines={[`${d.visits} visits`, `${d.newPatients} new patients`]} />;
                      }} />
                      <Bar dataKey="visits" fill={SERIES} radius={[4, 4, 0, 0]} maxBarSize={28} isAnimationActive={false} />
                    </BarChart>
                  </ResponsiveContainer>
                </div>
              </Panel>

              <Panel title="Collections per day" note={`Total ${wholeINR.format(Number(t.revenue))}`}>
                <div className="h-60">
                  <ResponsiveContainer width="100%" height="100%">
                    <LineChart data={report.daily.map((d) => ({ ...d, revenue: Number(d.revenue) }))} margin={{ top: 4, right: 8, bottom: 0, left: -6 }}>
                      <CartesianGrid vertical={false} stroke={GRID} />
                      <XAxis dataKey="date" tickFormatter={dayLabel} tick={AXIS} tickLine={false} axisLine={{ stroke: GRID }} minTickGap={24} />
                      <YAxis tick={AXIS} tickLine={false} axisLine={false} tickFormatter={(v) => `₹${shortINR.format(v)}`} />
                      <Tooltip cursor={{ stroke: "#94a3b8", strokeDasharray: "3 3" }} content={({ active, payload }) => {
                        if (!active || !payload?.length) return null;
                        const d = payload[0].payload as ReportOverview["daily"][number];
                        return <TipBox title={weekday(d.date)} lines={[`${formatINR(d.revenue)} collected`]} />;
                      }} />
                      <Line type="monotone" dataKey="revenue" stroke={SERIES} strokeWidth={2} dot={false}
                            activeDot={{ r: 5, stroke: "#fff", strokeWidth: 2 }} isAnimationActive={false} />
                    </LineChart>
                  </ResponsiveContainer>
                </div>
              </Panel>
            </div>

            {report.streams && (
              <Panel title="Where the money came from" note={`Total ${wholeINR.format(Number(t.revenue))}`}>
                <BarList format={(v) => wholeINR.format(v)}
                         rows={report.streams.map((st) => ({ key: st.stream, label: STREAM_LABEL[st.stream] ?? st.stream, value: Number(st.amount), colour: STREAM_COLOUR[st.stream] }))} />
              </Panel>
            )}

            <div className="grid gap-5 lg:grid-cols-3">
              <Panel title="Visits by doctor">
                <BarList format={(v) => v.toLocaleString("en-IN")}
                         rows={report.doctors.map((d) => ({ key: d.doctorId, label: d.doctorName, sub: d.departmentName, value: d.visits }))} />
              </Panel>

              <Panel title="Most common diagnoses">
                {report.topDiagnoses.length === 0 ? <p className="text-sm text-slate-500">No finalized consultations in this period.</p> : (
                  <BarList format={(v) => v.toLocaleString("en-IN")}
                           rows={report.topDiagnoses.map((d) => ({ key: d.diagnosis, label: d.diagnosis, value: d.count }))} />
                )}
              </Panel>

              <Panel title="How patients pay">
                {modeTotal === 0 ? <p className="text-sm text-slate-500">No payments in this period.</p> : (
                  <>
                    <div className="flex h-3 gap-[2px] overflow-hidden rounded" role="img"
                         aria-label={modes.map((m) => `${paymentModeLabel[m.mode]} ${Math.round((m.amount / modeTotal) * 100)}%`).join(", ")}>
                      {modes.filter((m) => m.amount > 0).map((m) => (
                        <div key={m.mode} style={{ width: `${(m.amount / modeTotal) * 100}%`, background: MODE_COLOUR[m.mode] }} />
                      ))}
                    </div>
                    <ul className="mt-5 space-y-3 text-sm">
                      {modes.map((m) => (
                        <li key={m.mode} className="flex items-center gap-3">
                          <span className="h-2.5 w-2.5 shrink-0 rounded-sm" style={{ background: MODE_COLOUR[m.mode] }} aria-hidden />
                          <span className="flex-1">{paymentModeLabel[m.mode]}</span>
                          <span className="tabular-nums text-slate-500">{Math.round((m.amount / modeTotal) * 100)}%</span>
                          <span className="w-24 text-right tabular-nums">{wholeINR.format(m.amount)}</span>
                        </li>
                      ))}
                    </ul>
                    <p className="mt-5 border-t border-rule pt-3 text-xs text-slate-500">
                      Average bill {formatINR(t.averageBill)} across {t.consultations.toLocaleString("en-IN")} consultations.
                    </p>
                  </>
                )}
              </Panel>
            </div>
            <p className="text-xs text-slate-500">
              Demo hospitals include about three months of synthetic past visits so these trends have something to show.
            </p>
          </div>
        )}
      </section>
    </div>
  );
}
