import type { BedBoard, BedStatus } from "@/lib/types";

// Every bed in the hospital as one cell, ward by ward: the whole hospital at a glance.
// "dark" is for the teal counter board on the owner's dashboard; "light" for a white sheet.
const CELL: Record<"dark" | "light", Record<BedStatus, string>> = {
  dark: {
    OCCUPIED: "bg-brand-100",
    FREE: "border border-brand-200/50 bg-transparent",
    CLEANING: "bg-marigold-400",
    BLOCKED: "bg-[#5E7C82]",
  },
  light: {
    OCCUPIED: "bg-brand-600",
    FREE: "border border-[#9FB4B6] bg-white",
    CLEANING: "bg-marigold-400",
    BLOCKED: "bg-slate-300",
  },
};

const STATUS_WORD: Record<BedStatus, string> = { OCCUPIED: "occupied", FREE: "free", CLEANING: "being cleaned", BLOCKED: "held" };

export function BedMap({ board, tone = "light" }: { board: BedBoard; tone?: "dark" | "light" }) {
  const cell = CELL[tone];
  const muted = tone === "dark" ? "text-brand-100/80" : "text-slate-600";
  const strong = tone === "dark" ? "text-white" : "text-ink";
  return (
    <div>
      <ul className="space-y-2.5">
        {board.wards.map((w) => {
          const used = w.beds.filter((b) => b.status === "OCCUPIED").length;
          return (
            <li key={w.wardId} className="grid grid-cols-[minmax(0,10.5rem)_1fr_auto] items-center gap-3">
              <span className={`truncate text-sm ${strong}`} title={w.name}>{w.name}</span>
              <span className="flex flex-wrap gap-[3px]" role="img"
                    aria-label={`${w.name}: ${used} of ${w.beds.length} beds occupied`}>
                {w.beds.map((b) => (
                  <span key={b.bedId} title={`${b.code}: ${STATUS_WORD[b.status]}${b.patientName ? `, ${b.patientName}` : ""}`}
                        className={`h-4 w-4 rounded-[3px] ${cell[b.status]}`} />
                ))}
              </span>
              <span className={`text-right text-sm tabular-nums ${muted}`}><span className={`font-semibold ${strong}`}>{used}</span>/{w.beds.length}</span>
            </li>
          );
        })}
      </ul>
      <ul className={`mt-4 flex flex-wrap gap-x-5 gap-y-1 text-xs ${muted}`}>
        {(["OCCUPIED", "FREE", "CLEANING", "BLOCKED"] as BedStatus[]).map((s) => (
          <li key={s} className="flex items-center gap-1.5">
            <span className={`h-3 w-3 rounded-[3px] ${cell[s]}`} aria-hidden />
            {s === "OCCUPIED" ? "Occupied" : s === "FREE" ? "Free" : s === "CLEANING" ? "Being cleaned" : "Held"}
          </li>
        ))}
      </ul>
    </div>
  );
}
