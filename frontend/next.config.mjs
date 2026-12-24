/** @type {import('next').NextConfig} */
const backend = process.env.BACKEND_URL || "http://localhost:8080";

const dev = process.env.NODE_ENV !== "production";

// What pages may load and who may frame them. Next.js puts small inline scripts in each page, so inline scripts
// stay allowed; everything else must come from this web app itself.
const contentSecurityPolicy = [
  "default-src 'self'",
  `script-src 'self' 'unsafe-inline'${dev ? " 'unsafe-eval'" : ""}`,
  "style-src 'self' 'unsafe-inline'",
  "img-src 'self' data: blob:",
  "font-src 'self' data:",
  `connect-src 'self'${dev ? " ws: wss:" : ""}`,
  "frame-ancestors 'self'",
  "base-uri 'self'",
  "form-action 'self'",
  "object-src 'none'",
].join("; ");

const nextConfig = {
  // Off so each screen loads once in development too; otherwise every record view is audited twice.
  reactStrictMode: false,
  poweredByHeader: false,
  // No floating dev badge over the menu in development.
  devIndicators: false,
  // Docker runs the self-contained server that this produces (see frontend/Dockerfile).
  output: "standalone",
  // The browser only ever talks to this web app; API calls are forwarded to the backend,
  // so the session cookie stays same-origin and no CORS is needed.
  async rewrites() {
    return [{ source: "/api/:path*", destination: `${backend}/api/:path*` }];
  },
  async headers() {
    return [{
      source: "/:path*",
      headers: [
        { key: "Content-Security-Policy", value: contentSecurityPolicy },
        { key: "X-Frame-Options", value: "SAMEORIGIN" },
        { key: "X-Content-Type-Options", value: "nosniff" },
        { key: "Referrer-Policy", value: "strict-origin-when-cross-origin" },
        { key: "Permissions-Policy", value: "camera=(), microphone=(), geolocation=()" },
      ],
    }];
  },
};

export default nextConfig;
