"use client";

import { FlaskConical, Pill, Receipt, TrendingDown, TrendingUp, TriangleAlert } from "lucide-react";
import Link from "next/link";
import { useEffect, useState } from "react";
import {
  Bar, BarChart, CartesianGrid, ComposedChart, Line, ResponsiveContainer, Tooltip, XAxis, YAxis,
} from "recharts";
import { BedMap } from "@/components/BedMap";
import { ClaimsSummaryCard } from "@/components/ClaimsSummaryCard";
import { DailySummaryCard } from "@/components/DailySummaryCard";
import { FormFDueCard } from "@/components/radiology/FormFDueCard";
import { StoreAlertsCard } from "@/components/StoreAlertsCard";
import { StatStrip } from "@/components/ui";
import { api } from "@/lib/api";
import { formatINR, paymentModeLabel } from "@/lib/format";
import type { BedBoard, LabOrderSummary, PaymentMode, PharmacyAlerts, ReportOverview, TodaySummary } from "@/lib/types";

// Chart palette, validated with the dataviz checks on white (lightness, chroma, colour-blind separation):
// slot 1 theatre teal, slot 2 deep haldi, slot 3 violet. One series = slot 1. Payment modes and money
// streams always take the slots in the same order, so UPI and OPD look the same on every screen.
const SERIES = "#007C99";
const SLOT = ["#007C99", "#BF7F00", "#9156C4"];
const MODE_ORDER: PaymentMode[] = ["UPI", "CASH", "CARD"];
const MODE_COLOUR: Record<PaymentMode, string> = { UPI: SLOT[0], CASH: SLOT[1], CARD: SLOT[2] };
const STREAM_COLOUR: Record<string, string> = { OPD: SLOT[0], IPD: SLOT[1], PHARMACY: SLOT[2] };
const STREAM_LABEL: Record<string, string> = { OPD: "OPD bills", IPD: "Inpatient deposits and bills", PHARMACY: "Pharmacy counter" };
const AXIS = { fontSize: 12, fill: "#586678", fontFamily: "var(--font-text)" };
const GRID = "#E3EAEA";
const AVERAGE = "#16252A";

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
      <span className={`font-semibold ${good ? "text-emerald-800" : "text-red-800"}`}>{up ? "+" : "−"}{Math.abs(pct).toFixed(0)}%</span>
      <span>against the {days} days before</span>
    </span>
  );
}

function Panel({ title, note, children, className = "" }: { title: string; note?: React.ReactNode; children: React.ReactNode; className?: string }) {
  return (
    <section className={`card ${className}`}>
      <div className="mb-4 flex flex-wrap items-baseline justify-between gap-x-3 gap-y-1">
        <h3 className="text-base font-semibold">{title}</h3>
        {note && <p className="text-xs text-slate-500">{note}</p>}
      </div>
      {children}
    </section>
  );
}

function TipBox({ title, lines }: { title: string; lines: string[] }) {
  return (
    <div className="rounded-md border border-[#B9C9CA] bg-white px-3 py-2 text-xs shadow-[0_8px_20px_-10px_rgba(11,45,51,0.4)]">
      <p className="font-semibold text-ink">{title}</p>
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
            <span className="shrink-0 font-medium tabular-nums text-ink">{format(r.value)}</span>
          </div>
          <div className="h-2 rounded-full bg-paper">
            <div className="h-2 rounded-full" style={{ width: `${(r.value / max) * 100}%`, background: r.colour ?? colour }} />
          </div>
        </li>
      ))}
    </ul>
  );
}

/** One big figure on the counter board. */
function BoardFigure({ label, value, hint, href }: { label: string; value: React.ReactNode; hint?: React.ReactNode; href?: string }) {
  const body = (
    <>
      <p className="text-sm text-brand-100">{label}</p>
      <p className="mt-1 font-condensed text-[52px] font-semibold leading-none tracking-tight text-white [font-stretch:78%]">{value}</p>
      {hint && <p className="mt-2 text-xs text-brand-100/90">{hint}</p>}
    </>
  );
  return href
    ? <Link href={href} className="block rounded-md px-4 py-3 hover:bg-white/5">{body}</Link>
    : <div className="px-4 py-3">{body}</div>;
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

  // Collections per day are lumpy: an admission brings a deposit of thousands on the day it happens.
  // So the chart shows each day as a bar (a total, not a curve) with a 7-day average line for the trend,
  // and marks today, which is still running.
  const lastDate = report?.daily[report.daily.length - 1]?.date;
  const collections = report ? report.daily.map((d, i, all) => {
    const window = all.slice(Math.max(0, i - 6), i + 1);
    return {
      ...d,
      revenue: Number(d.revenue),
      average: i >= 6 ? window.reduce((s, x) => s + Number(x.revenue), 0) / window.length : null,
      today: d.date === lastDate,
    };
  }) : [];
  const busiest = collections.reduce<(typeof collections)[number] | null>((m, d) => (!m || d.revenue > m.revenue ? d : m), null);

  const urgentLab = lab?.filter((o) => o.priority === "URGENT" && o.status !== "COMPLETED").length ?? 0;
  const stockProblems = pharmacy ? pharmacy.lowStock + pharmacy.outOfStock : 0;
  const occupancy = beds ? Math.round((beds.occupied / Math.max(1, beds.totalBeds)) * 100) : null;

  return (
    <div className="space-y-8">
      {/* The counter board: the whole hospital, now. */}
      <section className="overflow-hidden rounded-sheet bg-brand-800 text-white">
        <div className="grid lg:grid-cols-[minmax(0,1.3fr)_minmax(0,1fr)]">
          <div className="border-b border-white/10 px-6 py-5 lg:border-b-0 lg:border-r">
            <div className="mb-4 flex flex-wrap items-baseline justify-between gap-2">
              <h2 className="font-display text-xl font-semibold text-white">Beds right now <span lang="mr" className="ml-2 text-base font-normal text-brand-100">खाटा</span></h2>
              {beds && (
                <Link href="/ipd" className="text-sm text-brand-100 underline-offset-2 hover:text-white hover:underline">
                  {beds.occupied} of {beds.totalBeds} in use, {occupancy}%
                </Link>
              )}
            </div>
            {beds ? <BedMap board={beds} tone="dark" /> : <p className="text-sm text-brand-100">Loading the bed board…</p>}
          </div>
          <div className="px-2 py-3">
            <div className="flex items-baseline justify-between px-4 pt-2">
              <h2 className="font-display text-xl font-semibold text-white">Today so far <span lang="mr" className="ml-2 text-base font-normal text-brand-100">आज</span></h2>
              <p className="text-xs text-brand-100/90">Updates every 30 seconds</p>
            </div>
            {today ? (
              <div className="mt-1 grid grid-cols-2">
                <BoardFigure label="OPD visits" value={today.appointments - today.cancelled} hint={`${today.registrations} new registrations`} href="/appointments" />
                <BoardFigure label="Waiting right now" value={today.waiting} hint={`${today.inConsultation} with a doctor`} href="/appointments" />
                <BoardFigure label="Collected today, all desks" value={wholeINR.format(Number(today.allCollections))}
                             hint={MODE_ORDER.filter((m) => Number(today.allCollectionsByMode[m] ?? 0) > 0)
                               .map((m) => `${paymentModeLabel[m]} ${wholeINR.format(Number(today.allCollectionsByMode[m]))}`).join(", ") || "No payments yet"} />
                <BoardFigure label="Outstanding, all days" value={wholeINR.format(Number(today.outstanding))} hint={`${today.invoicesRaised} bills raised today`} href="/billing" />
                {beds && <BoardFigure label="Admitted today" value={beds.admittedToday} hint={`${beds.dischargedToday} discharged today`} href="/ipd" />}
                {beds && <BoardFigure label="Free beds" value={beds.free} hint={`${beds.cleaning} being cleaned, ${beds.blocked} held`} href="/ipd" />}
              </div>
            ) : <p className="px-4 py-6 text-sm text-brand-100">Loading today&apos;s figures…</p>}
          </div>
        </div>
      </section>

      {/* What needs the owner: discounts to approve, urgent lab work, stock. */}
      {(today || lab || pharmacy) && (
        <section aria-label="Needs attention" className="grid divide-y divide-rule overflow-hidden rounded-sheet border border-rule bg-white md:grid-cols-3 md:divide-x md:divide-y-0">
          <AttentionCell href="/billing" icon={Receipt} level={today && today.pendingDiscounts > 0 ? "warn" : "ok"}
                         title={today ? (today.pendingDiscounts > 0 ? `${today.pendingDiscounts} discount${today.pendingDiscounts > 1 ? "s" : ""} to approve` : "No discounts waiting") : "Discounts"}
                         text={today && today.pendingDiscounts > 0 ? "Bills are on hold until you decide" : "Every discount request is decided"} />
          <AttentionCell href="/lab" icon={FlaskConical} level={urgentLab > 0 ? "alert" : "ok"}
                         title={lab ? `${lab.filter((o) => o.status !== "COMPLETED").length} lab orders pending` : "Laboratory"}
                         text={lab ? `${urgentLab > 0 ? `${urgentLab} urgent waiting. ` : ""}${lab.filter((o) => o.status === "ORDERED").length} samples to collect, ${lab.filter((o) => o.status === "COMPLETED").length} reports released today` : "Loading…"} />
          <AttentionCell href="/pharmacy" icon={Pill} level={pharmacy && pharmacy.outOfStock > 0 ? "alert" : stockProblems > 0 ? "warn" : "ok"}
                         title={pharmacy ? (pharmacy.outOfStock > 0 ? `${pharmacy.outOfStock} medicines out of stock` : `${stockProblems} medicines running low`) : "Pharmacy"}
                         text={pharmacy ? `${pharmacy.lowStock} low, ${pharmacy.expiringSoon} batches expire within 60 days` : "Loading…"} />
        </section>
      )}

      {/* Money still to come from schemes and insurers, and today's summary to send on WhatsApp. */}
      <div className="grid gap-5 lg:grid-cols-2">
        <ClaimsSummaryCard />
        <DailySummaryCard />
      </div>

      {/* The monthly Form F report due by the 5th, and store items running low or expiring. */}
      <div className="grid gap-5 lg:grid-cols-2">
        <FormFDueCard />
        <StoreAlertsCard />
      </div>

      <section>
        <div className="mb-4 flex flex-wrap items-center justify-between gap-3">
          <h2 className="font-display text-2xl font-semibold">How the hospital is doing</h2>
          <div role="radiogroup" aria-label="Period" className="inline-flex rounded-md border border-[#A9BCBD] bg-white p-0.5 text-sm">
            {[7, 30, 90].map((d) => (
              <button key={d} role="radio" aria-checked={days === d} onClick={() => setDays(d)}
                      className={`rounded px-3.5 py-1.5 ${days === d ? "bg-brand-600 font-semibold text-white" : "text-slate-700 hover:bg-brand-50 hover:text-ink"}`}>
                {d} days
              </button>
            ))}
          </div>
        </div>
        {error && <p role="alert" className="alert-strip mb-4">{error}</p>}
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
              <Panel title="OPD visits per day" note="OPD is closed on Sundays">
                <div className="h-60">
                  <ResponsiveContainer width="100%" height="100%">
                    <BarChart data={report.daily} margin={{ top: 4, right: 4, bottom: 0, left: -18 }} barCategoryGap={2}>
                      <CartesianGrid vertical={false} stroke={GRID} />
                      <XAxis dataKey="date" tickFormatter={dayLabel} tick={AXIS} tickLine={false} axisLine={{ stroke: "#C9D6D6" }} minTickGap={24} />
                      <YAxis allowDecimals={false} tick={AXIS} tickLine={false} axisLine={false} />
                      <Tooltip cursor={{ fill: "rgba(15,62,70,0.06)" }} content={({ active, payload }) => {
                        if (!active || !payload?.length) return null;
                        const d = payload[0].payload as ReportOverview["daily"][number];
                        return <TipBox title={weekday(d.date)} lines={[`${d.visits} visits`, `${d.newPatients} new patients`]} />;
                      }} />
                      <Bar dataKey="visits" fill={SERIES} radius={[4, 4, 0, 0]} maxBarSize={24} isAnimationActive={false} />
                    </BarChart>
                  </ResponsiveContainer>
                </div>
              </Panel>

              <Panel title="Collections per day" note={<span className="inline-flex flex-wrap items-center gap-x-3 gap-y-1">
                <span className="inline-flex items-center gap-1.5"><span className="h-2.5 w-2.5 rounded-sm" style={{ background: SERIES }} aria-hidden />Day&apos;s total</span>
                <span className="inline-flex items-center gap-1.5"><span className="h-0.5 w-4" style={{ background: AVERAGE }} aria-hidden />7-day average</span>
              </span>}>
                <div className="h-60">
                  <ResponsiveContainer width="100%" height="100%">
                    <ComposedChart data={collections} margin={{ top: 4, right: 4, bottom: 0, left: -6 }} barCategoryGap={2}>
                      <CartesianGrid vertical={false} stroke={GRID} />
                      <XAxis dataKey="date" tickFormatter={dayLabel} tick={AXIS} tickLine={false} axisLine={{ stroke: "#C9D6D6" }} minTickGap={24} />
                      <YAxis tick={AXIS} tickLine={false} axisLine={false} tickFormatter={(v) => `₹${shortINR.format(v)}`} />
                      <Tooltip cursor={{ fill: "rgba(15,62,70,0.06)" }} content={({ active, payload }) => {
                        if (!active || !payload?.length) return null;
                        const d = payload[0].payload as (typeof collections)[number];
                        return <TipBox title={`${weekday(d.date)}${d.today ? ", so far" : ""}`}
                                       lines={[`${formatINR(d.revenue)} collected`, ...(d.average !== null ? [`7-day average ${wholeINR.format(d.average)}`] : [])]} />;
                      }} />
                      <Bar dataKey="revenue" fill={SERIES} radius={[4, 4, 0, 0]} maxBarSize={24} isAnimationActive={false}
                           shape={(props: unknown) => {
                             const { x, y, width, height, payload } = props as { x: number; y: number; width: number; height: number; payload: { today: boolean } };
                             if (!height || height <= 0) return <g />;
                             const r = Math.min(4, width / 2, height);
                             const path = `M${x},${y + height} V${y + r} Q${x},${y} ${x + r},${y} H${x + width - r} Q${x + width},${y} ${x + width},${y + r} V${y + height} Z`;
                             return payload.today
                               ? <path d={path} fill="#ffffff" stroke={SERIES} strokeWidth={1.5} strokeDasharray="3 2" />
                               : <path d={path} fill={SERIES} />;
                           }} />
                      <Line type="linear" dataKey="average" stroke={AVERAGE} strokeWidth={2} dot={false} connectNulls={false}
                            activeDot={{ r: 4, stroke: "#fff", strokeWidth: 2 }} isAnimationActive={false} />
                    </ComposedChart>
                  </ResponsiveContainer>
                </div>
                <p className="mt-3 text-xs text-slate-500">
                  Total {wholeINR.format(Number(t.revenue))}. Inpatient deposits are taken on the day of admission, so busy admission days
                  stand tall{busiest && busiest.revenue > 0 ? ` (highest: ${weekday(busiest.date)}, ${wholeINR.format(busiest.revenue)})` : ""}. Today&apos;s bar is outlined until the day ends.
                </p>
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
                    <div className="flex h-3 gap-[2px] overflow-hidden rounded-full" role="img"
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
                          <span className="w-24 text-right font-medium tabular-nums">{wholeINR.format(m.amount)}</span>
                        </li>
                      ))}
                    </ul>
                    <p className="mt-5 border-t border-rule pt-3 text-xs text-slate-500">
                      Average OPD bill {formatINR(t.averageBill)} across {t.consultations.toLocaleString("en-IN")} consultations.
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

function AttentionCell({ href, icon: Icon, level, title, text }: {
  href: string; icon: typeof Pill; level: "ok" | "warn" | "alert"; title: string; text: string;
}) {
  const rail = level === "alert" ? "bg-red-700" : level === "warn" ? "bg-amber-500" : "";
  const iconTone = level === "alert" ? "text-red-700" : level === "warn" ? "text-amber-700" : "text-brand-700";
  const Shown = level === "alert" ? TriangleAlert : Icon;
  return (
    <Link href={href} className="relative flex gap-3 px-5 py-4 hover:bg-brand-50/60">
      {rail && <span className={`absolute inset-y-0 left-0 w-1 ${rail}`} aria-hidden />}
      <Shown className={`mt-0.5 h-5 w-5 shrink-0 ${iconTone}`} aria-hidden />
      <span className="min-w-0">
        <span className={`block font-semibold ${level === "alert" ? "text-red-800" : "text-ink"}`}>{title}</span>
        <span className="block text-sm text-slate-600">{text}</span>
      </span>
    </Link>
  );
}
