"use client";

import QRCode from "qrcode";
import { useEffect, useState } from "react";

/** A QR code for the booking link, drawn as SVG in the browser so it prints sharply at any size. */
export function BookingQr({ url, className = "" }: { url: string; className?: string }) {
  const [svg, setSvg] = useState<string | null>(null);
  useEffect(() => {
    if (!url) return;
    QRCode.toString(url, { type: "svg", margin: 1, errorCorrectionLevel: "M", color: { dark: "#12203A", light: "#FFFFFF" } })
      .then(setSvg)
      .catch(() => setSvg(null));
  }, [url]);
  if (!svg) return <div className={`aspect-square bg-paper ${className}`} />;
  // The SVG is made here from the hospital's own link, not from anything a user typed.
  return <div className={`[&>svg]:h-full [&>svg]:w-full ${className}`} role="img" aria-label={`QR code for ${url}`}
              dangerouslySetInnerHTML={{ __html: svg }} />;
}

export function bookingUrl(code: string): string {
  if (typeof window === "undefined") return `/book/${code}`;
  return `${window.location.origin}/book/${code}`;
}

export function isLocalAddress(): boolean {
  if (typeof window === "undefined") return false;
  return ["localhost", "127.0.0.1", "[::1]"].includes(window.location.hostname);
}
