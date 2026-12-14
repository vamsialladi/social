// Commercial LCM — local dev uses :8081; production uses HTTPS via Nginx (never :8081 in the browser).

function isLocalDevHost(hostname) {
  return (
    hostname === 'localhost' ||
    hostname === '127.0.0.1' ||
    hostname === '[::1]' ||
    /^(10\.|192\.168\.|172\.(1[6-9]|2\d|3[01])\.)/.test(hostname)
  );
}

/** Reject Coolify misconfig like https://truehunt.in:8081 (Tomcat is HTTP-only on 8081). */
function normalizeCommercialEnvUrl(raw) {
  const trimmed = String(raw || '').trim();
  if (!trimmed) return '';
  try {
    const u = new URL(trimmed);
    if (u.port === '8081') {
      const labels = u.hostname.split('.');
      if (labels.length >= 2 && !isLocalDevHost(u.hostname)) {
        const apex = labels.slice(-2).join('.');
        if (u.hostname === apex || u.hostname === `www.${apex}`) {
          return `https://commercial.${apex}`;
        }
        if (u.hostname.startsWith('commercial.')) {
          return `https://${u.hostname}`;
        }
        return `https://${u.hostname}`;
      }
    }
    return trimmed.replace(/\/$/, '');
  } catch {
    return trimmed.replace(/\/$/, '');
  }
}

/** Public base URL for Commercial (no trailing slash). */
export function commercialPublicOrigin() {
  if (typeof window !== 'undefined') {
    const { hostname, protocol, origin, port } = window.location;
    if (isLocalDevHost(hostname)) {
      // Docker/nginx on one port (e.g. :8000) proxies commercial; Tomcat :8081 is not always published.
      if (port && port !== '8081') {
        return origin.replace(/\/$/, '');
      }
      return `${protocol}//${hostname}:8081`;
    }
    const labels = hostname.split('.');
    if (labels.length >= 2) {
      const apex = labels.slice(-2).join('.');
      if (hostname === apex || hostname === `www.${apex}`) {
        // Apex nginx proxies /app/, /login, etc. — avoid commercial.* redirect loops.
        return origin;
      }
      if (hostname.startsWith('commercial.')) {
        return `${protocol}//${apex}`;
      }
    }
  }
  const fromEnv = normalizeCommercialEnvUrl(import.meta.env.VITE_COMMERCIAL_URL);
  if (fromEnv) {
    return fromEnv;
  }
  if (typeof window === 'undefined') {
    return 'http://localhost:8081';
  }
  return window.location.origin;
}

/** @deprecated Use commercialPublicOrigin() so Docker (:8000) and Vite dev (:5173) resolve at runtime. */
export function getCommercialAppUrl() {
  return `${commercialPublicOrigin()}/`;
}