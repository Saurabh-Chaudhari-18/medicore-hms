import type { Role } from "./api";

export interface NavItem {
  href: string;
  label: string;
  roles: Role[];
  section?: string;
}

// The screen list for the MVP. The backend enforces the same role rules on every request;
// hiding a link here is only for convenience, never for security.
export const navItems: NavItem[] = [
  { href: "/dashboard", label: "Dashboard", roles: ["ADMIN", "RECEPTIONIST", "DOCTOR", "CASHIER"] },
  { href: "/patients", label: "Patients", roles: ["ADMIN", "RECEPTIONIST", "DOCTOR"] },
  { href: "/appointments", label: "Appointments & queue", roles: ["ADMIN", "RECEPTIONIST"] },
  { href: "/worklist", label: "My worklist", roles: ["DOCTOR"] },
  { href: "/billing", label: "Billing", roles: ["ADMIN", "CASHIER"] },
  { href: "/settings/doctors", label: "Doctors", roles: ["ADMIN"], section: "Hospital setup" },
  { href: "/settings/services", label: "Services & fees", roles: ["ADMIN"], section: "Hospital setup" },
  { href: "/departments", label: "Departments", roles: ["ADMIN"], section: "Hospital setup" },
  { href: "/settings/staff", label: "Staff accounts", roles: ["ADMIN"], section: "Hospital setup" },
  { href: "/audit", label: "Audit log", roles: ["ADMIN"], section: "Hospital setup" },
  { href: "/account", label: "My account", roles: ["ADMIN", "RECEPTIONIST", "DOCTOR", "CASHIER"], section: "Account" },
];

export function navFor(role: Role): NavItem[] {
  return navItems.filter((item) => item.roles.includes(role));
}
