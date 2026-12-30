import type { Metadata } from "next";
// Mukta: running text, tables and forms, Marathi and English in one family.
import "@fontsource/mukta/400.css";
import "@fontsource/mukta/500.css";
import "@fontsource/mukta/600.css";
import "@fontsource/mukta/700.css";
// Anek (variable weight and width): tokens, bed codes, figures, page titles.
import "@fontsource-variable/anek-latin/standard.css";
import "@fontsource-variable/anek-devanagari/standard.css";
// IBM Plex stays for the A4 print pages, which keep their original look.
import "@fontsource/ibm-plex-sans/400.css";
import "@fontsource/ibm-plex-sans/500.css";
import "@fontsource/ibm-plex-sans/600.css";
import "@fontsource/ibm-plex-sans/700.css";
import "@fontsource/ibm-plex-sans-condensed/600.css";
import "@fontsource/ibm-plex-sans-condensed/700.css";
import "@fontsource/ibm-plex-sans-devanagari/400.css";
import "@fontsource/ibm-plex-sans-devanagari/500.css";
import "@fontsource/ibm-plex-sans-devanagari/600.css";
import "@fontsource/ibm-plex-sans-devanagari/700.css";
// Register and seal: Archivo (variable weight and width) for English and figures, Yuji Syuku for seals
// (Latin letters only, so the file stays small).
import "@fontsource-variable/archivo/wdth.css";
import "@fontsource/yuji-syuku/latin-400.css";
import "./globals.css";
import { DEFAULT_THEME, themeBootScript } from "@/lib/theme-config";

export const metadata: Metadata = {
  title: "MediCore HMS",
  description: "Hospital management for independent hospitals",
};

export default function RootLayout({ children }: { children: React.ReactNode }) {
  return (
    <html lang="en-IN" data-theme={DEFAULT_THEME} suppressHydrationWarning>
      <head>
        {/* Picks this browser's chosen design before the first paint (see src/lib/theme.ts). */}
        <script dangerouslySetInnerHTML={{ __html: themeBootScript }} />
      </head>
      <body>{children}</body>
    </html>
  );
}
