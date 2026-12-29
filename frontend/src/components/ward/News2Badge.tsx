import { TriangleAlert } from "lucide-react";
import type { News2 } from "@/lib/types";
import { riskLabel, riskPill } from "@/lib/ward";

/**
 * NEWS2 beside an entry: the score and its risk in words. Medium and high carry the alert icon, so the warning never
 * rests on colour alone. An incomplete set shows its partial score only when that already means low-medium or more.
 */
export function News2Badge({ news2, muted = false, large = false }: { news2: News2 | null | undefined; muted?: boolean; large?: boolean }) {
  if (!news2) return <span className="text-slate-400">—</span>;
  const size = large ? "px-3 py-1 text-base" : "px-2 py-0.5 text-xs";
  if (!news2.risk) {
    return <span className={`inline-flex items-center rounded-full bg-paper ${size} text-slate-500`} title={`Not a full set: missing ${news2.missing.length}`}>Part set</span>;
  }
  if (muted) {
    return <span className={`inline-flex items-center gap-1 rounded-full bg-slate-100 ${size} font-medium text-slate-600`}>NEWS2 {news2.score}</span>;
  }
  const alert = news2.risk === "MEDIUM" || news2.risk === "HIGH" || news2.risk === "LOW_MEDIUM";
  return (
    <span className={`inline-flex items-center gap-1 whitespace-nowrap rounded-full ${size} font-semibold ${riskPill[news2.risk]}`}>
      {alert && <TriangleAlert className={large ? "h-4 w-4" : "h-3.5 w-3.5"} aria-hidden />}
      <span className="tabular-nums">{news2.complete ? "" : "≥ "}{news2.score}</span>
      <span className="font-medium">{riskLabel[news2.risk]}</span>
    </span>
  );
}
