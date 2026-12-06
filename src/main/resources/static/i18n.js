// jun-hub i18n — tiny, dependency-free. English is the default and lives in the HTML/JS.
// Korean / Japanese dictionaries live in /base/lang/<code>.json and load on demand.
//
//   HTML:   <span data-i18n="tool.pdf.name">PDF</span>
//           <input data-i18n-ph="qr.input.ph" placeholder="https://example.com or any text">
//   JS:     import { t, onChange } from "/hub/i18n.js";
//           t("status.done", { n: 3 })            // → "Done 3/3" (or dictionary equivalent)
//           el.innerHTML = `<span data-i18n="x.y">English default</span>`; apply(el);
//
// Storage key: jun-lang. Missing keys fall back to English (never blank).

const KEY = "jun-lang";
export const SUPPORTED = ["en", "ko", "ja"];
export const NAMES = { en: "English", ko: "한국어", ja: "日本語" };

let lang = "en";
let dict = {}; // { "tool.pdf.name": "PDF", ... } for the active non-English language
const listeners = new Set();
const loading = new Map();

function detect() {
  try {
    const saved = localStorage.getItem(KEY);
    if (saved && SUPPORTED.includes(saved)) return saved;
  } catch (_) {}
  const nav = (navigator.language || "en").slice(0, 2);
  return SUPPORTED.includes(nav) ? nav : "en";
}

async function load(code) {
  if (code === "en") return {};
  if (loading.has(code)) return loading.get(code);
  const p = fetch(`/base/lang/${code}.json`, { cache: "no-cache" })
    .then((r) => {
      if (!r.ok) throw new Error("lang " + code + ": HTTP " + r.status);
      return r.json();
    })
    .catch((e) => {
      console.warn("[i18n] falling back to English:", e.message);
      return {};
    })
    .finally(() => loading.delete(code));
  loading.set(code, p);
  return p;
}

/** Translate a key with optional params. Falls back to `fallback` (or the key itself). */
export function t(key, params, fallback) {
  let s = dict[key] ?? fallback ?? key;
  if (params) for (const k in params) s = s.replaceAll(`{${k}}`, params[k]);
  return s;
}

/** Apply data-i18n / data-i18n-html / data-i18n-ph / data-i18n-title / data-i18n-aria to all descendants of root (root included). */
export function apply(root = document) {
  const sel = "[data-i18n],[data-i18n-html],[data-i18n-ph],[data-i18n-title],[data-i18n-aria]";
  root.querySelectorAll(sel).forEach((el) => {
    if (el.dataset.i18n) el.textContent = t(el.dataset.i18n, null, el.dataset.i18nEn ?? el.textContent);
    if (el.dataset.i18nHtml) el.innerHTML = t(el.dataset.i18nHtml, null, el.dataset.i18nHtmlEn ?? el.innerHTML);
    if (el.dataset.i18nPh) el.placeholder = t(el.dataset.i18nPh, null, el.dataset.i18nPhEn ?? el.placeholder);
    if (el.dataset.i18nTitle) el.title = t(el.dataset.i18nTitle, null, el.dataset.i18nTitleEn ?? el.title);
    if (el.dataset.i18nAria) el.setAttribute("aria-label", t(el.dataset.i18nAria, null, el.dataset.i18nAriaEn ?? el.getAttribute("aria-label")));
  });
  // <title> and <html lang>
  const titleEl = document.querySelector("title[data-i18n]");
  if (titleEl) document.title = t(titleEl.dataset.i18n, null, titleEl.dataset.i18nEn ?? document.title);
  document.documentElement.lang = lang;
}

/** Remember the English originals the first time we touch an element, so switching back to EN is exact. */
export function snapshot(root = document) {
  root.querySelectorAll("[data-i18n],[data-i18n-html],[data-i18n-ph],[data-i18n-title],[data-i18n-aria]").forEach((el) => {
    if (el.dataset.i18n && el.dataset.i18nEn === undefined) el.dataset.i18nEn = el.textContent;
    if (el.dataset.i18nHtml && el.dataset.i18nHtmlEn === undefined) el.dataset.i18nHtmlEn = el.innerHTML;
    if (el.dataset.i18nPh && el.dataset.i18nPhEn === undefined) el.dataset.i18nPhEn = el.placeholder;
    if (el.dataset.i18nTitle && el.dataset.i18nTitleEn === undefined) el.dataset.i18nTitleEn = el.title;
    if (el.dataset.i18nAria && el.dataset.i18nAriaEn === undefined) el.dataset.i18nAriaEn = el.getAttribute("aria-label");
  });
}

export function getLang() {
  return lang;
}

export async function setLang(code, { persist = true } = {}) {
  if (!SUPPORTED.includes(code)) code = "en";
  lang = code;
  if (persist) try { localStorage.setItem(KEY, code); } catch (_) {}
  dict = await load(code);
  apply();
  listeners.forEach((fn) => fn(lang));
}

export function onChange(fn) {
  listeners.add(fn);
  return () => listeners.delete(fn);
}

/** Initialise: detect language, snapshot the English originals, load dictionary, apply. Call once on page load. */
export async function init() {
  lang = detect();
  snapshot(); // capture the English defaults before any translation overwrites them
  if (lang !== "en") {
    dict = await load(lang);
    apply();
  } else {
    document.documentElement.lang = "en";
  }
  return lang;
}

/** Build the language switcher. Returns a <div> you can append anywhere. */
export function switcher({ className = "lang-sw" } = {}) {
  const wrap = document.createElement("div");
  wrap.className = className;
  wrap.setAttribute("role", "group");
  wrap.setAttribute("aria-label", "Language");
  for (const code of SUPPORTED) {
    const b = document.createElement("button");
    b.type = "button";
    b.className = "lang-sw-btn";
    b.dataset.lang = code;
    b.textContent = NAMES[code];
    b.setAttribute("aria-pressed", "false");
    b.addEventListener("click", () => setLang(code));
    wrap.appendChild(b);
  }
  const sync = (l) => wrap.querySelectorAll("button").forEach((b) => b.setAttribute("aria-pressed", String(b.dataset.lang === l)));
  sync(lang);
  onChange(sync);
  return wrap;
}
