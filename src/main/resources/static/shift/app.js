// jun-base · shift-planner, vanilla DOM, no framework, no build step.
// Layout: a thin API client with CSRF, a tiny store, and three renderers (staff list, templates, week grid).
import { t, init as i18nInit, onChange, switcher, getLang } from "/base/i18n.js";

const $ = (sel, root = document) => root.querySelector(sel);
const $$ = (sel, root = document) => [...root.querySelectorAll(sel)];
const DAY = ["Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"];
// localised weekday names for violation lines (the English DAY above is used for staff toggles' keys)
function dayNames() { return getLang() === "ko" ? ["월","화","수","목","금","토","일"] : getLang() === "ja" ? ["月","火","水","木","金","土","日"] : DAY; }
function gapText(mins) { if (mins < 0) return t("viol.overlap", null, "overlapping shifts"); return `${Math.floor(mins / 60)}h${String(mins % 60).padStart(2, "0")}m`; }
const DAY_KEY = ["mon", "tue", "wed", "thu", "fri", "sat", "sun"];

// ------------------------------------------------------------------ state
const S = {
  staff: [], templates: [], week: null, weekDate: monday(new Date()), canEdit: false,
  view: "week", monthDate: new Date(), month: null, demoLogin: false, demo: false,
  dragStaffId: null, seed: 1,
};
function monday(d) {
  const x = new Date(d); const dow = (x.getDay() + 6) % 7; // JS Sunday=0 → Monday=0
  x.setDate(x.getDate() - dow); x.setHours(0, 0, 0, 0); return x;
}
function iso(d) { return d.toISOString().slice(0, 10); }
function fmtWeek(d) {
  const end = new Date(d); end.setDate(end.getDate() + 6);
  const opt = { month: "short", day: "numeric" };
  return `${d.toLocaleDateString(getLang() === "en" ? "en-NZ" : getLang(), opt)}-${end.toLocaleDateString(getLang() === "en" ? "en-NZ" : getLang(), opt)}`;
}

// ------------------------------------------------------------------ api
function xsrf() {
  const m = document.cookie.match(/(?:^|;\s*)XSRF-TOKEN=([^;]+)/);
  return m ? decodeURIComponent(m[1]) : "";
}
async function api(method, path, body) {
  const r = await fetch(`/base${path}`, {
    method,
    credentials: "same-origin",
    headers: { "Content-Type": "application/json", "X-XSRF-TOKEN": xsrf() },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  if (r.status === 401 && !path.startsWith("/api/auth")) { showLogin(); throw new Error("unauthenticated"); }
  if (!r.ok) {
    // Prefer the server's own words: ApiExceptionHandler answers {error:"validation", errors:[{field,message}]}.
    let msg = r.statusText;
    try {
      const j = await r.json();
      msg = j.message || (Array.isArray(j.errors) && j.errors.length ? j.errors.map((e) => e.message).join(" · ") : "") || msg;
    } catch (_) {}
    throw new Error(msg);
  }
  return r.json();
}
const API = {
  me: () => api("GET", "/api/auth/me"),
  demoLogin: () => api("POST", "/api/auth/demo", {}),
  login: (password) => api("POST", "/api/auth/login", { password }),
  logout: () => api("POST", "/api/auth/logout", {}),
  staff: () => api("GET", "/api/shift/staff"),
  templates: () => api("GET", "/api/shift/templates"),
  week: (date) => api("GET", `/api/shift/week?date=${iso(date)}`),
  putWeek: (date, rows) => api("PUT", `/api/shift/week?weekStart=${iso(date)}`, rows),
  auto: (date, seed) => api("POST", `/api/shift/auto?weekStart=${iso(date)}&seed=${seed}`),
  putDayNote: (day, kind, note) => api("PUT", "/api/shift/day-notes", { day, kind, note: note || "" }),
  deleteDayNote: (day) => api("DELETE", `/api/shift/day-notes?day=${day}`),
  month: (ym) => api("GET", `/api/shift/month?month=${ym}`),
};

// ------------------------------------------------------------------ helpers
function toast(msg, ok = true) {
  const el = $("#toast"); el.textContent = msg; el.className = `toast ${ok ? "ok" : "err"}`; el.hidden = false;
  clearTimeout(toast._t); toast._t = setTimeout(() => { el.hidden = true; }, 2600);
}
// "22:00-02:00" for a day shift; "22:00-02:00+1" when it crosses midnight (ADR-0009: end <= start → next day).
/** Chip-only variant: drop ":00" on whole hours so a labelled chip ("오프닝 10:20-17") still fits a cell. */
function tRangeShort(x) {
  const a = x.startTime.slice(0, 5).replace(":00", ""), b = x.endTime.slice(0, 5).replace(":00", "");
  const tip = t("time.nextDay", null, "ends next day");
  return x.endTime > x.startTime ? `${a}-${b}` : `${a}-${b}<sup class="next-day" title="${tip}">+1</sup>`;
}
function tRange(x) {
  const a = x.startTime.slice(0, 5), b = x.endTime.slice(0, 5);
  if (x.endTime > x.startTime) return `${a}-${b}`;
  const tip = t("time.nextDay", null, "ends next day");
  return `${a}-${b}<sup class="next-day" title="${tip}">+1</sup>`;
}
function tRangePlain(x) {
  const a = x.startTime.slice(0, 5), b = x.endTime.slice(0, 5);
  return x.endTime <= x.startTime ? `${a}-${b} (+1)` : `${a}-${b}`;
}
function addDays(d, n) { const x = new Date(d); x.setDate(x.getDate() + n); return x; }
function fmtDayNum(isoDate) { const d = new Date(isoDate + "T00:00"); return `${d.getMonth() + 1}/${d.getDate()}`; }
// Label presets (ADR-0015). Stored as the English key, never the translated word, so the DB stays
// language-neutral and a KO/JA reader sees their own word for the same row. Anything else is a
// free-text label and gets the neutral colour.
const LABEL_PRESETS = ["opening", "middle", "close", "late", "open", "weekend"];
function labelText(key) { return key ? t(`label.${key}`, null, key) : ""; }
function labelClass(key) { return LABEL_PRESETS.includes(key) ? `lb-${key}` : ""; }
function ym(d) { return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}`; }
function fmtDateShort(isoDate) { const d = new Date(isoDate + "T00:00"); return `${d.getMonth() + 1}/${d.getDate()}`; }
function hhmm(mins) { return `${Math.floor(mins / 60)}h${mins % 60 ? ` ${mins % 60}m` : ""}`; }
function esc(s) { return String(s).replace(/[&<>"]/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;" }[c])); }

// ------------------------------------------------------------------ boot
async function boot() {
  await i18nInit();
  $("#lang-sw").appendChild(switcher());
  $("#theme-btn").addEventListener("click", () => {
    const r = document.documentElement; const next = r.dataset.theme === "dark" ? "light" : "dark";
    r.dataset.theme = next; try { localStorage.setItem("jun-theme", next); } catch (_) {}
  });
  wire();
  // Read is public (ADR-0012): the roster is always shown. Without a session the app runs read-only and a
  // banner offers sign-in; writes stay manager-only on the server, so hiding controls is UX, not security.
  try {
    const me = await API.me();
    S.canEdit = !!me.authenticated;
    S.demoLogin = !!me.demoLogin;
    S.demo = !!me.demo;
  } catch (e) { S.canEdit = false; }
  await enterApp();
}

async function enterApp() {
  $("#view-app").hidden = false;
  $("#week-date").value = iso(S.weekDate);
  await Promise.all([loadStaff(), loadTemplates(), loadWeek()]);
  renderAll();
  applyMode();
}

/** Toggle every editing control based on S.canEdit. Called on boot and after login/logout. */
function applyMode() {
  document.body.classList.toggle("readonly", !S.canEdit);
  const bar = $("#readonly-bar");
  bar.hidden = S.canEdit;
  $("#btn-demo").hidden = !S.demoLogin;
  $("#login-status").textContent = "";
}

// ------------------------------------------------------------------ wire events
function wire() {
  $("#btn-logout").addEventListener("click", async () => { try { await API.logout(); S.canEdit = false; applyMode(); renderAll(); toast(t("login.loggedOut", null, "Signed out, read-only.")); } catch (e) { toast(e.message, false); } });
  $("#btn-demo").addEventListener("click", async () => {
    $("#login-status").textContent = "";
    try {
      const r = await API.demoLogin();
      S.canEdit = true; S.demo = !!r.demo; applyMode(); renderAll();
      toast(t("login.demoIn", null, "Signed in to the demo. Edit anything, it resets."));
    } catch (e) { $("#login-status").textContent = e.message || String(e); }
  });
  $("#login-form").addEventListener("submit", async (e) => {
    e.preventDefault();
    try {
      await API.login($("#pw").value);
      $("#pw").value = ""; $("#login-status").textContent = "";
      S.canEdit = true; S.demo = false; applyMode(); renderAll();
    } catch (err) {
      $("#login-status").innerHTML = `<span class="err">${esc(t("login.bad", null, "Wrong password."))}</span>`;
    }
  });

  // staff
  $("#staff-form").addEventListener("submit", async (e) => {
    e.preventDefault();
    const name = $("#staff-name").value.trim(); if (!name) return;
    const days = $$("#staff-days input").map((i) => i.checked);
    // role is a closed set (ADR-0010), a <select>, never free text. Default TRIAL: a forgotten dropdown
    // must not silently make a new hire into a senior.
    const s = { name, maxHoursPerWeek: +$("#staff-max").value || 40, minHoursPerWeek: +$("#staff-min").value || 0, availability: days, active: true, role: $("#staff-role").value || "TRIAL" };
    try {
      S.staff = await api("PUT", "/api/shift/staff", [...S.staff.map(toStaffIn), s]);
      $("#staff-form").reset(); renderStaffDays(); renderStaff(); toast(t("staff.added", { name }, `Added ${name}.`));
      loadWeek(); // availability changed → re-validate
    } catch (err) { toast(err.message, false); }
  });
  $("#staff-list").addEventListener("change", async (e) => {
    const sel = e.target.closest("select[data-act=role]"); if (!sel) return;
    const s = S.staff.find((x) => x.id === +sel.dataset.id); if (!s) return;
    const prev = s.role; s.role = sel.value;
    try {
      S.staff = await api("PUT", "/api/shift/staff", S.staff.map(toStaffIn));
      renderStaff(); loadWeek(); // role feeds R7 → re-validate
      toast(t("staff.roleChanged", { name: s.name, role: t("role." + s.role, null, s.role) }, `${s.name} → ${s.role}`));
    } catch (err) { s.role = prev; sel.value = prev; toast(err.message, false); }
  });
  $("#staff-list").addEventListener("click", async (e) => {
    const chip = e.target.closest("button[data-act=type]");
    if (chip) {
      if (!S.canEdit) return;
      const id = +chip.closest("[data-id]").dataset.id;
      const s = S.staff.find((x) => x.id === id); if (!s) return;
      const prev = s.shiftTypes || [];
      const set = new Set(prev);
      set.has(chip.dataset.label) ? set.delete(chip.dataset.label) : set.add(chip.dataset.label);
      s.shiftTypes = [...set];
      try {
        S.staff = await api("PUT", "/api/shift/staff", S.staff.map(toStaffIn));
        renderStaff(); loadWeek(); // the scheduler now has fewer or more people per slot → re-validate
        toast(t("staff.typesChanged", { name: s.name }, `${s.name}: shift types updated`));
      } catch (err) { s.shiftTypes = prev; renderStaff(); toast(err.message, false); }
      return;
    }
    const btn = e.target.closest("button[data-act]"); if (!btn) return;
    const id = +btn.closest("[data-id]").dataset.id;
    const act = btn.dataset.act;
    if (act === "toggle") {
      const s = S.staff.find((x) => x.id === id); s.active = !s.active;
      S.staff = await api("PUT", "/api/shift/staff", S.staff.map(toStaffIn)); renderStaff();
    } else if (act === "del") {
      if (!confirm(t("staff.delConfirm", null, "Remove this person? Their assignments are deleted too."))) return;
      S.staff = await api("PUT", "/api/shift/staff", S.staff.filter((x) => x.id !== id).map(toStaffIn)); renderStaff(); loadWeek();
    }
  });

  // templates
  $("#tpl-form").addEventListener("submit", async (e) => {
    e.preventDefault();
    // Validate here instead of relying on the browser's silent "required/min" blocking, the user deserves a reason.
    const start = $("#tpl-start").value, end = $("#tpl-end").value;
    const head = +$("#tpl-head").value;
    if (!start || !end) { toast(t("tpl.err.needTime", null, "Start and end time are required."), false); return; }
    // Overnight is allowed (ADR-0009): end <= start means it finishes the next day. The live preview
    // under the inputs says so, so a 24h shift from equal times is never a surprise.
    if (!Number.isInteger(head) || head < 1 || head > 20) { toast(t("tpl.err.head", null, "People must be 1-20."), false); return; }
    const tpl = { dayOfWeek: +$("#tpl-day").value, startTime: start + ":00", endTime: end + ":00",
      headcount: head, label: readLabelInput(), active: true };
    try {
      S.templates = await api("PUT", "/api/shift/templates", [...S.templates.map(toTplIn), tpl]);
      setLabelInput(""); renderTemplates(); toast(t("tpl.added", null, "Template added.")); loadWeek();
    } catch (err) { toast(err.message, false); }
  });
  // live length preview under the time inputs: "8h" or "4h · ends next day" (ADR-0009)
  function updateTplPreview() {
    const a = $("#tpl-start").value, b = $("#tpl-end").value;
    const el = $("#tpl-preview");
    if (!a || !b) { el.textContent = ""; el.classList.remove("overnight"); return; }
    let m = (Number(b.slice(0, 2)) * 60 + Number(b.slice(3))) - (Number(a.slice(0, 2)) * 60 + Number(a.slice(3)));
    const overnight = m <= 0;
    if (overnight) m += 24 * 60;
    el.textContent = hhmm(m) + (overnight ? " · " + t("time.nextDay", null, "ends next day") : "");
    el.classList.toggle("overnight", overnight);
  }
  ["#tpl-start", "#tpl-end"].forEach((sel) => $(sel).addEventListener("input", updateTplPreview));
  updateTplPreview();
  $("#tpl-list").addEventListener("click", async (e) => {
    const btn = e.target.closest("button[data-act]"); if (!btn) return;
    const id = +btn.closest("[data-id]").dataset.id;
    if (btn.dataset.act === "del") {
      S.templates = await api("PUT", "/api/shift/templates", S.templates.filter((x) => x.id !== id).map(toTplIn));
      renderTemplates(); loadWeek();
    } else if (btn.dataset.act === "head") {
      const tpl = S.templates.find((x) => x.id === id); tpl.headcount = Math.max(1, tpl.headcount + (+btn.dataset.d));
      S.templates = await api("PUT", "/api/shift/templates", S.templates.map(toTplIn)); renderTemplates(); loadWeek();
    }
  });

  // week
  $("#week-today").addEventListener("click", () => {
    S.weekDate = monday(new Date()); S.monthDate = new Date();
    if (S.view === "month") { $("#month-date").value = ym(S.monthDate); loadMonth(); } else { loadWeek(); }
  });
  $("#week-date").addEventListener("change", () => { const v = $("#week-date").value; if (v) { S.weekDate = monday(new Date(v + "T00:00")); loadWeek(); } });
  $("#month-date").addEventListener("change", () => { const v = $("#month-date").value; if (v) { S.monthDate = new Date(v + "-01T00:00"); loadMonth(); } });
  $("#week-prev").addEventListener("click", () => step(-1));
  $("#week-next").addEventListener("click", () => step(1));
  $("#view-week").addEventListener("click", () => setView("week"));
  buildLabelSelect();
  $("#view-month").addEventListener("click", () => setView("month"));
  $("#btn-auto").addEventListener("click", async () => { try { const r = await API.auto(S.weekDate, S.seed++); S.week = r.week; renderWeek(); toast(t("week.autoDone", { a: r.assigned, u: r.unfilled }, `Placed ${r.assigned}, ${r.unfilled} unfilled.`)); } catch (e) { toast(e.message, false); } });
  $("#btn-reroll").addEventListener("click", async () => { try { const r = await API.auto(S.weekDate, (S.seed = Math.floor(Math.random() * 1e9))); S.week = r.week; renderWeek(); toast(t("week.rerolled", null, "Re-rolled.")); } catch (e) { toast(e.message, false); } });
  $("#btn-clear").addEventListener("click", async () => {
    if (!confirm(t("week.clearConfirm", null, "Remove every assignment this week?"))) return;
    S.week = await API.putWeek(S.weekDate, []); renderWeek();
  });
  $("#btn-ics").addEventListener("click", () => { window.location.href = `/base/api/shift/ics?weekStart=${iso(S.weekDate)}`; });

  // ---- day notes (ADR-0011): click a date in the header → dialog; CLOSED removes that day's shifts
  let dayDialogDate = null;
  $("#week-grid").addEventListener("click", (e) => {
    const h = e.target.closest(".wg-day[data-date]"); if (!h || !S.canEdit) return;
    dayDialogDate = h.dataset.date;
    const n = (S.week.dayNotes || []).find((x) => x.day === dayDialogDate);
    const dowIdx = (new Date(dayDialogDate + "T00:00").getDay() + 6) % 7; // Mon = 0
    $("#day-title").textContent = `${dayNames()[dowIdx]} ${fmtDayNum(dayDialogDate)}`;
    const kind = n ? n.kind : "OPEN";
    document.querySelector(`input[name=day-kind][value=${kind}]`).checked = true;
    $("#day-note-text").value = n ? n.note : "";
    $("#day-dialog").showModal();
  });
  $("#day-cancel").addEventListener("click", () => $("#day-dialog").close());
  $("#day-form").addEventListener("submit", async (e) => {
    e.preventDefault();
    const kind = document.querySelector("input[name=day-kind]:checked").value;
    const note = $("#day-note-text").value.trim();
    const date = dayDialogDate;
    $("#day-dialog").close();
    if (kind === "CLOSED") {
      const thatDay = (S.week.assignments || []).filter((a) => iso(addDays(S.weekDate, a.dayOfWeek)) === date).length;
      if (thatDay > 0 && !confirm(t("day.confirmClose", { n: thatDay }, `Close ${date}? ${thatDay} shift(s) on that day will be removed.`))) return;
    }
    try {
      if (kind === "OPEN") {
        await API.deleteDayNote(date);
        toast(t("day.reopened", null, "Back to normal templates."));
      } else {
        const r = await API.putDayNote(date, kind, note);
        if (r.removedAssignments > 0) toast(t("day.closedRemoved", { n: r.removedAssignments }, `Closed. Removed ${r.removedAssignments} shift(s).`), false);
        else toast(t("day.saved", null, "Saved."));
      }
      S.week = await API.week(S.weekDate); renderWeek();
    } catch (err) { toast(err.message, false); }
  });

  // grid interactions
  $("#week-grid").addEventListener("click", async (e) => {
    const cell = e.target.closest("[data-dow][data-sid]"); if (!cell) return;
    const rm = e.target.closest("[data-rm]");
    if (rm) {
      const id = +rm.dataset.rm; S.week = await API.putWeek(S.weekDate, S.week.assignments.filter((a) => a.id !== id).map(toAsgIn)); renderWeek(); return;
    }
    const btn = e.target.closest("[data-add]"); if (!btn) return;
    const tpl = pickTemplate(+btn.dataset.add);
    if (!tpl) return;
    const rows = [...S.week.assignments.map(toAsgIn), { staffId: +cell.dataset.sid, templateId: tpl.id, pinned: true }];
    S.week = await API.putWeek(S.weekDate, rows); renderWeek();
  });
  // drag & drop: staff chip → cell
  $("#week-grid").addEventListener("dragover", (e) => { const c = e.target.closest("[data-dow][data-sid]"); if (c) { e.preventDefault(); c.classList.add("over"); } });
  $("#week-grid").addEventListener("dragleave", (e) => { const c = e.target.closest("[data-dow]"); if (c) c.classList.remove("over"); });
  $("#week-grid").addEventListener("drop", async (e) => {
    const c = e.target.closest("[data-dow][data-sid]"); if (!c) return; e.preventDefault(); c.classList.remove("over");
    const sid = +S.dragStaffId; if (!sid) return;
    const tpl = pickTemplate(+c.dataset.dow); if (!tpl) { toast(t("week.noTemplate", null, "No shift template on that day."), false); return; }
    const rows = [...S.week.assignments.filter((a) => a.staffId !== sid || a.dayOfWeek !== +c.dataset.dow).map(toAsgIn),
      { staffId: sid, templateId: tpl.id, pinned: true }];
    S.week = await API.putWeek(S.weekDate, rows); renderWeek();
  });
  $("#week-grid").addEventListener("dragstart", (e) => { const s = e.target.closest("[data-dragstaff]"); if (s) { S.dragStaffId = s.dataset.dragstaff; e.dataTransfer.effectAllowed = "copy"; } });
}
function step(d) {
  if (S.view === "month") {
    const m = new Date(S.monthDate); m.setMonth(m.getMonth() + d); m.setDate(1); S.monthDate = m;
    $("#month-date").value = ym(S.monthDate); loadMonth();
  } else { shiftWeek(d); }
}
function setView(v) {
  if (S.view === v) return; S.view = v;
  const month = v === "month";
  $("#view-week").classList.toggle("active", !month); $("#view-month").classList.toggle("active", month);
  document.body.classList.toggle("month-mode", month);
  $("#week-date").hidden = month; $("#month-date").hidden = !month;
  document.querySelector(".week-only").style.display = month ? "none" : "";
  ["week-summary", "week-notes", "week-grid", "week-violations"].forEach((id) => { $("#" + id).style.display = month ? "none" : ""; });
  $("#month-wrap").hidden = !month;
  if (month) { $("#month-date").value = ym(S.monthDate); loadMonth(); }
}
async function loadMonth() {
  try { S.month = await API.month(ym(S.monthDate)); renderMonth(); } catch (e) { toast(e.message, false); }
}

function renderMonth() {
  const m = S.month; if (!m) return;
  $("#week-title").textContent = t("month.title", { y: m.month.slice(0, 4), m: +m.month.slice(5, 7) }, `${m.month.slice(0, 4)}-${m.month.slice(5, 7)}`);
  const note = {}; for (const n of m.dayNotes) note[n.day] = n;
  const byDate = {}; for (const a of m.assignments) (byDate[a.date] ||= []).push(a);
  const grid = $("#month-grid");
  const first = new Date(m.weeks[0] + "T00:00");
  const mo = +m.month.slice(5, 7);
  const cells = [];
  for (let w = 0; w < m.weeks.length; w++) {
    for (let dow = 0; dow < 7; dow++) {
      const dt = addDays(first, w * 7 + dow);
      const date = iso(dt);
      const inMonth = dt.getMonth() + 1 === mo;
      const n = note[date];
      const closed = n && n.kind === "CLOSED";
      const todays = byDate[date] || [];
      cells.push(`<div class="mo-cell ${inMonth ? "" : "out"} ${closed ? "closed" : ""}" data-date="${date}">
        <div class="mo-date">${dt.getDate()}${n ? ` <span class="mo-flag ${n.kind.toLowerCase()}">${closed ? t("day.closedShort", null, "closed") : "✎"}</span>` : ""}</div>
        ${todays.map((a) => `<span class="mo-shift ${labelClass(a.label)}${a.pinned ? " pin" : ""}" title="${esc(a.staffName)} · ${esc(labelText(a.label))} ${tRangePlain(a)}">${esc(a.staffName)} <i>${a.startTime.slice(0, 5)}</i></span>`).join("")}
        ${n && n.kind === "NOTE" && n.note ? `<div class="mo-note muted">${esc(n.note)}</div>` : ""}
      </div>`);
    }
  }
  grid.innerHTML = `<div class="mo-head">${DAY.map((d, i) => `<div data-i18n="day.${DAY_KEY[i]}">${d}</div>`).join("")}</div>${cells.join("")}`;
  $("#month-staff").innerHTML = `<thead><tr><th></th><th data-i18n="month.hours">Hours</th><th data-i18n="month.shifts">Shifts</th></tr></thead><tbody>${
    m.staff.map((s) => `<tr><td><b>${esc(s.name)}</b> <span class="muted small">${esc(s.role)}</span></td><td>${hhmm(s.minutes)}</td><td>${s.shifts}</td></tr>`).join("")
  }</tbody><tfoot><tr><td data-i18n="month.total">Total</td><td>${hhmm(m.totalMinutes)}</td><td>${m.assignments.length}</td></tr></tfoot>`;
}

function buildLabelSelect() {
  const sel = $("#tpl-label-preset");
  const opts = [`<option value="">${esc(t("label.none", null, "No label"))}</option>`]
    .concat(LABEL_PRESETS.map((k) => `<option value="${k}">${esc(labelText(k))}</option>`))
    .concat([`<option value="__custom">${esc(t("label.custom", null, "Custom…"))}</option>`]);
  const prev = sel.value;
  sel.innerHTML = opts.join("");
  if ([...sel.options].some((o) => o.value === prev)) sel.value = prev;
  sel.onchange = () => { $("#tpl-label").hidden = sel.value !== "__custom"; };
}
function setLabelInput(label) {
  const sel = $("#tpl-label-preset"), txt = $("#tpl-label");
  if (!label) { sel.value = ""; txt.value = ""; txt.hidden = true; }
  else if (LABEL_PRESETS.includes(label)) { sel.value = label; txt.value = ""; txt.hidden = true; }
  else { sel.value = "__custom"; txt.value = label; txt.hidden = false; }
}
function readLabelInput() {
  const sel = $("#tpl-label-preset");
  if (sel.value === "__custom") return $("#tpl-label").value.trim() || null;
  return sel.value || null;
}
function shiftWeek(d) { S.weekDate = monday(new Date(S.weekDate.getTime() + d * 7 * 864e5)); $("#week-date").value = iso(S.weekDate); loadWeek(); }
function pickTemplate(dow) {
  const list = S.templates.filter((x) => x.active && x.dayOfWeek === dow);
  if (list.length === 1) return list[0];
  if (list.length === 0) return null;
  // multiple → cycle by current count in that cell so repeated clicks fill the next template
  const cell = S.week.assignments.filter((a) => a.dayOfWeek === dow);
  const counts = Object.fromEntries(list.map((x) => [x.id, cell.filter((a) => a.templateId === x.id).length]));
  return list.sort((a, b) => counts[a.id] - counts[b.id])[0];
}

// ------------------------------------------------------------------ load
async function loadStaff() { S.staff = await API.staff(); renderStaff(); }
async function loadTemplates() { S.templates = await API.templates(); renderTemplates(); }
async function loadWeek() { try { S.week = await API.week(S.weekDate); renderWeek(); } catch (e) { toast(e.message, false); } }
function renderAll() { renderStaff(); renderTemplates(); renderWeek(); }

// ------------------------------------------------------------------ shapes
const toStaffIn = (s) => ({ id: s.id ?? null, name: s.name, maxHoursPerWeek: s.maxHoursPerWeek, minHoursPerWeek: s.minHoursPerWeek, availability: s.availability, active: s.active, role: s.role || "JUNIOR", shiftTypes: s.shiftTypes || [] });
const ROLES = ["TRIAL", "JUNIOR", "SENIOR", "MANAGER"];
function roleBadge(role) {
  const senior = role === "SENIOR" || role === "MANAGER";
  return `<span class="role ${role.toLowerCase()}">${esc(t("role." + role, null, role.charAt(0) + role.slice(1).toLowerCase()))}</span>${senior ? ' <span class="senior-mark" title="' + esc(t("role.seniorMark", null, "counts as senior cover")) + '">★</span>' : ""}`;
}
const toTplIn = (x) => ({ id: x.id ?? null, dayOfWeek: x.dayOfWeek, startTime: x.startTime, endTime: x.endTime, headcount: x.headcount, label: x.label, active: x.active });
const toAsgIn = (a) => ({ staffId: a.staffId, templateId: a.templateId, pinned: a.pinned });

// ------------------------------------------------------------------ render: staff
function renderStaffDays(selected = [true, true, true, true, true, true, true]) {
  $("#staff-days").innerHTML = DAY_KEY.map((k, i) =>
    `<label class="day"><input type="checkbox" data-d="${i}" ${selected[i] ? "checked" : ""}><span data-i18n="day.${k}">${DAY[i]}</span></label>`).join("");
}
// ADR-0016: the labels a person may work. The chip set is every label currently on a template plus the
// presets, so a label only goes away when no template and no staff member uses it. Empty = any shift.
function labelVocabulary() {
  const used = new Set(LABEL_PRESETS);
  for (const tp of S.templates || []) if (tp.label) used.add(tp.label);
  for (const st of S.staff || []) for (const l of st.shiftTypes || []) used.add(l);
  return [...used];
}
function typesChips(s) {
  const on = new Set(s.shiftTypes || []);
  const vocab = labelVocabulary();
  if (!vocab.length) return `<i class="any">${esc(t("staff.types.any", null, "any shift"))}</i>`;
  return vocab.map((l) => `<button type="button" class="lt ${labelClass(l)} ${on.has(l) ? "on" : ""}" data-act="type" data-label="${esc(l)}" ${S.canEdit ? "" : "tabindex=-1"}>${esc(labelText(l))}</button>`).join("")
    + (on.size ? "" : `<i class="any">${esc(t("staff.types.any", null, "any shift"))}</i>`);
}
function renderStaff() {
  const el = $("#staff-list");
  if (!S.staff.length) { el.innerHTML = `<div class="empty">${esc(t("staff.empty", null, "No staff yet."))}</div>`; return; }
  el.innerHTML = S.staff.map((s) => `
    <div class="item ${s.active ? "" : "inactive"}" data-id="${s.id}">
      <div class="item-main">
        <b>${esc(s.name)}</b>
        <select class="role-pick ${s.role === "SENIOR" || s.role === "MANAGER" ? "is-senior" : ""}" data-act="role" data-id="${s.id}" ${S.canEdit ? "" : "disabled"} title="${esc(t("staff.role", null, "Role"))}" aria-label="${esc(t("staff.role", null, "Role"))}">
          ${ROLES.map((r) => `<option value="${r}" ${r === s.role ? "selected" : ""}>${esc(t("role." + r, null, r))}${r === "SENIOR" || r === "MANAGER" ? " ★" : ""}</option>`).join("")}
        </select>
        <span class="muted small">${s.maxHoursPerWeek}h ${s.minHoursPerWeek ? `· min ${s.minHoursPerWeek}h` : ""}</span>
        <span class="avail">${DAY.map((d, i) => `<i class="${s.availability[i] ? "on" : ""}" title="${d}">${d[0]}</i>`).join("")}</span>
        <span class="types" data-id="${s.id}" title="${esc(t("staff.types.hint", null, "Which shifts this person works. None selected = any shift."))}">${typesChips(s)}</span>
      </div>
      <div class="item-act edit-only">
        <button class="icon-btn sm" data-act="toggle" title="${s.active ? "Deactivate" : "Activate"}">${s.active ? "⏸" : "▶"}</button>
        <button class="icon-btn sm danger" data-act="del" title="Remove">✕</button>
      </div>
    </div>`).join("");
}

// ------------------------------------------------------------------ render: templates
function renderTemplates() {
  const sel = $("#tpl-day"); if (!sel.options.length) sel.innerHTML = DAY.map((d, i) => `<option value="${i}" data-i18n="day.${DAY_KEY[i]}">${d}</option>`).join("");
  const el = $("#tpl-list");
  if (!S.templates.length) { el.innerHTML = `<div class="empty">${esc(t("tpl.empty", null, "No templates yet."))}</div>`; return; }
  const byDay = DAY.map((_, i) => S.templates.filter((x) => x.dayOfWeek === i));
  el.innerHTML = byDay.map((list, i) => !list.length ? "" : `
    <div class="tpl-day"><div class="tpl-dow" data-i18n="day.${DAY_KEY[i]}">${DAY[i]}</div>
      ${list.map((x) => `
        <div class="item ${x.active ? "" : "inactive"}" data-id="${x.id}">
          <div class="item-main"><b>${tRange(x)}</b>${x.label ? `<span class="muted small">${esc(labelText(x.label))}</span>` : ""}</div>
          <div class="item-act edit-only">
            <button class="icon-btn sm" data-act="head" data-d="-1">−</button><span class="mono">${x.headcount}</span><button class="icon-btn sm" data-act="head" data-d="1">+</button>
            <button class="icon-btn sm danger" data-act="del">✕</button>
          </div>
        </div>`).join("")}
    </div>`).join("");
}

// ------------------------------------------------------------------ render: week
function renderWeek() {
  const w = S.week; if (!w) return;
  // one-off day notes for this week (ADR-0011): CLOSED → no shifts, grey; NOTE → a small marker.
  // Declared before anything below touches them (a TDZ crash here blanks the whole grid).
  const dayNote = {}; for (const n of w.dayNotes || []) dayNote[n.day] = n;
  const noteDays = Object.values(dayNote);
  $("#week-title").textContent = fmtWeek(S.weekDate);
  $("#week-summary").innerHTML = `
    <span class="badge">${esc(t("week.filled", { a: w.filledSlots, b: w.requiredSlots }, `${w.filledSlots}/${w.requiredSlots} filled`))}</span>
    <button class="badge meta" id="sum-ics">ICS</button>`;
  $("#sum-ics").addEventListener("click", () => (window.location.href = `/base/api/shift/ics?weekStart=${iso(S.weekDate)}`));
  const notesEl = $("#week-notes");
  if (notesEl) {
    notesEl.innerHTML = noteDays.length
      ? noteDays.map((n) => `<span class="day-note ${n.kind.toLowerCase()}"><b>${esc(fmtDayNum(n.day))}</b> ${n.kind === "CLOSED" ? esc(t("day.closed", null, "Closed")) : "✎"}${n.note ? ` <span class="muted">${esc(n.note)}</span>` : ""}</span>`).join("")
      : "";
  }

  // minutes per staff for the footer
  const mins = {}; for (const a of w.assignments) mins[a.staffId] = (mins[a.staffId] || 0) + a.minutes;

  const grid = $("#week-grid");
  grid.innerHTML = `
    <div class="wg-head"><div class="wg-corner"></div>${DAY.map((d, i) => {
      const date = iso(addDays(S.weekDate, i)), n = dayNote[date];
      const cls = n ? (n.kind === "CLOSED" ? "closed" : "noted") : "";
      const label = n ? (n.kind === "CLOSED" ? t("day.closed", null, "Closed") + (n.note ? ` · ${n.note}` : "") : n.note) : "";
      return `<div class="wg-day ${cls}" data-dow="${i}" data-date="${date}" data-kind="${n ? n.kind : ""}" title="${esc(label || t("day.clickToNote", null, "Click to close / add a note"))}" role="button" tabindex="0">
        <span data-i18n="day.${DAY_KEY[i]}">${d}</span><small class="wg-date">${fmtDayNum(date)}</small>${n ? `<small class="wg-note">${esc(n.kind === "CLOSED" ? t("day.closedShort", null, "closed") : "✎")}</small>` : ""}
      </div>`;
    }).join("")}</div>
    ${S.staff.filter((s) => s.active).map((s) => `
      <div class="wg-row" data-sid="${s.id}">
        <div class="wg-name" draggable="${S.canEdit}" data-dragstaff="${s.id}" title="${S.canEdit ? "Drag to a day" : ""}">
          <b>${esc(s.name)}</b>
          <span class="muted small mono ${mins[s.id] > s.maxHoursPerWeek * 60 ? "over" : ""}">${mins[s.id] ? hhmm(mins[s.id]) : "-"} / ${s.maxHoursPerWeek}h</span>
        </div>
        ${DAY.map((_, dow) => {
          const cell = w.assignments.filter((a) => a.staffId === s.id && a.dayOfWeek === dow);
          const available = s.availability[dow];
          const closed = (dayNote[iso(addDays(S.weekDate, dow))] || {}).kind === "CLOSED";
          return `<div class="wg-cell ${available ? "" : "off"} ${closed ? "closed" : ""} ${cell.length > 1 ? "multi" : ""}" data-dow="${dow}" data-sid="${s.id}">
            ${cell.map((a) => `<span class="shift ${a.pinned ? "pin" : ""} ${labelClass(a.label)}" title="${esc(labelText(a.label))} ${tRangePlain(a)}">
              ${labelClass(a.label) ? `<b>${esc(labelText(a.label))}</b><i>${tRangeShort(a)}</i>` : `<i>${tRange(a)}</i>`}${a.pinned ? " 📌" : ""}${S.canEdit ? `<button class="rm" data-rm="${a.id}" title="Remove">×</button>` : ""}</span>`).join("")}
            ${available && !closed && cell.length === 0 ? (S.canEdit ? `<button class="add" data-add="${dow}" title="Add shift">+</button>` : `<span class="empty-slot" aria-hidden="true">·</span>`) : ""}
            ${closed && cell.length === 0 ? `<span class="closed-x" title="${esc(t("day.closedHint", null, "Closed, no shifts"))}">✕</span>` : ""}
          </div>`;
        }).join("")}
      </div>`).join("")}`;

  // Build a localised violation line from code + structured detail (RuleValidator.Violation.detail).
  // Falls back to the server's English message for anything unknown.
  function violationText(x) {
    const d = x.detail || {}, who = x.staffName || "";
    const tRangeOf = (s, e) => `${s.slice(0, 5)}-${e.slice(0, 5)}${e <= s ? "+1" : ""}`;
    switch (x.code) {
      case "R1_AVAILABILITY": return t("viol.r1", { who, day: dayNames()[d.day] }, `${who} is not available on ${dayNames()[d.day]}`);
      case "R2_DOUBLE_DAY":   return t("viol.r2", { who, day: dayNames()[d.day] }, `${who} has more than one shift on ${dayNames()[d.day]}`);
      case "R3_MAX_HOURS":    return t("viol.r3", { who, hours: d.hours.toFixed(1), max: d.limit }, `${who}: ${d.hours.toFixed(1)}h exceeds max ${d.limit}h`);
      case "R4_MIN_HOURS":    return t("viol.r4", { who, hours: d.hours.toFixed(1), min: d.limit }, `${who}: ${d.hours.toFixed(1)}h below min ${d.limit}h`);
      case "R5_UNDERSTAFFED": return t("viol.r5u", { day: dayNames()[d.day], range: tRangeOf(d.startTime, d.endTime), label: labelText(d.label), need: d.need, have: d.have }, `${dayNames()[d.day]} ${d.label} needs ${d.need}, has ${d.have}`);
      case "R5_OVERSTAFFED":  return t("viol.r5o", { day: dayNames()[d.day], range: tRangeOf(d.startTime, d.endTime), label: labelText(d.label), need: d.need, have: d.have }, `${dayNames()[d.day]} ${d.label} needs ${d.need}, has ${d.have}`);
      case "R7_NO_SENIOR":     return t("viol.r7", { day: dayNames()[d.day], range: tRangeOf(d.startTime, d.endTime), label: labelText(d.label), have: d.have }, `${dayNames()[d.day]} ${d.label} has ${d.have} staffed but no senior`);
      case "R6_REST":
      case "R6_REST_SHORT":   return t("viol.r6", { who, gap: gapText(d.gapMinutes), fromDay: dayNames()[d.fromDay], fromTime: d.fromTime.slice(0, 5), toDay: dayNames()[d.toDay], toTime: d.toTime.slice(0, 5) },
                                         `${who}: only ${gapText(d.gapMinutes)} between ${dayNames()[d.fromDay]} ${d.fromTime.slice(0, 5)} and ${dayNames()[d.toDay]} ${d.toTime.slice(0, 5)}`);
      default: return x.message;
    }
  }

  // violations
  const v = $("#week-violations");
  if (!w.violations.length) { v.innerHTML = `<div class="ok-line">${esc(t("week.allGood", null, "No rule violations."))}</div>`; }
  else {
    v.innerHTML = `<h3>${esc(t("week.issues", { n: w.violations.length }, `${w.violations.length} issue(s)`))}</h3>` +
      w.violations.map((x) => `<div class="viol ${x.severity.toLowerCase()}"><span class="code">${esc(x.code.split("_")[0])}</span> ${esc(violationText(x))}</div>`).join("");
  }
  // re-translate the freshly-rendered labels
  import("/base/i18n.js").then((m) => m.apply(document));
}

// ------------------------------------------------------------------ start
onChange(() => { buildLabelSelect(); renderStaffDays(); renderStaff(); renderTemplates(); if (S.week) renderWeek(); if (S.month && S.view === "month") renderMonth(); });
renderStaffDays();
boot();
