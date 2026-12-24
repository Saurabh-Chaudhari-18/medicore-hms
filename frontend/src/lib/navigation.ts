import {
  Baby, BedDouble, HeartPulse, Building2, BookUser, Scissors, Syringe, Globe, BriefcaseMedical, CalendarClock, CircleUser, ClipboardList, FlaskConical, LayoutDashboard,
  MonitorPlay, Pill, Receipt, ShieldCheck, Tags, UserCog, Users, type LucideIcon,
} from "lucide-react";
import type { Role } from "./api";

export interface NavItem {
  href: string;
  label: string;
  icon: LucideIcon;
  roles: Role[];
  section?: string;
  /** Opens in a new tab (the waiting-room screen). */
  external?: boolean;
}

// The screen list for the MVP. The backend enforces the same role rules on every request;
// hiding a link here is only for convenience, never for security.
export const navItems: NavItem[] = [
  { href: "/dashboard", label: "Dashboard", icon: LayoutDashboard, roles: ["ADMIN", "RECEPTIONIST", "DOCTOR", "CASHIER", "NURSE", "LAB_TECH", "PHARMACIST"] },
  { href: "/patients", label: "Patients", icon: Users, roles: ["ADMIN", "RECEPTIONIST", "DOCTOR"] },
  { href: "/appointments", label: "Appointments & queue", icon: CalendarClock, roles: ["ADMIN", "RECEPTIONIST"] },
  { href: "/worklist", label: "My worklist", icon: ClipboardList, roles: ["DOCTOR"] },
  { href: "/billing", label: "OPD billing", icon: Receipt, roles: ["ADMIN", "CASHIER"] },
  { href: "/ipd", label: "Beds & inpatients", icon: BedDouble, roles: ["ADMIN", "RECEPTIONIST", "DOCTOR", "NURSE", "CASHIER"], section: "Hospital" },
  { href: "/lab", label: "Laboratory", icon: FlaskConical, roles: ["ADMIN", "LAB_TECH"], section: "Hospital" },
  { href: "/pharmacy", label: "Pharmacy", icon: Pill, roles: ["ADMIN", "PHARMACIST"], section: "Hospital" },
  { href: "/display", label: "Waiting-room screen", icon: MonitorPlay, roles: ["ADMIN", "RECEPTIONIST"], external: true, section: "Hospital" },
  { href: "/settings/online-booking", label: "Online booking", icon: Globe, roles: ["ADMIN", "RECEPTIONIST"], section: "Hospital" },
  { href: "/ot", label: "Operation theatre", icon: Scissors, roles: ["ADMIN", "RECEPTIONIST", "DOCTOR", "NURSE"], section: "Clinical" },
  { href: "/icu", label: "ICU and PICU", icon: HeartPulse, roles: ["DOCTOR", "NURSE"], section: "Clinical" },
  { href: "/maternity", label: "Maternity", icon: Baby, roles: ["DOCTOR", "NURSE"], section: "Clinical" },
  { href: "/maternity/births", label: "Birth register", icon: BookUser, roles: ["ADMIN", "RECEPTIONIST", "DOCTOR", "NURSE"], section: "Clinical" },
  { href: "/ipd/medicine-round", label: "Medicine round", icon: Syringe, roles: ["NURSE", "DOCTOR"], section: "Clinical" },
  { href: "/settings/doctors", label: "Doctors", icon: BriefcaseMedical, roles: ["ADMIN"], section: "Hospital setup" },
  { href: "/settings/services", label: "Services & fees", icon: Tags, roles: ["ADMIN"], section: "Hospital setup" },
  { href: "/settings/ot", label: "Theatres & procedures", icon: Scissors, roles: ["ADMIN"], section: "Hospital setup" },
  { href: "/departments", label: "Departments", icon: Building2, roles: ["ADMIN"], section: "Hospital setup" },
  { href: "/settings/staff", label: "Staff accounts", icon: UserCog, roles: ["ADMIN"], section: "Hospital setup" },
  { href: "/audit", label: "Audit log", icon: ShieldCheck, roles: ["ADMIN"], section: "Hospital setup" },
  { href: "/account", label: "My account", icon: CircleUser, roles: ["ADMIN", "RECEPTIONIST", "DOCTOR", "CASHIER", "NURSE", "LAB_TECH", "PHARMACIST"], section: "You" },
];

export function navFor(role: Role): NavItem[] {
  return navItems.filter((item) => item.roles.includes(role));
}
