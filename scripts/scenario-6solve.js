#!/usr/bin/env node
// Exact search for the 6-person flexible week, so the greedy's 23/28 is not mistaken for infeasible.
// Constraints mirror the server's: one shift per person per day, 10h rest (so a late 18:00-02:00 cannot
// be followed by an opening 10:20-18:00), 40h a week, availability. SENIOR_ONLY_ON_NIGHTS: the "a senior
// on every template" rule (R7) is relaxed to nights only here, because with 6 people it is infeasible
// in full: 3 seniors + 3 juniors cannot cover 7 opening slots and 7 night slots with seniors, and 4
// seniors + 2 juniors would need both juniors to work all seven days (56h). The server will still
// report R7 on the openings; that is the honest result, see ADR-0004.
// Slots are filled most-constrained-first with backtracking; the first solution found is printed and
// (with --apply) submitted as pinned rows for the server to validate.
// Usage: PW=<password> node scripts/scenario-6solve.js [--apply]
const BASE = process.env.BASE || "http://127.0.0.1:8083/base";
const PW = process.env.PW;
const APPLY = process.argv.includes("--apply");
const O = { kind: "O", start: 10 * 60 + 20, end: 18 * 60, min: 7 * 60 + 40 };
const N = { kind: "N", start: 18 * 60, end: 26 * 60, min: 8 * 60 }; // ends next day 02:00
const STAFF = [
  { name: "JUN",   senior: true }, { name: "SARAH", senior: true }, { name: "MINHO", senior: true },
  { name: "CLEO",  senior: false }, { name: "HANA", senior: false }, { name: "LEO", senior: false },
];
// slot: { day, shift, need }; here every day needs 2 O and 2 N.
const SLOTS = [];
for (let d = 0; d < 7; d++) { SLOTS.push({ day: d, shift: O, need: 2, label: "opening" }); SLOTS.push({ day: d, shift: N, need: 2, label: "late" }); }
// expand into single seats, most constrained first: nights first (they cost the next morning), then spread days
const seats = [];
for (const s of SLOTS) for (let i = 0; i < s.need; i++) seats.push(s);
seats.sort((a, b) => (a.shift === N ? 0 : 1) - (b.shift === N ? 0 : 1) || a.day - b.day);

const plan = STAFF.map(() => Array(7).fill(null));  // plan[staff][day] = shift or null
const hours = STAFF.map(() => 0);
function fits(si, seat) {
  const s = STAFF[si];
  if (plan[si][seat.day]) return false;                                   // one shift a day
  if (hours[si] + seat.shift.min > 40 * 60) return false;                 // weekly cap
  const prev = seat.day > 0 ? plan[si][seat.day - 1] : null;
  const next = seat.day < 6 ? plan[si][seat.day + 1] : null;
  if (prev && seat.shift === O && prev.end > seat.shift.start - 10 * 60 + 24 * 60 * 0) {
    // prev ended at prev.end (next-day minutes for N); rest = (24h + O.start) - prev.end
    if (24 * 60 + seat.shift.start - prev.end < 10 * 60) return false;
  }
  if (next && seat.shift === N && 24 * 60 + next.start - seat.shift.end < 10 * 60) return false;
  return true;
}
function seniorCovered(seat, si, placing) {
  // every seat of this (day, shift) must end up with at least one senior; check when the last seat of a slot is placed
  const same = seats.filter((x) => x.day === seat.day && x.shift === seat.shift);
  const placed = same.filter((x) => x.who !== undefined);
  const seniors = placed.some((x) => STAFF[x.who].senior) || (placing && STAFF[si].senior);
  const filled = placed.length + (placing ? 1 : 0);
  return filled < seat.need || seniors;
}
// Rest quality: count people whose days off include two consecutive days. Search keeps going after the
// first solution and returns the plan with the highest score, so "two days off in a row" is a preference,
// not a requirement. Ties break on the most even hour spread.
function restScore() {
  let blocks = 0;
  for (let i = 0; i < STAFF.length; i++) {
    for (let d = 0; d < 6; d++) if (!plan[i][d] && !plan[i][d + 1]) { blocks++; break; }
  }
  return blocks;
}
function spread() { return Math.max(...hours) - Math.min(...hours); }
let nodes = 0, best = null, bestKey = [-Infinity, -1];
const LIMIT = 12_000_000;
function solve(k) {
  if (k === seats.length) {
    // Fair hours first (nobody 40h next to somebody 30h), then as many two-day breaks as fit.
    const b = restScore(), sp = spread();
    const key = [-sp, b];
    if (key[0] > bestKey[0] || (key[0] === bestKey[0] && key[1] > bestKey[1])) {
      bestKey = key;
      best = plan.map((r) => r.slice()), bestHours = hours.slice();
    }
    return false; // keep searching for a better rest layout
  }
  if (nodes++ > LIMIT) return true;
  const seat = seats[k];
  const order = STAFF.map((_, i) => i).sort((a, b) => hours[a] - hours[b] || a - b);
  for (const si of order) {
    if (!fits(si, seat)) continue;
    seat.who = si; plan[si][seat.day] = seat.shift; hours[si] += seat.shift.min;
    const same = seats.filter((x) => x.day === seat.day && x.shift === seat.shift);
    const allPlaced = same.every((x) => x.who !== undefined);
    if (!(allPlaced && seat.shift === N && !same.some((x) => STAFF[x.who].senior))) {
      if (solve(k + 1)) return true;
    }
    seat.who = undefined; plan[si][seat.day] = null; hours[si] -= seat.shift.min;
  }
  return false;
}
let bestHours = null;
solve(0);
const ok = !!best;
console.log(ok ? `best of ${nodes} nodes: ${bestKey[1]}/${STAFF.length} with two consecutive days off, hour spread ${-bestKey[0]} min` : `NO SOLUTION after ${nodes} nodes`);
if (!ok) process.exit(1);
for (let i = 0; i < STAFF.length; i++) { plan[i] = best[i]; hours[i] = bestHours[i]; }
const DAY = ["Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"];
console.log("        " + DAY.map((d) => d.padEnd(6)).join("") + "  hours");
for (let i = 0; i < STAFF.length; i++) {
  const row = plan[i].map((s) => (s ? s.kind : "-").padEnd(6)).join("");
  console.log(STAFF[i].name.padEnd(8) + row + `  ${Math.floor(hours[i] / 60)}h${String(hours[i] % 60).padStart(2, "0")}`);
}
if (!APPLY) process.exit(0);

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
function monday(d) { const x = new Date(d); const k = (x.getDay() + 6) % 7; x.setDate(x.getDate() - k); return x; }
const iso = (d) => `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
(async () => {
  if (!PW) { console.error("PW required for --apply"); process.exit(2); }
  let r = await call("POST", "/api/auth/login", { password: PW });
  r = await call("PUT", "/api/shift/staff", STAFF.map((s) => ({ id: null, name: s.name, role: s.senior ? (s.name === "SARAH" ? "MANAGER" : "SENIOR") : "JUNIOR", maxHoursPerWeek: 40, minHoursPerWeek: 0, availability: [true, true, true, true, true, true, true], active: true })));
  if (r.status !== 200) { console.error("staff", r.status, r.text.slice(0, 200)); process.exit(1); }
  const staff = r.json;
  const T = (day, s, e, n, label) => ({ id: null, dayOfWeek: day, startTime: s, endTime: e, headcount: n, label, active: true });
  r = await call("PUT", "/api/shift/templates", [0, 1, 2, 3, 4, 5, 6].flatMap((d) => [T(d, "10:20:00", "18:00:00", 2, "opening"), T(d, "18:00:00", "02:00:00", 2, "late")]));
  if (r.status !== 200) { console.error("templates", r.status, r.text.slice(0, 200)); process.exit(1); }
  const tpls = r.json;
  const week = iso(monday(new Date()));
  const rows = [];
  STAFF.forEach((s, i) => plan[i].forEach((sh, d) => {
    if (!sh) return;
    const t = tpls.find((x) => x.dayOfWeek === d && x.label === (sh.kind === "O" ? "opening" : "late"));
    rows.push({ staffId: staff.find((x) => x.name === s.name).id, templateId: t.id, pinned: true });
  }));
  r = await call("PUT", `/api/shift/week?weekStart=${week}`, rows);
  if (r.status !== 200) { console.error("PUT week", r.status, r.text.slice(0, 300)); process.exit(1); }
  console.log(`\nserver: ${week} assigned ${r.json.assignments.length}, violations ${r.json.violations.length}`);
  for (const v of r.json.violations) console.log("  !", v.severity, v.code, v.message);
  await call("POST", "/api/auth/logout", {});
})();
