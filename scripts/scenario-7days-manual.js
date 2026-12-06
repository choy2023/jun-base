#!/usr/bin/env node
// Hand-built roster for the 7-day scenario, submitted as pinned rows so the server validates it (R6/R7/hours).
// The greedy auto-fill cannot find this (a 02:00 close cannot precede a 10:20 open, and nobody works two
// shifts a day), so this proves the week is feasible with 7 people and gives JUN a real table to look at.
// Usage: PW=<password> node scripts/scenario-7days-manual.js
const BASE = process.env.BASE || "http://127.0.0.1:8083/base";
const PW = process.env.PW;
if (!PW) { console.error("PW=<password> required"); process.exit(2); }
let cookie = "", xsrf = "";
async function call(method, path, body) {
  const r = await fetch(BASE + path, { method, headers: { "Content-Type": "application/json", ...(cookie ? { Cookie: cookie } : {}), ...(xsrf ? { "X-XSRF-TOKEN": xsrf } : {}) }, body: body === undefined ? undefined : JSON.stringify(body) });
  for (const c of r.headers.getSetCookie ? r.headers.getSetCookie() : []) {
    const [kv] = c.split(";");
    cookie = cookie.includes(kv.split("=")[0] + "=") ? cookie.replace(new RegExp(`(^|; )${kv.split("=")[0]}=[^;]*`), `$1${kv}`) : (cookie ? cookie + "; " + kv : kv);
    if (kv.startsWith("XSRF-TOKEN=")) xsrf = decodeURIComponent(kv.split("=")[1]);
  }
  const text = await r.text(); let json; try { json = JSON.parse(text); } catch { json = undefined; }
  return { status: r.status, json, text };
}
const T = (day, s, e, n, label) => ({ id: null, dayOfWeek: day, startTime: s, endTime: e, headcount: n, label, active: true });
const TEMPLATES = [
  T(0, "10:20:00", "22:00:00", 2, "open"), T(1, "10:20:00", "22:00:00", 2, "open"),
  ...[2, 3, 4, 5, 6].flatMap((d) => [T(d, "10:20:00", "18:00:00", 2, "opening"), T(d, "18:00:00", "02:00:00", 2, "late")]),
];
// Two fixed crews. Opening crew works mornings every day (and the Mon/Tue full days); night crew works
// Wed-Sun late shifts only and is off Mon/Tue. Nobody crosses over, so the 10h rest rule never bites
// (a 02:00 finish is always followed by a day off or an 18:00 start) and a missing person is absorbed
// inside one crew.
// Two fixed crews, no crossover. Opening crew: mornings every day, plus one Mon/Tue full day each.
// Night crew: Wed-Sun late shifts only, off Mon/Tue (encoded in availability so auto-fill cannot break it).
// 14 opening slots need 4 people under the 40h cap (two full days + three openings is already 34h40);
// 10 night slots need 3 (one senior closes every night for R7, two juniors share the rest).
const STAFF = [
  { name: "SARAH", role: "MANAGER", avail: [1, 1, 1, 1, 1, 1, 1] },
  { name: "JUN",   role: "SENIOR",  avail: [1, 1, 1, 1, 1, 1, 1] },
  { name: "CLEO",  role: "JUNIOR",  avail: [1, 1, 1, 1, 1, 1, 1] },
  { name: "HANA",  role: "JUNIOR",  avail: [1, 1, 1, 1, 1, 1, 1] },
  { name: "MINHO", role: "SENIOR",  avail: [0, 0, 1, 1, 1, 1, 1] },
  { name: "LEO",   role: "JUNIOR",  avail: [0, 0, 1, 1, 1, 1, 1] },
  { name: "DANI",  role: "JUNIOR",  avail: [0, 0, 1, 1, 1, 1, 1] },
];
// Mon..Sun per person. F = 10:20-22:00, O = 10:20-18:00, N = 18:00-02:00, - = off.
// Invariants this respects: a night never precedes a morning (02:00 to 10:20 is 8h20, under the 10h floor);
// nobody works two shifts a day; every template has a senior (JUN/LEO/SARAH); everyone under 40h.
// Mon..Sun per person. F = 10:20-22:00, O = 10:20-18:00, N = 18:00-02:00, - = off.
// Mon..Sun per person. F = 10:20-22:00, O = 10:20-18:00, N = 18:00-02:00, - = off.
// Opening crew, 14 slots: one person takes both full days plus two openings, two take five openings each.
// Night crew, 10 slots: the one senior closes every night (40h exactly) because R7 wants a senior on
// each late template; that is the price of a 6-person roster. A 7th (senior) in the night crew would
// turn it into 3/3/2 and give MINHO a weekend off.
// Mon..Sun per person. F = 10:20-22:00, O = 10:20-18:00, N = 18:00-02:00, - = off.
// Opening crew (4): each takes one Mon/Tue full day; the two seniors add three openings each (so every
// day's opening has a senior), the two juniors add two each. 34h40 / 34h40 / 27h00 / 27h00.
// Night crew (3): MINHO closes every night (40h, the senior), LEO and DANI alternate for the second slot.
const PLAN = {
  SARAH: ["F", "-", "O", "O", "O", "-", "-"],   // 11h40 + 7h40 x3 = 34h40
  JUN:   ["-", "F", "O", "-", "-", "O", "O"],   // 11h40 + 7h40 x3 = 34h40
  CLEO:  ["-", "F", "-", "O", "-", "O", "-"],   // 11h40 + 7h40 x2 = 27h00
  HANA:  ["F", "-", "-", "-", "O", "-", "O"],   // 11h40 + 7h40 x2 = 27h00
  MINHO: ["-", "-", "N", "N", "N", "N", "N"],   // 8 x5            = 40h00
  LEO:   ["-", "-", "N", "-", "N", "-", "N"],   // 8 x3            = 24h00
  DANI:  ["-", "-", "-", "N", "-", "N", "-"],   // 8 x2            = 16h00
};

function monday(d) { const x = new Date(d); const k = (x.getDay() + 6) % 7; x.setDate(x.getDate() - k); return x; }
const iso = (d) => `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
const DAY = ["Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"];

(async () => {
  let r = await call("POST", "/api/auth/login", { password: PW });
  if (r.status !== 200) { console.error("login failed"); process.exit(1); }
  r = await call("PUT", "/api/shift/staff", STAFF.map((s) => ({ id: null, name: s.name, role: s.role, maxHoursPerWeek: 40, minHoursPerWeek: 0, availability: s.avail.map(Boolean), active: true })));
  if (r.status !== 200) { console.error("staff", r.status, r.text.slice(0, 300)); process.exit(1); }
  const staff = r.json;
  r = await call("PUT", "/api/shift/templates", TEMPLATES);
  if (r.status !== 200) { console.error("templates", r.status, r.text.slice(0, 300)); process.exit(1); }
  const tpls = r.json;

  // sanity: every day/slot must have exactly headcount people in PLAN
  const cover = {}; for (const d of [0, 1, 2, 3, 4, 5, 6]) for (const k of ["F", "O", "N"]) cover[`${d}${k}`] = 0;
  for (const [name, days] of Object.entries(PLAN)) days.forEach((c, d) => { if (c !== "-") cover[`${d}${c}`]++; });
  const need = {}; for (const t of tpls) need[`${t.dayOfWeek}${t.label === "open" ? "F" : t.label === "opening" ? "O" : "N"}`] = t.headcount;
  const mism = Object.keys(need).filter((k) => cover[k] !== need[k]);
  console.log("coverage check:", mism.length ? mism.map((k) => `${DAY[k[0]]} ${k[1]}: have ${cover[k]} need ${need[k]}`) : "exact");

  const week = iso(monday(new Date()));
  const rows = [];
  for (const [name, days] of Object.entries(PLAN)) {
    const s = staff.find((x) => x.name === name);
    days.forEach((c, d) => {
      if (c === "-") return;
      const t = tpls.find((x) => x.dayOfWeek === d && (c === "F" ? x.label === "open" : c === "O" ? x.label === "opening" : x.label === "late"));
      rows.push({ staffId: s.id, templateId: t.id, pinned: true });
    });
  }
  r = await call("PUT", `/api/shift/week?weekStart=${week}`, rows);
  if (r.status !== 200) { console.error("PUT week", r.status, r.text.slice(0, 400)); process.exit(1); }
  const w = r.json;
  console.log(`\n${week}: assigned ${w.assignments.length}, violations ${w.violations.length}`);
  for (const v of w.violations) console.log("  !", v.severity, v.code, v.message);
  console.log("\n        " + DAY.map((d) => d.padEnd(6)).join("") + "  hours");
  for (const name of Object.keys(PLAN)) {
    const s = staff.find((x) => x.name === name);
    const mine = w.assignments.filter((a) => a.staffId === s.id);
    const row = DAY.map((_, d) => { const a = mine.find((x) => x.dayOfWeek === d); return a ? (a.label === "open" ? "FULL" : a.label === "opening" ? "OPEN" : "LATE") : "-"; });
    const min = mine.reduce((n, a) => n + a.minutes, 0);
    console.log(name.padEnd(8) + row.map((c) => c.padEnd(6)).join("") + `  ${Math.floor(min / 60)}h${String(min % 60).padStart(2, "0")}`);
  }
  await call("POST", "/api/auth/logout", {});
})();
