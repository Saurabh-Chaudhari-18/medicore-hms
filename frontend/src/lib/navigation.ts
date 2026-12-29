import {
  Baby, BedDouble, HeartPulse, Building2, BookUser, Scissors, Syringe, Globe, BriefcaseMedical, CalendarClock, CircleUser, ClipboardList, FlaskConical, LayoutDashboard,
  MonitorPlay, Pill, Receipt, ShieldCheck, Tags, UserCog, Users, type LucideIcon,
} from "lucide-react";
import { ClipboardCheck, MessageCircle, PhoneCall } from "lucide-react";
import { FileSpreadsheet, Hospital, Landmark, Package, Percent, Wallet } from "lucide-react";
import { FileCheck, ScanLine } from "lucide-react";
import { FilePen, Siren } from "lucide-react";
import { Activity, Clock3, Star, Utensils } from "lucide-react";
import { Biohazard, Boxes, ShieldAlert, ShoppingBag } from "lucide-react";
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
  { href: "/follow-ups", label: "Follow-ups & reminders", icon: PhoneCall, roles: ["ADMIN", "RECEPTIONIST"] },
  { href: "/worklist", label: "My worklist", icon: ClipboardList, roles: ["DOCTOR"] },
  { href: "/favourites", label: "Prescription favourites", icon: Star, roles: ["DOCTOR"] },
  { href: "/billing", label: "OPD billing", icon: Receipt, roles: ["ADMIN", "CASHIER"] },
  { href: "/daily-summary", label: "Daily summary", icon: ClipboardCheck, roles: ["ADMIN"] },
  { href: "/ipd", label: "Beds & inpatients", icon: BedDouble, roles: ["ADMIN", "RECEPTIONIST", "DOCTOR", "NURSE", "CASHIER"], section: "Hospital" },
  { href: "/lab", label: "Laboratory", icon: FlaskConical, roles: ["ADMIN", "LAB_TECH"], section: "Hospital" },
  { href: "/pharmacy", label: "Pharmacy", icon: Pill, roles: ["ADMIN", "PHARMACIST"], section: "Hospital" },
  { href: "/radiology", label: "X-ray & sonography", icon: ScanLine, roles: ["ADMIN", "RECEPTIONIST", "DOCTOR", "NURSE", "LAB_TECH"], section: "Hospital" },
  // Stores: controlled-drug registers, the consumables store and the biomedical waste register.
  { href: "/pharmacy/counter", label: "Counter sale", icon: ShoppingBag, roles: ["PHARMACIST"], section: "Hospital" },
  { href: "/store", label: "OT and ward store", icon: Boxes, roles: ["ADMIN", "PHARMACIST", "NURSE"], section: "Hospital" },
  { href: "/display", label: "Waiting-room screen", icon: MonitorPlay, roles: ["ADMIN", "RECEPTIONIST"], external: true, section: "Hospital" },
  { href: "/settings/online-booking", label: "Online booking", icon: Globe, roles: ["ADMIN", "RECEPTIONIST"], section: "Hospital" },
  // Legal: the medico-legal case register kept by casualty and reception.
  // Clinical: theatre, ICU, maternity and the nurses' medicine round.
  { href: "/ot", label: "Operation theatre", icon: Scissors, roles: ["ADMIN", "RECEPTIONIST", "DOCTOR", "NURSE"], section: "Clinical" },
  { href: "/icu", label: "ICU and PICU", icon: HeartPulse, roles: ["DOCTOR", "NURSE"], section: "Clinical" },
  { href: "/maternity", label: "Maternity", icon: Baby, roles: ["DOCTOR", "NURSE"], section: "Clinical" },
  { href: "/ipd/medicine-round", label: "Medicine round", icon: Syringe, roles: ["NURSE", "DOCTOR"], section: "Clinical" },
  // Ward nursing: shift handover with NEWS2, and the kitchen's diet list.
  { href: "/ward/handover", label: "Ward handover", icon: Activity, roles: ["NURSE", "DOCTOR"], section: "Clinical" },
  { href: "/ward/diet", label: "Diet list", icon: Utensils, roles: ["NURSE", "DOCTOR", "ADMIN"], section: "Clinical" },
  // Money: claims, the cash desk and the accountant's files.
  { href: "/claims", label: "Claims & schemes", icon: Landmark, roles: ["ADMIN", "CASHIER", "RECEPTIONIST"], section: "Money" },
  { href: "/cash", label: "Day-end cash", icon: Wallet, roles: ["ADMIN", "CASHIER", "RECEPTIONIST", "PHARMACIST"], section: "Money" },
  { href: "/accounts/export", label: "Accountant export", icon: FileSpreadsheet, roles: ["ADMIN", "CASHIER"], section: "Money" },
  // Registers the law asks the hospital to keep (folded, like Hospital setup).
  { href: "/mlc", label: "MLC register", icon: Siren, roles: ["ADMIN", "RECEPTIONIST", "DOCTOR"], section: "Registers" },
  { href: "/maternity/births", label: "Birth register", icon: BookUser, roles: ["ADMIN", "RECEPTIONIST", "DOCTOR", "NURSE"], section: "Registers" },
  { href: "/radiology/form-f-monthly", label: "Form F monthly report", icon: FileCheck, roles: ["ADMIN", "DOCTOR"], section: "Registers" },
  { href: "/pharmacy/controlled", label: "Controlled drugs", icon: ShieldAlert, roles: ["ADMIN", "PHARMACIST"], section: "Registers" },
  { href: "/bmw", label: "Biomedical waste", icon: Biohazard, roles: ["ADMIN", "NURSE"], section: "Registers" },
  { href: "/settings/doctors", label: "Doctors", icon: BriefcaseMedical, roles: ["ADMIN"], section: "Hospital setup" },
  { href: "/settings/services", label: "Services & fees", icon: Tags, roles: ["ADMIN"], section: "Hospital setup" },
  { href: "/settings/whatsapp", label: "WhatsApp messages", icon: MessageCircle, roles: ["ADMIN"], section: "Hospital setup" },
  { href: "/settings/ot", label: "Theatres & procedures", icon: Scissors, roles: ["ADMIN"], section: "Hospital setup" },
  { href: "/departments", label: "Departments", icon: Building2, roles: ["ADMIN"], section: "Hospital setup" },
  { href: "/settings/staff", label: "Staff accounts", icon: UserCog, roles: ["ADMIN"], section: "Hospital setup" },
  { href: "/audit", label: "Audit log", icon: ShieldCheck, roles: ["ADMIN"], section: "Hospital setup" },
  { href: "/settings/hospital", label: "Hospital profile & GSTIN", icon: Hospital, roles: ["ADMIN"], section: "Hospital setup" },
  { href: "/settings/packages", label: "Scheme packages", icon: Package, roles: ["ADMIN"], section: "Hospital setup" },
  { href: "/pharmacy/gst", label: "Medicine GST rates", icon: Percent, roles: ["ADMIN", "PHARMACIST"], section: "Hospital setup" },
  { href: "/settings/radiology", label: "Imaging list & PC&PNDT", icon: ScanLine, roles: ["ADMIN"], section: "Hospital setup" },
  { href: "/settings/consent-forms", label: "Consent forms", icon: FilePen, roles: ["ADMIN"], section: "Hospital setup" },
  { href: "/settings/ward-shifts", label: "Nursing shift times", icon: Clock3, roles: ["ADMIN"], section: "Hospital setup" },
  { href: "/account", label: "My account", icon: CircleUser, roles: ["ADMIN", "RECEPTIONIST", "DOCTOR", "CASHIER", "NURSE", "LAB_TECH", "PHARMACIST"], section: "You" },
];

export function navFor(role: Role): NavItem[] {
  return navItems.filter((item) => item.roles.includes(role));
}
