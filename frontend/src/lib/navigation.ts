import type { Role } from "./api";

export interface NavItem {
  href: string;
  label: string;
  roles: Role[];
  /** Planned for a later MVP step; shown greyed out so the demo shows what is coming. */
  comingSoon?: boolean;
}

// The screen list for the MVP. The backend enforces the same role rules on every request;
// hiding a link here is only for convenience, never for security.
export const navItems: NavItem[] = [
  { href: "/dashboard", label: "Dashboard", roles: ["ADMIN", "RECEPTIONIST", "DOCTOR", "CASHIER"] },
  { href: "/patients", label: "Patients", roles: ["ADMIN", "RECEPTIONIST", "DOCTOR"], comingSoon: true },
  { href: "/appointments", label: "Appointments & queue", roles: ["ADMIN", "RECEPTIONIST", "DOCTOR"], comingSoon: true },
  { href: "/consultations", label: "Consultations", roles: ["DOCTOR"], comingSoon: true },
  { href: "/billing", label: "Billing", roles: ["ADMIN", "CASHIER"], comingSoon: true },
  { href: "/departments", label: "Departments", roles: ["ADMIN", "RECEPTIONIST", "DOCTOR", "CASHIER"] },
  { href: "/audit", label: "Audit log", roles: ["ADMIN"] },
];

export function navFor(role: Role): NavItem[] {
  return navItems.filter((item) => item.roles.includes(role));
}
