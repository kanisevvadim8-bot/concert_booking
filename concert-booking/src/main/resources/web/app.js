'use strict';
/* Касса: клиентская часть. Данные в DOM попадают только через textContent (защита от XSS). */

// ---------- утилиты ----------
function h(tag, props, ...kids) {
  const el = document.createElement(tag);
  for (const [k, v] of Object.entries(props || {})) {
    if (k.startsWith('aria-') && typeof v === 'boolean') { el.setAttribute(k, String(v)); continue; }
    if (v === undefined || v === null || v === false) continue;
    if (k === 'class') el.className = v;
    else if (k === 'text') el.textContent = v;
    else if (k.startsWith('on')) el.addEventListener(k.slice(2), v);
    else if (k === 'disabled' || k === 'checked' || k === 'selected') el[k] = !!v;
    else el.setAttribute(k, v === true ? '' : v);
  }
  for (const kid of kids.flat()) {
    if (kid === null || kid === undefined || kid === false) continue;
    el.append(kid.nodeType ? kid : document.createTextNode(String(kid)));
  }
  return el;
}
const $ = (s, r = document) => r.querySelector(s);
const nf = new Intl.NumberFormat('ru-RU');
const rub = n => nf.format(Number(n)) + '\u00A0₽';
const dFull = s => new Date(s).toLocaleDateString('ru-RU', { day: 'numeric', month: 'long', year: 'numeric' });
const dShort = s => new Date(s).toLocaleDateString('ru-RU', { day: 'numeric', month: 'long' });
const tHM = s => new Date(s).toLocaleTimeString('ru-RU', { hour: '2-digit', minute: '2-digit' });
const dTime = s => new Date(s).toLocaleString('ru-RU', { day: '2-digit', month: '2-digit', year: 'numeric', hour: '2-digit', minute: '2-digit' });
const STATUS = { new: 'в брони', paid: 'оплачено', cancelled: 'отменена' };
const PALETTES = [['#2448FF', '#FF5C93'], ['#FF5C93', '#FFD23F'], ['#FFD23F', '#2448FF']];
const palette = id => PALETTES[(Number(id) - 1 + PALETTES.length) % PALETTES.length];
const plural = (n, a, b, c) => { const m = n % 100, d = n % 10; return m > 10 && m < 15 ? c : d === 1 ? a : d > 1 && d < 5 ? b : c; };

// Если страница открыта как файл (file://), API ищется на локальном сервере приложения
const API = location.protocol === 'file:' ? (window.KASSA_API || 'http://localhost:8080') : '';

class ApiError extends Error {
  constructor(info, status) { super(info.message || 'Ошибка'); this.info = info; this.status = status; this.kind = info.kind; }
}

async function api(path, opts = {}) {
  const o = { method: opts.method || 'GET', headers: {} };
  if (opts.body !== undefined) { o.headers['Content-Type'] = 'application/json'; o.body = JSON.stringify(opts.body); }
  if (o.method === 'POST') o.headers['X-Requested-With'] = 'concert-site';
  let res;
  try { res = await fetch(API + path, o); }
  catch (e) { throw new ApiError({ kind: 'CONNECTION', message: 'Нет связи с сервером приложения' }, 0); }
  let data = null;
  try { data = await res.json(); } catch (e) { /* пустой ответ */ }
  if (!res.ok) throw new ApiError((data && data.error) || { kind: 'UNKNOWN', message: 'Ошибка ' + res.status }, res.status);
  return data;
}

function toast(text, type = '') {
  const t = h('div', { class: 'toast ' + type, role: 'status', text });
  $('#toasts').append(t);
  setTimeout(() => t.remove(), type === 'error' ? 7000 : 4200);
}
function fail(e) {
  if (e.kind === 'CONNECTION') showBanner(e.message + '. Приложение уже повторило запрос несколько раз.');
  toast(e.message || 'Ошибка', 'error');
}
function showBanner(text, retry) {
  const b = $('#banner');
  b.replaceChildren(text, retry ? h('button', { type: 'button', onclick: retry, text: 'Повторить' }) : '');
  b.hidden = false;
}
const hideBanner = () => { $('#banner').hidden = true; };

function dialog(title, body, buttons) {
  const d = $('#dlg');
  d.replaceChildren(h('h3', { text: title }), body, h('div', { class: 'buttons' }, buttons));
  d.showModal();
  return d;
}
const closeDialog = () => { const d = $('#dlg'); if (d.open) d.close(); };
function confirmDialog(title, text, okLabel, onOk, danger) {
  dialog(title, h('p', { text }), [
    h('button', { class: 'btn alt', type: 'button', onclick: closeDialog, text: 'Нет' }),
    h('button', { class: 'btn' + (danger ? ' danger' : ''), type: 'button', text: okLabel, onclick: async () => { closeDialog(); await onOk(); } })
  ]);
}

const main = $('#main');
const loading = () => main.replaceChildren(h('p', { class: 'loading', text: 'Загрузка…' }));

// ---------- состояние подключения ----------
async function checkHealth() {
  const pill = $('#db-pill'), txt = $('#db-pill-text');
  try {
    const r = await api('/api/health');
    if (r.ok) { pill.className = 'pill ok'; txt.textContent = 'PostgreSQL · ' + r.db.latency_ms + ' мс'; hideBanner(); }
    else { pill.className = 'pill bad'; txt.textContent = 'БД недоступна'; showBanner('Нет связи с сервером БД', checkHealth); }
  } catch (e) { pill.className = 'pill bad'; txt.textContent = 'сервер недоступен'; }
}

// ---------- афиша ----------
async function pageAfisha() {
  loading();
  const rows = await api('/api/concerts');
  const grid = h('div', { class: 'posters' });
  for (const c of rows) {
    const [c1, c2] = palette(c.id_concert);
    const total = Number(c.seats_total), taken = Number(c.seats_taken), free = total - taken;
    grid.append(h('article', { class: 'ticket' },
      h('div', { class: 'art', style: `--c1:${c1};--c2:${c2};background:#F8F9FD` },
        h('span', { class: 'genre', text: c.genre }),
        h('h2', { text: c.artist }),
        h('div', { class: 'when' }, dShort(c.concert_date), h('br'), tHM(c.concert_date))),
      h('div', { class: 'perf' }),
      h('div', { class: 'stub' },
        h('div', { class: 'where' }, c.venue, ' ', h('span', { text: '· ' + c.city })),
        h('div', null, h('div', { class: 'meter', role: 'img', 'aria-label': `Занято ${taken} из ${total}` }, h('i', { style: `width:${total ? Math.max(2, taken / total * 100) : 0}%` })),
          h('div', { class: 'muted', text: `Свободно ${nf.format(free)} из ${nf.format(total)} мест` })),
        h('div', { class: 'row' },
          h('div', { class: 'price' }, 'от ' + rub(c.price_from)),
          h('a', { class: 'btn', href: '#/concert/' + c.id_concert, text: 'Выбрать места' })))));
  }
  main.replaceChildren(
    h('div', { class: 'head' }, h('div', null, h('h1', { text: 'Афиша' }),
      h('p', { text: `Ближайшие концерты: ${rows.length}. Выберите концерт, отметьте места на схеме зала и оформите бронь для клиента.` }))),
    rows.length ? grid : h('p', { class: 'empty', text: 'Концертов пока нет.' }));
}

// ---------- страница концерта и карта мест ----------
async function pageConcert(id) {
  loading();
  const [c, clients] = await Promise.all([api('/api/concerts/' + id), api('/api/clients')]);
  const [c1, c2] = palette(c.id_concert);
  const state = { cat: c.categories.length ? c.categories[0].id_category : null, selected: [], clients };
  const taken = new Map();
  const rebuildTaken = () => { taken.clear(); for (const o of c.occupied) taken.set(`${o.id_category}-${o.row_num}-${o.seat_num}`, o.status); };
  rebuildTaken();

  const tabs = h('div', { class: 'tabs', role: 'tablist' });
  const mapBox = h('div', { class: 'map' });
  const list = h('ul');
  const total = h('b', { text: rub(0) });
  const clientSel = h('select', { id: 'client-sel', 'aria-label': 'Клиент' });
  const submit = h('button', { class: 'btn pink', type: 'button', disabled: true, text: 'Забронировать' });
  const catOf = () => c.categories.find(x => x.id_category === state.cat);

  function renderTabs() {
    tabs.replaceChildren(...c.categories.map(cat => {
      const free = cat.seats_total - cat.seats_taken;
      return h('button', { class: 'tab', role: 'tab', type: 'button', 'aria-selected': cat.id_category === state.cat,
        onclick: () => { if (state.cat !== cat.id_category) { state.cat = cat.id_category; state.selected = []; renderTabs(); renderMap(); renderSlip(); } } },
        h('b', { text: cat.name + ' · ' + rub(cat.price) }), h('span', { text: `свободно ${nf.format(free)} из ${nf.format(cat.seats_total)}` }));
    }));
  }
  function renderMap() {
    const cat = catOf();
    if (!cat) { mapBox.replaceChildren(h('p', { class: 'empty', text: 'Для концерта не заданы категории мест.' })); return; }
    const per = c.seats_per_row, rows = Math.ceil(cat.seats_total / per);
    const frag = document.createDocumentFragment();
    for (let r = 1; r <= rows; r++) {
      const row = h('div', { class: 'maprow' }, h('span', { class: 'rn', text: r }));
      for (let s = 1; s <= per; s++) {
        if ((r - 1) * per + s > cat.seats_total) { row.append(h('span', { class: 'seat gap' })); continue; }
        const st = taken.get(`${cat.id_category}-${r}-${s}`);
        const sel = state.selected.some(x => x.row === r && x.seat === s);
        const label = `Ряд ${r}, место ${s}: ` + (st ? (st === 'paid' ? 'занято (оплачено)' : st === 'new' ? 'занято (в брони)' : 'недоступно (отменённая бронь)') : sel ? 'выбрано' : 'свободно');
        row.append(h('button', { type: 'button', class: 'seat ' + (st || '') + (sel ? ' sel' : ''), 'aria-label': label, 'aria-pressed': sel, title: label, disabled: !!st, text: sel ? '✓' : '', onclick: () => toggle(r, s) }));
      }
      frag.append(row);
    }
    mapBox.replaceChildren(frag);
  }
  function toggle(r, s) {
    const i = state.selected.findIndex(x => x.row === r && x.seat === s);
    if (i >= 0) state.selected.splice(i, 1);
    else if (state.selected.length >= 6) { toast('В одной брони не больше 6 мест', 'error'); return; }
    else state.selected.push({ row: r, seat: s });
    state.selected.sort((a, b) => a.row - b.row || a.seat - b.seat);
    renderMap(); renderSlip();
  }
  function renderSlip() {
    const cat = catOf();
    list.replaceChildren(...(state.selected.length
      ? state.selected.map(x => h('li', null, h('span', { text: `Ряд ${x.row}, место ${x.seat}` }), h('span', { text: rub(cat.price) })))
      : [h('li', { class: 'empty', text: 'Места не выбраны' })]));
    total.textContent = rub(cat ? cat.price * state.selected.length : 0);
    submit.disabled = !state.selected.length || !clientSel.value;
  }
  function renderClients(selectId) {
    clientSel.replaceChildren(h('option', { value: '', text: 'Выберите клиента…' }),
      ...state.clients.map(cl => h('option', { value: cl.id_client, text: `${cl.full_name} · ${cl.email}`, selected: String(cl.id_client) === String(selectId) })));
    renderSlip();
  }
  clientSel.addEventListener('change', renderSlip);

  submit.addEventListener('click', async () => {
    submit.disabled = true;
    try {
      const r = await api('/api/bookings', { method: 'POST', body: { clientId: Number(clientSel.value), concertId: c.id_concert, categoryId: state.cat, seats: state.selected } });
      toast(`Бронь №${r.bookingId} создана: ${r.tickets} ${plural(r.tickets, 'место', 'места', 'мест')}, ${rub(r.amount)}`, 'ok');
      state.selected = [];
      const fresh = await api('/api/concerts/' + id);
      c.occupied = fresh.occupied; c.categories = fresh.categories; rebuildTaken();
      renderTabs(); renderMap(); renderSlip();
    } catch (e) { fail(e); if (e.kind === 'INTEGRITY_DUPLICATE') { try { const fresh = await api('/api/concerts/' + id); c.occupied = fresh.occupied; c.categories = fresh.categories; rebuildTaken(); state.selected = []; renderTabs(); renderMap(); } catch (x) { /* ignore */ } } renderSlip(); }
  });

  const newClientBtn = h('button', { class: 'btn alt sm', type: 'button', text: 'Новый клиент', onclick: () => clientDialog(cl => { state.clients.push(cl); renderClients(cl.id_client); }) });

  main.replaceChildren(
    h('div', { class: 'crumbs' }, h('a', { href: '#/', text: '← Афиша' })),
    h('section', { class: 'hero', style: `--c1:${c1};--c2:${c2};background:#fff` },
      h('div', null, h('span', { class: 'badge', text: c.genre }), h('h1', { text: c.artist }),
        h('div', { class: 'meta', text: `${dFull(c.concert_date)}, ${tHM(c.concert_date)} · ${c.venue}, ${c.city}` })),
      h('span', { class: 'badge', text: 'Вместимость площадки: ' + nf.format(c.capacity) })),
    h('div', { class: 'booking-grid' },
      h('div', { class: 'card' }, tabs, h('div', { class: 'stage', text: 'СЦЕНА' }), mapBox,
        h('div', { class: 'legend' },
          h('span', null, h('i'), 'свободно'), h('span', null, h('i', { class: 'sel' }), 'выбрано'),
          h('span', null, h('i', { class: 'paid' }), 'оплачено'), h('span', null, h('i', { class: 'new' }), 'в брони'),
          h('span', null, h('i', { class: 'cancelled' }), 'отменённая бронь (место блокируется ограничением UNIQUE)'))),
      h('aside', { class: 'slip', 'aria-label': 'Оформление брони' },
        h('div', { class: 'top-part' }, h('h3', { text: 'Бронь' }), list),
        h('div', { class: 'perf' }),
        h('div', { class: 'bottom-part' },
          h('div', { class: 'total' }, h('span', { class: 'muted', text: 'Итого' }), total),
          h('div', { class: 'field' }, h('label', { for: 'client-sel', text: 'Клиент' }), clientSel),
          h('div', { class: 'actions' }, submit, newClientBtn)))));
  renderTabs(); renderMap(); renderClients(); renderSlip();
}

// ---------- клиенты ----------
function clientDialog(onCreated) {
  const f = {
    fullName: h('input', { type: 'text', id: 'f-name', maxlength: 100, autocomplete: 'off', required: true }),
    email: h('input', { type: 'email', id: 'f-email', maxlength: 100, autocomplete: 'off', required: true }),
    phone: h('input', { type: 'text', id: 'f-phone', maxlength: 20, autocomplete: 'off', placeholder: '+7 900 000-00-00' })
  };
  const err = h('small', { role: 'alert', style: 'display:block;min-height:1.2em;color:var(--bad);font-weight:600' });
  const field = (label, input, id) => h('div', { class: 'field' }, h('label', { for: id, text: label }), input);
  const save = h('button', { class: 'btn', type: 'button', text: 'Сохранить', onclick: async () => {
    err.textContent = '';
    save.disabled = true;
    try {
      const created = await api('/api/clients', { method: 'POST', body: { fullName: f.fullName.value, email: f.email.value, phone: f.phone.value } });
      closeDialog(); toast('Клиент добавлен: ' + created.full_name, 'ok'); onCreated(created);
    } catch (e) { err.textContent = e.message; if (e.kind === 'CONNECTION') fail(e); }
    finally { save.disabled = false; }
  } });
  dialog('Новый клиент', h('div', null, field('ФИО', f.fullName, 'f-name'), field('E-mail', f.email, 'f-email'), field('Телефон (необязательно)', f.phone, 'f-phone'), err),
    [h('button', { class: 'btn alt', type: 'button', onclick: closeDialog, text: 'Отмена' }), save]);
  f.fullName.focus();
}

async function pageClients() {
  let q = '';
  const body = h('tbody');
  const count = h('p', { class: 'muted' });
  const search = h('input', { type: 'search', placeholder: 'Поиск по ФИО или e-mail', 'aria-label': 'Поиск клиентов', maxlength: 100 });
  async function load() {
    try {
      const rows = await api('/api/clients?q=' + encodeURIComponent(q));
      count.textContent = `Найдено: ${rows.length}`;
      body.replaceChildren(...(rows.length ? rows.map(cl => h('tr', null,
        h('td', { class: 'num', text: cl.id_client }),
        h('td', null, h('b', { text: cl.full_name })),
        h('td', { text: cl.email }), h('td', { text: cl.phone || '—' }), h('td', { class: 'num', text: cl.bookings }),
        h('td', null, h('button', { class: 'btn alt sm', type: 'button', text: 'Билеты', onclick: () => ticketsDialog(cl) }))))
        : [h('tr', null, h('td', { colspan: 6, class: 'empty', text: 'Клиенты не найдены' }))]));
    } catch (e) { fail(e); }
  }
  let timer;
  search.addEventListener('input', () => { clearTimeout(timer); timer = setTimeout(() => { q = search.value; load(); }, 250); });
  main.replaceChildren(
    h('div', { class: 'head' }, h('div', null, h('h1', { text: 'Клиенты' }), h('p', { text: 'Регистрация клиентов и просмотр их билетов. E-mail уникален.' })),
      h('button', { class: 'btn', type: 'button', text: 'Добавить клиента', onclick: () => clientDialog(load) })),
    h('div', { class: 'toolbar' }, h('div', { class: 'grow' }, search), count),
    h('div', { class: 'table-wrap' }, h('table', null,
      h('thead', null, h('tr', null, h('th', { class: 'num', text: '№' }), h('th', { text: 'ФИО' }), h('th', { text: 'E-mail' }), h('th', { text: 'Телефон' }), h('th', { class: 'num', text: 'Броней' }), h('th'))), body)));
  await load();
}

async function ticketsDialog(cl) {
  try {
    const rows = await api(`/api/clients/${cl.id_client}/tickets`);
    const box = h('div', { class: 'drawer-tickets' }, ...(rows.length ? rows.map(t => h('div', { class: 'mini' },
      h('b', { text: t.artist }), h('span', { class: 'stamp ' + t.status, text: STATUS[t.status] }),
      h('span', { class: 'muted', text: `${t.venue} · ${dTime(t.concert_date)}` }), h('b', { text: rub(t.price) }),
      h('span', { text: `${t.category}, ряд ${t.row_num}, место ${t.seat_num} · бронь №${t.id_booking}` })))
      : [h('p', { class: 'empty', text: 'У клиента пока нет билетов.' })]));
    dialog(cl.full_name, h('div', null, h('p', { class: 'muted', text: cl.email }), box), [h('button', { class: 'btn', type: 'button', text: 'Закрыть', onclick: closeDialog })]);
  } catch (e) { fail(e); }
}

// ---------- брони ----------
async function pageBookings() {
  let status = '', q = '';
  const body = h('tbody');
  const count = h('p', { class: 'muted' });
  const chipBox = h('div', { class: 'chips', role: 'group', 'aria-label': 'Фильтр по статусу' });
  const search = h('input', { type: 'search', placeholder: 'Клиент: ФИО или e-mail', 'aria-label': 'Поиск броней', maxlength: 100 });
  const chips = [['', 'Все'], ['new', 'В брони'], ['paid', 'Оплачены'], ['cancelled', 'Отменены']];
  function drawChips() {
    chipBox.replaceChildren(...chips.map(([v, l]) => h('button', { type: 'button', class: 'chip', 'aria-pressed': status === v, text: l, onclick: () => { status = v; drawChips(); load(); } })));
  }
  async function load() {
    try {
      const rows = await api(`/api/bookings?status=${encodeURIComponent(status)}&q=${encodeURIComponent(q)}`);
      count.textContent = `Показано броней: ${rows.length}`;
      body.replaceChildren(...(rows.length ? rows.map(b => h('tr', null,
        h('td', { class: 'num', text: b.id_booking }),
        h('td', null, h('b', { text: b.full_name }), h('div', { class: 'sub', text: b.email })),
        h('td', null, h('b', { text: b.artist }), h('div', { class: 'sub', text: `${b.venue} · ${dShort(b.concert_date)}` })),
        h('td', null, h('div', { class: 'seatlist' }, b.seats.map(s => h('span', { text: `${s.category}: р${s.row_num} м${s.seat_num}` })))),
        h('td', { class: 'num' }, h('b', { text: rub(b.amount) })),
        h('td', null, h('span', { class: 'stamp ' + b.status, text: STATUS[b.status] })),
        h('td', null, h('div', { class: 'actions' },
          b.status === 'new' ? h('button', { class: 'btn sm', type: 'button', text: 'Оплатить', onclick: () => confirmDialog('Оплата брони №' + b.id_booking, `Принять оплату ${rub(b.amount)} от клиента ${b.full_name}? Бронь получит статус «оплачено».`, 'Принять оплату', () => act(`/api/bookings/${b.id_booking}/pay`, 'Оплата принята, бронь №' + b.id_booking + ' оплачена')) }) : null,
          b.status === 'new' ? h('button', { class: 'btn danger sm', type: 'button', text: 'Отменить', onclick: () => confirmDialog('Отмена брони №' + b.id_booking, 'Отменить неоплаченную бронь? Место останется заблокированным: билет в БД не удаляется.', 'Отменить бронь', () => act(`/api/bookings/${b.id_booking}/cancel`, 'Бронь №' + b.id_booking + ' отменена'), true) }) : null))))
        : [h('tr', null, h('td', { colspan: 7, class: 'empty', text: 'Броней по такому запросу нет' }))]));
    } catch (e) { fail(e); }
  }
  async function act(url, okText) {
    try { await api(url, { method: 'POST', body: {} }); toast(okText, 'ok'); } catch (e) { fail(e); }
    load();
  }
  let timer;
  search.addEventListener('input', () => { clearTimeout(timer); timer = setTimeout(() => { q = search.value; load(); }, 250); });
  drawChips();
  main.replaceChildren(
    h('div', { class: 'head' }, h('div', null, h('h1', { text: 'Брони' }), h('p', { text: 'Оплата переводит бронь в статус «оплачено» триггером базы данных. Отменить можно только неоплаченную бронь.' }))),
    h('div', { class: 'toolbar' }, chipBox, h('div', { class: 'grow' }, search), count),
    h('div', { class: 'table-wrap' }, h('table', null,
      h('thead', null, h('tr', null, h('th', { class: 'num', text: '№' }), h('th', { text: 'Клиент' }), h('th', { text: 'Концерт' }), h('th', { text: 'Места' }), h('th', { class: 'num', text: 'Сумма' }), h('th', { text: 'Статус' }), h('th'))), body)));
  await load();
}

// ---------- выручка ----------
async function pageReport() {
  loading();
  const r = await api('/api/report/revenue');
  const rows = r.concerts;
  const revenue = rows.reduce((s, x) => s + Number(x.revenue), 0);
  const tickets = rows.reduce((s, x) => s + Number(x.tickets), 0);
  const paidB = rows.reduce((s, x) => s + Number(x.paid_bookings), 0);
  const max = Math.max(1, ...rows.map(x => Number(x.revenue)));
  const st = r.statuses, stTotal = st.reduce((s, x) => s + Number(x.n), 0) || 1;
  const col = { new: 'var(--yellow)', paid: 'var(--blue)', cancelled: '#C8CEDD' };
  main.replaceChildren(
    h('div', { class: 'head' }, h('div', null, h('h1', { text: 'Выручка' }), h('p', { text: 'Оплаченные билеты по концертам. Концерты без продаж остаются в отчёте (LEFT JOIN) с нулевой выручкой.' }))),
    h('div', { class: 'kpis' },
      h('div', { class: 'kpi big' }, h('div', { class: 'l', text: 'Выручка по билетам' }), h('div', { class: 'v', text: rub(revenue) }), h('div', { class: 'l', text: `Принято платежей: ${r.payments.payments} на ${rub(r.payments.total)}` })),
      h('div', { class: 'kpi' }, h('div', { class: 'l', text: 'Оплаченных броней' }), h('div', { class: 'v', text: paidB })),
      h('div', { class: 'kpi' }, h('div', { class: 'l', text: 'Продано билетов' }), h('div', { class: 'v', text: tickets }))),
    h('div', { class: 'card' }, h('h2', { text: 'По концертам' }), h('div', { class: 'bars section-gap' }, rows.map(x => h('div', { class: 'bar-row' },
      h('div', null, h('b', { text: x.artist }), h('div', { class: 'sub muted', text: `${x.venue} · ${dShort(x.concert_date)}` })),
      h('div', null, h('div', { class: 'bar-track', role: 'img', 'aria-label': `Выручка ${rub(x.revenue)}` }, h('i', { style: `width:${Number(x.revenue) / max * 100}%` })),
        h('div', { class: 'muted', text: `${x.tickets} ${plural(Number(x.tickets), 'билет', 'билета', 'билетов')} · ${x.paid_bookings} ${plural(Number(x.paid_bookings), 'оплаченная бронь', 'оплаченные брони', 'оплаченных броней')} · мест в зале ${nf.format(x.seats_total)}` })),
      h('div', { class: 'amt', text: rub(x.revenue) }))))),
    h('div', { class: 'card section-gap' }, h('h2', { text: 'Статусы броней' }),
      h('div', { class: 'status-line', role: 'img', 'aria-label': 'Доли статусов броней' }, st.map(x => h('i', { style: `width:${Number(x.n) / stTotal * 100}%;background:${col[x.status] || '#999'}` }))),
      h('div', { class: 'legend' }, st.map(x => h('span', null, h('i', { style: `background:${col[x.status] || '#999'};border-color:${col[x.status] || '#999'}` }), `${STATUS[x.status] || x.status}: ${x.n}`)))));
}

// ---------- диагностика ----------
async function pageDiagnostics() {
  loading();
  const info = h('dl', { class: 'kv' });
  const evBody = h('tbody');
  const labBox = h('div');
  const testBox = h('div');

  async function loadInfo() {
    try {
      const r = await api('/api/health');
      if (r.ok) info.replaceChildren(...[['Состояние', 'подключено'], ['СУБД', r.db.version.split(' on ')[0]], ['База', r.db.db_name], ['Роль', r.db.db_user], ['Задержка', r.db.latency_ms + ' мс']].flatMap(([k, v]) => [h('dt', { text: k }), h('dd', { text: v })]));
      else info.replaceChildren(h('dt', { text: 'Состояние' }), h('dd', { text: 'нет связи: ' + r.error.message }));
    } catch (e) { info.replaceChildren(h('dt', { text: 'Состояние' }), h('dd', { text: e.message })); }
  }
  async function loadEvents() {
    try {
      const ev = await api('/api/diagnostics/events');
      evBody.replaceChildren(...(ev.length ? ev.map(e => h('tr', null, h('td', { text: e.time.slice(11) }), h('td', { text: e.level }), h('td', { text: e.operation }), h('td', { text: e.message }), h('td', { text: e.sqlState || '' })))
        : [h('tr', null, h('td', { colspan: 5, class: 'empty', text: 'Событий нет: повторов и ошибок не было' }))]));
    } catch (e) { /* журнал необязателен */ }
  }

  function resultBox(r) {
    const box = h('div', { class: 'res ' + r.outcome });
    if (r.outcome === 'error') {
      box.append(h('div', null, h('b', { text: 'Ошибка: ' }), `SQLState ${r.sql_state || '—'} → ${r.error_kind}`), h('div', { text: 'Сообщение пользователю: «' + r.message + '»' }),
        r.detail ? h('div', { class: 'muted', text: 'Сообщение СУБД: ' + r.detail }) : null, r.retry ? h('div', { text: 'Политика: ' + r.retry }) : null);
    } else box.append(h('div', { text: r.message }));
    box.append(h('div', { class: 'muted', text: `Ожидалось: ${r.expected} · ${r.elapsed_ms} мс` }));
    return box;
  }
  async function loadLab() {
    try {
      const cases = await api('/api/diagnostics/lab');
      const names = { syntax: 'синтаксическая', logic: 'логическая', runtime: 'времени выполнения', retry: 'повторные попытки' };
      labBox.replaceChildren(...cases.map(cs => {
        const slot = h('div');
        const btn = h('button', { class: 'btn alt sm', type: 'button', text: 'Выполнить', onclick: async () => {
          btn.disabled = true; btn.textContent = 'Выполняется…';
          try { slot.replaceChildren(resultBox(await api('/api/diagnostics/lab/' + cs.id, { method: 'POST', body: {} }))); } catch (e) { fail(e); }
          btn.disabled = false; btn.textContent = 'Выполнить'; loadEvents();
        } });
        return h('div', { class: 'labcase' }, h('div', null, h('span', { class: 'tag ' + cs.type, text: names[cs.type] }), h('b', { text: cs.id + '. ' + cs.title }), h('div', { class: 'section-gap', style: 'margin-top:6px' }, h('code', { text: cs.sql }))), btn, slot);
      }));
    } catch (e) { labBox.replaceChildren(h('p', { class: 'empty', text: e.message })); }
  }

  let lastRows = [];
  async function runTests(suite, btn) {
    btn.disabled = true; const old = btn.textContent; btn.textContent = 'Выполняется…';
    try {
      const r = await api('/api/diagnostics/tests/' + suite, { method: 'POST', body: {} });
      lastRows = r.results;
      const cnt = s => r.results.filter(x => x.status === s).length;
      testBox.replaceChildren(
        h('div', { class: 'sum', text: `Всего: ${r.results.length} · PASS: ${cnt('PASS')} · FAIL: ${cnt('FAIL')} · MANUAL: ${cnt('MANUAL')} · роль с правом DELETE: ${r.privileged ? 'да' : 'нет'}` }),
        h('div', { class: 'table-wrap' }, h('table', null,
          h('thead', null, h('tr', null, ['ID', 'Проверка', 'Ожидается', 'Фактически', 'Статус'].map(t => h('th', { text: t })))),
          h('tbody', null, r.results.map(x => h('tr', null, h('td', { text: x.id }), h('td', { text: x.title }), h('td', { text: x.expected }), h('td', { text: x.actual }),
            h('td', { class: 'res-' + x.status.toLowerCase(), text: x.status })))))),
        h('div', { class: 'section-gap' }, h('button', { class: 'btn alt sm', type: 'button', text: 'Скопировать как CSV', onclick: () => {
          const esc = v => '"' + String(v).replace(/"/g, '""') + '"';
          navigator.clipboard.writeText(['ID;Проверка;Ожидается;Фактически;Статус', ...lastRows.map(x => [x.id, x.title, x.expected, x.actual, x.status].map(esc).join(';'))].join('\n')).then(() => toast('Таблица скопирована', 'ok'));
        } })));
    } catch (e) { fail(e); }
    btn.disabled = false; btn.textContent = old; loadEvents();
  }
  const bF = h('button', { class: 'btn', type: 'button', text: 'Функциональные (TC-01…TC-20)', onclick: () => runTests('functional', bF) });
  const bR = h('button', { class: 'btn', type: 'button', text: 'Устойчивость к сбоям (RC-01…RC-10)', onclick: () => runTests('resilience', bR) });

  main.replaceChildren(
    h('div', { class: 'head' }, h('div', null, h('h1', { text: 'Диагностика' }), h('p', { text: 'Состояние подключения, журнал повторных попыток, безопасная проверка ожидаемых ошибок и автоматический прогон тест-кейсов. Данные в БД не меняются: все проверки откатываются.' }))),
    h('div', { class: 'diag' },
      h('div', null,
        h('div', { class: 'card' }, h('h3', { text: 'Связь с PostgreSQL' }), h('div', { class: 'section-gap', style: 'margin-top:12px' }, info)),
        h('div', { class: 'card section-gap' }, h('div', { class: 'head', style: 'margin:0 0 10px' }, h('h3', { text: 'Журнал модуля' }),
          h('button', { class: 'btn alt sm', type: 'button', text: 'Очистить', onclick: async () => { await api('/api/diagnostics/events/clear', { method: 'POST', body: {} }); loadEvents(); } })),
          h('div', { style: 'overflow:auto;max-height:340px' }, h('table', null, h('thead', null, h('tr', null, ['Время', 'Ур.', 'Операция', 'Событие', 'SQLState'].map(t => h('th', { text: t })))), evBody)))),
      h('div', null,
        h('div', { class: 'card' }, h('h2', { text: 'Лаборатория ошибок' }), h('p', { class: 'muted', text: 'Каждый сценарий выполняется в транзакции с откатом.' }), labBox),
        h('div', { class: 'card section-gap' }, h('h2', { text: 'Автотесты' }), h('p', { class: 'muted', text: 'Результаты переносятся в таблицы 9 и 10 отчёта. Нужна БД в исходном состоянии (из дампа).' }), h('div', { class: 'actions' }, bF, bR), h('div', { class: 'section-gap', style: 'margin-top:16px' }, testBox)))));
  await Promise.all([loadInfo(), loadEvents(), loadLab()]);
}

// ---------- маршрутизация ----------
const routes = [
  [/^#\/?$/, 'afisha', () => pageAfisha()],
  [/^#\/concert\/(\d+)$/, 'afisha', m => pageConcert(m[1])],
  [/^#\/bookings$/, 'bookings', () => pageBookings()],
  [/^#\/clients$/, 'clients', () => pageClients()],
  [/^#\/report$/, 'report', () => pageReport()],
  [/^#\/diagnostics$/, 'diagnostics', () => pageDiagnostics()]
];
async function route() {
  const hash = location.hash || '#/';
  for (const link of document.querySelectorAll('#nav a')) link.classList.remove('on');
  for (const [re, name, fn] of routes) {
    const m = hash.match(re);
    if (!m) continue;
    const link = $(`#nav a[data-route="${name}"]`);
    if (link) link.classList.add('on');
    try { await fn(m); hideBanner(); } catch (e) {
      fail(e);
      main.replaceChildren(h('div', { class: 'card' }, h('h2', { text: 'Не удалось загрузить страницу' }), h('p', { text: e.message }),
        h('button', { class: 'btn', type: 'button', text: 'Повторить', onclick: route })));
    }
    window.scrollTo(0, 0);
    return;
  }
  main.replaceChildren(h('div', { class: 'card' }, h('h2', { text: 'Страница не найдена' }), h('a', { href: '#/', text: 'На афишу' })));
}
window.addEventListener('hashchange', route);
route();
checkHealth();
setInterval(checkHealth, 20000);
