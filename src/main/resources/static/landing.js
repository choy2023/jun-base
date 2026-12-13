// jun-base tool registry, the landing page renders from this list, so adding a tool is one entry.
// Mirrors jun-hub's tools.registry.js, but each tool here is server-backed (its own URL under /base/).
export const TOOLS = [
  {
    id: "shift",
    href: "/base/shift/",
    icon: "calendar",
    nameKey: "tool.shift.name",
    descKey: "tool.shift.desc",
    nameFallback: "Shift Planner",
    descFallback: "Weekly roster builder: staff availability, recurring templates, constraint-based auto-fill (fairness, max hours, minimum rest, senior cover), ICS export.",
    tags: ["spring-boot", "postgresql", "docker"],
  },
];

// Same inline-SVG icon set style as the hub (no icon library, no emoji: renders the same in every font).
const ICONS = {
  calendar: `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><rect x="3" y="4" width="18" height="18" rx="2"/><path d="M16 2v4M8 2v4M3 10h18"/><path d="M8 15h2M14 15h2M8 19h2"/></svg>`,
  grid: `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><rect x="3" y="3" width="18" height="18" rx="2"/><path d="M3 9h18M9 21V9"/></svg>`,
};

const GRID = document.getElementById("tool-grid");
const esc = (s) => String(s).replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
GRID.innerHTML = TOOLS.map(
  (t) => `
  <a class="card tool" href="${t.href}">
    <div class="tool-top">
      <span class="tool-icon" aria-hidden="true">${ICONS[t.icon] || ICONS.grid}</span>
      <span class="badge live-badge" data-i18n="badge.live">live</span>
    </div>
    <b>${esc(t.nameFallback)}</b>
    <span class="tool-desc">${esc(t.descFallback)}</span>
    <span class="tool-meta"><span class="tool-live" data-tool="${t.id}"></span></span>
    <span class="tag">${t.tags.map((x) => `<span>#${esc(x)}</span>`).join("")}</span>
  </a>`
).join("");

// i18n: init applies all data-i18n attributes; cards are rendered from JS so they are re-translated on change.
import { init as i18nInit, onChange, switcher, t } from "/base/i18n.js";

function translateCards() {
  const cards = GRID.querySelectorAll(".tool");
  TOOLS.forEach((tool, i) => {
    const card = cards[i];
    if (!card) return;
    card.querySelector("b").textContent = t(tool.nameKey, null, tool.nameFallback);
    card.querySelector(".tool-desc").textContent = t(tool.descKey, null, tool.descFallback);
  });
}
onChange(translateCards);

// theme toggle + language switcher come from the shared modules, exactly like the hub
await i18nInit();
translateCards();
document.getElementById("lang-sw").appendChild(switcher());
// sun in dark mode (click for light), moon in light mode, same icons as the hub
const SUN = `<circle cx="12" cy="12" r="5"/><line x1="12" y1="1" x2="12" y2="3"/><line x1="12" y1="21" x2="12" y2="23"/><line x1="4.22" y1="4.22" x2="5.64" y2="5.64"/><line x1="18.36" y1="18.36" x2="19.78" y2="19.78"/><line x1="1" y1="12" x2="3" y2="12"/><line x1="21" y1="12" x2="23" y2="12"/><line x1="4.22" y1="19.78" x2="5.64" y2="18.36"/><line x1="18.36" y1="5.64" x2="19.78" y2="4.22"/>`;
const MOON = `<path d="M21 12.79A9 9 0 1 1 11.21 3 7 7 0 0 0 21 12.79z"/>`;
const themeBtn = document.getElementById("theme-btn");
const themeIcon = document.getElementById("theme-icon");
function paintThemeIcon() { themeIcon.innerHTML = document.documentElement.dataset.theme === "dark" ? SUN : MOON; }
themeBtn.addEventListener("click", () => {
  const r = document.documentElement;
  r.dataset.theme = r.dataset.theme === "dark" ? "light" : "dark";
  try { localStorage.setItem("jun-theme", r.dataset.theme); } catch (_) {}
  paintThemeIcon();
});
paintThemeIcon();

// ---- live line per card: fetch this week's roster through the public read API (ADR-0012).
// The point of jun-base is that it has a server, so each card shows the server answering, in one line.
function monday(d) { const x = new Date(d); const day = (x.getDay() + 6) % 7; x.setDate(x.getDate() - day); x.setHours(0, 0, 0, 0); return x; }
// local-date ISO (not toISOString: that is UTC and would shift the date before 11:00 NZ time)
const iso = (d) => `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;

async function renderLive() {
  const el = document.querySelector('[data-tool="shift"]');
  const badge = document.getElementById("live-count");
  try {
    const m = monday(new Date());
    const [week, staff] = await Promise.all([
      fetch(`/base/api/shift/week?date=${iso(m)}`).then((r) => { if (!r.ok) throw new Error(r.status); return r.json(); }),
      fetch("/base/api/shift/staff").then((r) => { if (!r.ok) throw new Error(r.status); return r.json(); }),
    ]);
    const people = staff.filter((s) => s.active).length;
    if (el) el.textContent = t("landing.liveLine", { people, shifts: week.assignments.length, filled: week.filledSlots, required: week.requiredSlots },
      `${people} staff · ${week.filledSlots}/${week.requiredSlots} slots this week`);
    if (badge) badge.textContent = t("landing.liveCount", { tools: TOOLS.length }, `${TOOLS.length}/${TOOLS.length} live`);
  } catch (_) {
    if (el) el.textContent = ""; // no backend on this host → the landing still works as a tool list
    if (badge) badge.textContent = `${TOOLS.length}/${TOOLS.length} live`;
  }
}
renderLive();
