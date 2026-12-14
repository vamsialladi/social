import { commercialPublicOrigin } from './lcmConfig';

export const MODULE_LINK_TARGET = '_blank';
export const MODULE_LINK_REL = 'noopener noreferrer';
export const MODULE_WINDOW_FEATURES = 'noopener,noreferrer';

/** Open another TrueHunt module in a new tab only — never navigate the current (Social) tab. */
export function openModuleInNewTab(url) {
  if (typeof window === 'undefined') return null;
  try {
    return window.open(url, MODULE_LINK_TARGET, MODULE_WINDOW_FEATURES);
  } catch {
    return null;
  }
}

/** Left-click handler: keep Social in this tab, open the module URL in a new tab. */
export function openExternalModuleLink(event, url) {
  if (event) {
    event.preventDefault();
    event.stopPropagation();
  }
  return openModuleInNewTab(url);
}

function host() {
  return typeof window !== 'undefined' ? window.location.hostname : 'localhost';
}

function isLocalDevHost(hostname) {
  return hostname === 'localhost' || hostname === '127.0.0.1' || hostname === '[::1]';
}

/** Commercial LCM production workspace path on :8081. */
export const COMMERCIAL_PRODUCTION_TARGET = '/app/modules/cinema?form=PRODUCTION';

/** Same path when loaded through Social Vite proxy (stays on :5173). */
export const COMMERCIAL_PRODUCTION_PATH = COMMERCIAL_PRODUCTION_TARGET;

/** Social Protect Producer landing (SPA on :5173). */
export const PROTECT_PRODUCER_ROUTE = '/protect-producer';

export function protectProducerPageUrl() {
  if (typeof window !== 'undefined') {
    return `${window.location.protocol}//${window.location.host}${PROTECT_PRODUCER_ROUTE}`;
  }
  return `http://${host()}:5173${PROTECT_PRODUCER_ROUTE}`;
}

/** Commercial modules hub (Cinema, Serials, etc.). */
export const COMMERCIAL_MODULES_TARGET = '/app/modules';

/** Social route that opens the Commercial app modules page. */
export const COMMERCIAL_MODULES_ROUTE = '/lcm-modules';

export function commercialAppUrl(path = COMMERCIAL_MODULES_TARGET) {
  const normalized = path.startsWith('/') ? path : `/${path}`;
  return `${commercialPublicOrigin()}${normalized}`;
}

/** Commercial LCM sign-in. */
export const COMMERCIAL_LCM_LOGIN_TARGET = '/login';

export function commercialLcmLoginUrl() {
  return commercialAppUrl(COMMERCIAL_LCM_LOGIN_TARGET);
}

export const COMMERCIAL_REGISTER_TARGET = '/register';

export function commercialRegisterUrl() {
  return commercialAppUrl(COMMERCIAL_REGISTER_TARGET);
}

/** Open Commercial (LCM) in a new tab — keeps Social open in the current tab. */
export function openCommercialApp(path = COMMERCIAL_MODULES_TARGET) {
  return openModuleInNewTab(commercialAppUrl(path));
}

export function commercialProductionUrl() {
  return commercialAppUrl(COMMERCIAL_PRODUCTION_TARGET);
}

/**
 * Budget & Asset Management workspace (home-app) — Asset tab, Serials module.
 * Opens the Camera Assets / craft workspace shown in Commercial (view=assets).
 */
export const COMMERCIAL_ASSETS_TARGET =
  '/home-app/index.html?module=serials&view=assets';

/** Social handoff route → Commercial assets page. */
export const COMMERCIAL_ASSETS_ROUTE = '/lcm-assets';

export function commercialAssetsUrl() {
  if (typeof window !== 'undefined' && !isLocalDevHost(host())) {
    return `${apexPublicOrigin()}${COMMERCIAL_ASSETS_TARGET}`;
  }
  return commercialAppUrl(COMMERCIAL_ASSETS_TARGET);
}

/** Social “Asset manager” promo → Commercial asset module only (new tab). */
export function openCommercialAssetsInNewTab() {
  return openModuleInNewTab(commercialAssetsUrl());
}

/** Docker / nginx unified gateway on :8000 (all apps under one origin). */
function unifiedLocalGatewayOrigin() {
  if (typeof window === 'undefined') return '';
  const { origin, port, hostname } = window.location;
  if (isLocalDevHost(hostname) && (port === '8000' || port === '80' || port === '')) {
    return origin;
  }
  return '';
}

function moduleSubdomainOrigin(subdomain) {
  if (typeof window === 'undefined' || isLocalDevHost(host())) {
    const ports = { tickets: 5174, theatre: 5175, release: 5176 };
    return `http://${host()}:${ports[subdomain] || 5174}`;
  }
  const labels = host().split('.');
  const apex = labels.length >= 2 ? labels.slice(-2).join('.') : host();
  return `https://${subdomain}.${apex}`;
}

/** Same-origin apex (avoids broken tickets.* subdomain proxies on some hosts). */
export function apexPublicOrigin() {
  if (typeof window === 'undefined') {
    return '';
  }
  const { hostname, protocol, origin } = window.location;
  if (isLocalDevHost(hostname)) {
    return origin;
  }
  const labels = hostname.split('.');
  if (labels.length >= 2) {
    const apex = labels.slice(-2).join('.');
    if (hostname === apex || hostname === `www.${apex}`) {
      return origin;
    }
    return `${protocol}//${apex}`;
  }
  return origin;
}

/** Zinewood customer ticket booking — apex /tickets-app/login (nginx root /tickets-app/ must serve tickets SPA). */
export function ticketsBookingUrl() {
  const ticketsEntry = '/tickets-app/login';
  if (typeof window !== 'undefined') {
    const { origin, port, hostname } = window.location;
    if (!isLocalDevHost(hostname)) {
      return `${apexPublicOrigin()}${ticketsEntry}`;
    }
    if (port === '8000' || port === '80' || port === '') {
      return `${origin}${ticketsEntry}`;
    }
  }
  return `${moduleSubdomainOrigin('tickets')}/login`;
}

/** Release Management → Theatre & Distribution, then open Tickets in a new tab. */
export function releaseTheatreTicketsUrl() {
  if (typeof window !== 'undefined' && !isLocalDevHost(host())) {
    return `${apexPublicOrigin()}/release-app/?view=theatre&open=tickets`;
  }
  const gateway = unifiedLocalGatewayOrigin();
  if (gateway) return `${gateway}/release-app/?view=theatre&open=tickets`;
  return `${moduleSubdomainOrigin('release')}/?view=theatre&open=tickets`;
}

export function openReleaseTicketsInNewTab() {
  return openModuleInNewTab(releaseTheatreTicketsUrl());
}

/** ZINETICKET on Social home → customer booking app (Zinewood landing). */
export function openTicketsBookingInNewTab() {
  return openModuleInNewTab(ticketsBookingUrl());
}

export function openReleaseManagementInNewTab() {
  return openModuleInNewTab(releaseManagementUrl());
}

export function openZinewoodPortalInNewTab(portalSlug) {
  return openModuleInNewTab(zinewoodPortalUrl(portalSlug));
}

export function openDistributorAdminInNewTab() {
  return openZinewoodPortalInNewTab('distributor-admin');
}

export function openSuperAdminInNewTab() {
  return openZinewoodPortalInNewTab('super-admin');
}

/** Zinewood Admin Theatre (theatre booking admin portal) on apex /theatre-app/. */
export function theatreBookingAdminUrl() {
  if (typeof window !== 'undefined' && !isLocalDevHost(host())) {
    return `${apexPublicOrigin()}/theatre-app/theatre-booking-admin/`;
  }
  const gateway = unifiedLocalGatewayOrigin();
  if (gateway) return `${gateway}/theatre-app/theatre-booking-admin/`;
  return `${moduleSubdomainOrigin('theatre')}/theatre-booking-admin/`;
}

/** @deprecated use theatreBookingAdminUrl */
export function theatreAdminUrl() {
  return theatreBookingAdminUrl();
}

/** Zinewood admin portals (Super Admin, Distributor, Release, …) on apex paths in production. */
export function zinewoodPortalUrl(portalSlug) {
  const slug = String(portalSlug || '').replace(/^\/+|\/+$/g, '');
  if (!slug) return apexPublicOrigin() || '/';
  if (typeof window !== 'undefined' && isLocalDevHost(host())) {
    return `${window.location.origin}/theatre-app/${slug}/`;
  }
  return `${apexPublicOrigin()}/${slug}/`;
}

export function superAdminPortalUrl() {
  return zinewoodPortalUrl('super-admin');
}

export function distributorAdminPortalUrl() {
  return zinewoodPortalUrl('distributor-admin');
}

export function releaseAdminPortalUrl() {
  return zinewoodPortalUrl('release-admin');
}

export function openTheatreBookingAdminInNewTab() {
  return openModuleInNewTab(theatreBookingAdminUrl());
}

/** Release Management app (apex /release-app/ in production, :8081 in local dev). Kept for the updated social UI. */
export function releaseManagementUrl() {
  if (typeof window !== 'undefined' && !isLocalDevHost(host())) {
    return `${apexPublicOrigin()}/release-app/`;
  }
  const gateway = unifiedLocalGatewayOrigin();
  if (gateway) return `${gateway}/release-app/`;
  return `${moduleSubdomainOrigin('release')}/`;
}
