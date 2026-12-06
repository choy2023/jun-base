#!/usr/bin/env node
// JUN's real-shop scenario (2026-12-06): Mon/Tue two people open-to-close, Wed-Sun two shifts a day.
//   Mon, Tue        10:20-22:00  x2   (no shift change)
//   Wed, Thu, Fri, Sat, Sun
//     opening       10:20-18:00  x2
//     close (late)  18:00-02:00  x2
// Usage: PW=<password> node scripts/scenario-7days.js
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
  T(0, "10:20:00", "22:00:00", 2, "open"),      // Mon: one long shift, 2 people
  T(1, "10:20:00", "22:00:00", 2, "open"),      // Tue
  T(2, "10:20:00", "18:00:00", 2, "opening"), T(2, "18:00:00", "02:00:00", 2, "late"),   // Wed
  T(3, "10:20:00", "18:00:00", 2, "opening"), T(3, "18:00:00", "02:00:00", 2, "late"),   // Thu
  T(4, "10:20:00", "18:00:00", 2, "opening"), T(4, "18:00:00", "02:00:00", 2, "late"),   // Fri
  T(5, "10:20:00", "18:00:00", 2, "opening"), T(5, "18:00:00", "02:00:00", 2, "late"),   // Sat
  T(6, "10:20:00", "18:00:00", 2, "opening"), T(6, "18:00:00", "02:00:00", 2, "late"),   // Sun
];
// availability is Mon..Sun booleans
// 7 people. The week needs 24 slots / 203h, so 6 is the arithmetic floor; the no-two-shifts-in-a-day
// rule plus 10h minimum rest (a 02:00 close cannot be followed by a 10:20 open) makes it 7 in practice.
// Same two crews as scenario-7days-manual.js. Night crew is off Mon/Tue by availability.
const STAFF = [
  { name: "SARAH", role: "MANAGER", max: 40, avail: [1, 1, 1, 1, 1, 1, 1] },
  { name: "JUN",   role: "SENIOR",  max: 40, avail: [1, 1, 1, 1, 1, 1, 1] },
  { name: "CLEO",  role: "JUNIOR",  max: 40, avail: [1, 1, 1, 1, 1, 1, 1] },
  { name: "HANA",  role: "JUNIOR",  max: 40, avail: [1, 1, 1, 1, 1, 1, 1] },
  { name: "MINHO", role: "SENIOR",  max: 40, avail: [0, 0, 1, 1, 1, 1, 1] },
  { name: "LEO",   role: "JUNIOR",  max: 40, avail: [0, 0, 1, 1, 1, 1, 1] },
  { name: "DANI",  role: "JUNIOR",  max: 40, avail: [0, 0, 1, 1, 1, 1, 1] },
];
function monday(d) { const x = new Date(d); const k = (x.getDay() + 6) % 7; x.setDate(x.getDate() - k); return x; }
const iso = (d) => `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
const hhmm = (m) => `${Math.floor(m / 60)}h${String(m % 60).padStart(2, "0")}`;
const DAY = ["Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"];

(async () => {
  let r = await call("POST", "/api/auth/login", { password: PW });
  if (r.status !== 200) { console.error("login failed", r.status); process.exit(1); }
  r = await call("PUT", "/api/shift/staff", STAFF.map((s) => ({ id: null, name: s.name, role: s.role, maxHoursPerWeek: s.max, minHoursPerWeek: 0, availability: s.avail.map(Boolean), active: true })));
  if (r.status !== 200) { console.error("staff", r.status, r.text.slice(0, 200)); process.exit(1); }
  r = await call("PUT", "/api/shift/templates", TEMPLATES);
  if (r.status !== 200) { console.error("templates", r.status, r.text.slice(0, 200)); process.exit(1); }
  const staff = r.json;
  const thisMonday = monday(new Date());
  for (const off of [0, 1, 2]) {
    const wk = iso(new Date(thisMonday.getTime() + off * 7 * 864e5));
    r = await call("POST", `/api/shift/auto?weekStart=${wk}&seed=11`);
    if (r.status !== 200) { console.error("auto", wk, r.status, r.text.slice(0, 200)); continue; }
    const v = await call("GET", `/api/shift/week?date=${wk}`);
    const w = v.json;
    console.log(`\n=== ${wk} ===  assigned ${w.assignments.length}, violations ${w.violations.length}`);
    // grid: rows staff, cols days
    const by = {};
    for (const a of w.assignments) (by[a.staffId] ||= {})[a.dayOfWeek] = (by[a.staffId][a.dayOfWeek] || []).concat(a.templateId);
    const tplById = Object.fromEntries((await (await call("GET", "/api/shift/templates")).json).map((t) => [t.id, t]));
    const mins = {};
    for (const a of w.assignments) { const t = tplById[a.templateId]; const s = new Date(`2000-01-01T${t.startTime}`), e = new Date(`2000-01-01T${t.endTime}`); let m = (e - s) / 60000; if (m <= 0) m += 1440; mins[a.staffId] = (mins[a.staffId] || 0) + m; }
    console.log("        " + DAY.map((d) => d.padEnd(13)).join(""));
    for (const s of w.staff || STAFF.map((x, i) => ({ id: Object.keys(by)[i], name: x.name }))) {
      const row = by[s.id] || {};
      console.log(s.name.padEnd(8) + DAY.map((d, i) => (row[i] ? row[i].map((tid) => { const t = tplById[tid]; return (t.label === "late" ? "N" : "O") + t.startTime.slice(0, 5); }).join("+") : "-").padEnd(13)).join("") + "  " + hhmm(mins[s.id] || 0));
    }
    for (const v2 of w.violations) console.log("  !", v2.severity, v2.code, DAY[v2.detail.day], v2.detail.label, v2.detail.startTime + "-" + v2.detail.endTime, "need", v2.detail.need, "have", v2.detail.have);
  }
  await call("POST", "/api/auth/logout", {});
})();
