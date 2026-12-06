// jun-base tool registry — the landing page renders from this list, so adding a tool is one entry.
// Mirrors jun-hub's tools.registry.js, but each tool here is server-backed (its own URL under /base/).
export const TOOLS = [
  {
    id: "shift",
    href: "/base/shift/",
    icon: "🗓️",
    nameKey: "tool.shift.name",
    descKey: "tool.shift.desc",
    nameFallback: "Shift Planner",
    descFallback: "Weekly roster builder: staff availability, recurring templates, constraint-based auto-fill (fairness, max hours, minimum rest), ICS export.",
    tags: ["Spring Boot", "PostgreSQL"],
  },
];

const GRID = document.getElementById("tool-grid");
GRID.innerHTML = TOOLS.map(
  (t) => `
  <a class="card tool" href="${t.href}">
    <div class="tool-top"><span class="tool-icon" aria-hidden="true">${t.icon}</span>
      <span class="tag mono">${t.tags.map((x) => `<span>${x}</span>`).join("")}</span></div>
    <b>${t.nameFallback}</b>
    <span class="tool-desc">${t.descFallback}</span>
    <span class="tool-open">Open →</span>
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
    card.querySelector(".tool-open").textContent = t("landing.open", null, "Open →");
  });
}
onChange(translateCards);

// theme toggle + language switcher come from the shared modules, exactly like the hub
await i18nInit();
translateCards();
document.getElementById("lang-sw").appendChild(switcher());
const themeBtn = document.getElementById("theme-btn");
themeBtn.addEventListener("click", () => {
  const r = document.documentElement;
  r.dataset.theme = r.dataset.theme === "dark" ? "light" : "dark";
  try { localStorage.setItem("jun-theme", r.dataset.theme); } catch (_) {}
});

// ---- live preview: fetch this week's roster through the public read API (ADR-0012).
const DAY = ["Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"];
function monday(d) { const x = new Date(d); const day = (x.getDay() + 6) % 7; x.setDate(x.getDate() - day); x.setHours(0, 0, 0, 0); return x; }
// local-date ISO (not toISOString: that is UTC and would shift the date before 11:00 NZ time)
const iso = (d) => `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;

async function renderLive() {
  const card = document.getElementById("live-card");
  try {
    const m = monday(new Date());
    const [week, staff] = await Promise.all([
      fetch(`/base/api/shift/week?date=${iso(m)}`).then((r) => { if (!r.ok) throw new Error(r.status); return r.json(); }),
      fetch("/base/api/shift/staff").then((r) => { if (!r.ok) throw new Error(r.status); return r.json(); }),
    ]);
    const byStaff = new Map(staff.map((s) => [s.id, s]));
    const people = staff.filter((s) => s.active);
    const days = week.dayNotes || [];
    const closed = new Set(days.filter((n) => n.kind === "CLOSED").map((n) => n.day));
    document.getElementById("live-summary").textContent =
      `${people.length} staff · ${week.assignments.length} shifts · ${week.filledSlots}/${week.requiredSlots} slots filled` +
      (closed.size ? ` · ${closed.size} closed day${closed.size > 1 ? "s" : ""}` : "");
    const grid = document.getElementById("live-grid");
    grid.innerHTML = people
      .map((s) => {
        const cells = DAY.map((_, dow) => {
          const date = iso(new Date(m.getTime() + dow * 864e5));
          if (closed.has(date)) return `<span class="lv closed" title="closed">✕</span>`;
          const a = week.assignments.find((x) => x.staffId === s.id && x.dayOfWeek === dow);
          return a ? `<span class="lv shift${a.pinned ? " pin" : ""}" title="${a.label || ""} ${a.startTime.slice(0, 5)}–${a.endTime.slice(0, 5)}">${a.startTime.slice(0, 5)}</span>` : `<span class="lv"></span>`;
        }).join("");
        return `<div class="lv-row"><b>${s.name}</b><div class="lv-cells">${cells}</div></div>`;
      })
      .join("") +
      `<div class="lv-row lv-days"><b></b><div class="lv-cells">${DAY.map((d, i) => `<span class="lv">${d}<small>${String(new Date(m.getTime() + i * 864e5).getDate()).padStart(2, "0")}</small></span>`).join("")}</div></div>`;
    card.hidden = false;
  } catch (_) {
    card.hidden = true; // no backend on this host → the landing still works as a tool list
  }
}
renderLive();
