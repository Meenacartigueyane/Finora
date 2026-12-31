const $ = s => document.querySelector(s);
const money = n => new Intl.NumberFormat('en-IN', {style: 'currency', currency: 'INR'}).format(n);
const esc = s => String(s).replace(/[&<>"']/g, c => `&#${c.charCodeAt(0)};`);
const today = () => new Date().toLocaleDateString('en-CA');
const form = $('#form'), filters = $('#filters'), budgetForm = $('#budgetForm'), reportForm = $('#reportForm');
let categories = {}, rows = [], alertItems = [], editId = null, editBudgetId = null, charts = {}, seq = 0;

async function api(path, method = 'GET', body) {
  const res = await fetch('/api/' + path, {
    method,
    credentials: 'same-origin',
    headers: {'Content-Type': 'application/json'},
    body: body && JSON.stringify(body)
  });
  if (res.status === 401) {
    location.replace('/login.html');
    throw new Error('Session expired. Please log in again.');
  }
  const data = await res.json().catch(() => ({}));
  if (!res.ok) throw new Error(data.message || data.title || 'Request failed.');
  return data;
}
const options = list => list.map(c => `<option>${c}</option>`).join('');
function toast(msg) {
  $('#toast').textContent = msg;
  $('#toast').classList.add('show');
  setTimeout(() => $('#toast').classList.remove('show'), 3000);
}
const view = () => ['income', 'expenses', 'transactions', 'reports'].includes(location.hash.slice(1)) ? location.hash.slice(1) : 'dashboard';

function formatMonth(ym) {
  const [y, m] = String(ym || '').split('-').map(Number);
  if (!y || !m) return ym || '';
  return new Date(y, m - 1, 1).toLocaleDateString('en-IN', {month: 'short', year: 'numeric'});
}
const statusLabel = s => s === 'EXCEEDED' ? 'Over budget' : s === 'WARNING' ? 'Near limit' : 'On track';

function renderAlerts(data) {
  alertItems = data.items || [];
  $('#alertsMonth').textContent = formatMonth(data.month);
  const summaryPill = $('#alertsSummary');
  if (!alertItems.length) {
    summaryPill.hidden = true;
  } else if (data.exceededCount > 0 || data.warningCount > 0) {
    const parts = [];
    if (data.exceededCount > 0) parts.push(`${data.exceededCount} exceeded`);
    if (data.warningCount > 0) parts.push(`${data.warningCount} near limit`);
    summaryPill.textContent = parts.join(' · ');
    summaryPill.className = 'pill ' + (data.exceededCount > 0 ? 'EXCEEDED' : 'WARNING');
    summaryPill.hidden = false;
  } else {
    summaryPill.textContent = 'All on track';
    summaryPill.className = 'pill SAFE';
    summaryPill.hidden = false;
  }

  const active = alertItems.filter(b => b.status === 'EXCEEDED' || b.status === 'WARNING');
  $('#alertBanners').innerHTML = active.map(b => {
    const pct = Number(b.percentUsed).toFixed(1).replace(/\.0$/, '');
    const text = b.status === 'EXCEEDED'
      ? `Warning: ${esc(b.category)} budget exceeded! Spent ${money(b.spent)} of ${money(b.monthlyLimit)} (${pct}% used, over by ${money(Math.abs(b.remaining))}).`
      : `Alert: ${esc(b.category)} has reached ${pct}% of its ${money(b.monthlyLimit)} monthly budget (${money(b.remaining)} remaining).`;
    return `<div class="alert-banner ${b.status}" role="alert">${text}</div>`;
  }).join('');

  $('#budgetsList').innerHTML = alertItems.map(b => {
    const pct = Number(b.percentUsed);
    const pctText = pct.toFixed(1).replace(/\.0$/, '');
    const barWidth = Math.min(100, Math.max(0, pct));
    const remClass = b.status === 'EXCEEDED' ? 'EXCEEDED' : b.status === 'WARNING' ? 'WARNING' : '';
    const remText = Number(b.remaining) < 0 ? `${money(b.remaining)}` : money(b.remaining);
    return `<div class="budget-card ${b.status}">
      <div class="row"><strong>${esc(b.category)}</strong><span class="pill ${b.status}">${statusLabel(b.status)}</span></div>
      <div class="bar"><i class="${b.status}" style="width:${barWidth}%"></i></div>
      <div class="budget-stats">
        <div>Budget<strong>${money(b.monthlyLimit)}</strong></div>
        <div>Spent<strong>${money(b.spent)}</strong></div>
        <div>Remaining<strong class="${remClass}">${remText}</strong></div>
      </div>
      <div class="budget-foot">
        <span>${pctText}% used this month</span>
        <div class="budget-actions"><button type="button" data-edit-budget="${b.id}">Edit</button><button type="button" data-del-budget="${b.id}">Delete</button></div>
      </div>
    </div>`;
  }).join('') || '<p class="budget-empty">No category budgets set yet. Click "Set budget" to track monthly limits and get alerts at 80% and 100%.</p>';
}

async function render() {
  const v = view(), run = ++seq;
  document.querySelectorAll('nav a').forEach(a => a.classList.toggle('on', a.hash === '#' + v));
  $('#title').textContent = v[0].toUpperCase() + v.slice(1);
  $('#cards').hidden = v !== 'dashboard';
  $('#downloadPdf').hidden = v !== 'reports';
  $('#alertsPanel').hidden = !['dashboard', 'expenses'].includes(v);
  $('#filters').hidden = v !== 'transactions';
  $('#charts').hidden = !['dashboard', 'reports'].includes(v);
  $('#breakdown').hidden = !['expenses', 'reports'].includes(v);
  $('#history').hidden = v === 'reports';
  $('#month').hidden = v !== 'reports';
  $('#histTitle').textContent = v === 'dashboard' ? 'Recent transactions' : 'History';

  const query = new URLSearchParams(v === 'transactions' ? new FormData(filters) :
    v === 'income' ? {type: 'INCOME'} : v === 'expenses' ? {type: 'EXPENSE'} : {});
  const month = v === 'reports' ? $('#month').value : '';
  try {
    const [list, s, alerts] = await Promise.all([api('transactions?' + query), api('summary?month=' + month), api('alerts')]);
    if (run !== seq) return;
    rows = list;
    const balance = s.totals.income - s.totals.expense;
    $('#cards').innerHTML = [['Total balance', balance], ['Total income', s.totals.income], ['Total expenses', s.totals.expense],
      ['Saved this month', s.current.income - s.current.expense]]
      .map(([label, n]) => `<div class="card"><span>${label}</span><strong>${money(n)}</strong></div>`).join('');
    renderAlerts(alerts);
    const shown = v === 'dashboard' ? rows.slice(0, 5) : rows;
    $('#rows').innerHTML = shown.map(t => `<tr><td>${t.date}</td><td>${esc(t.category)}</td><td>${esc(t.note)}</td>
      <td class="${t.type}">${t.type === 'INCOME' ? 'Income' : 'Expense'}</td><td class="${t.type}">${money(t.amount)}</td>
      <td><button data-edit="${t.id}">Edit</button> <button data-del="${t.id}">Delete</button></td></tr>`).join('')
      || '<tr><td colspan="6">No transactions found. Add one, or clear your filters.</td></tr>';
    const spent = s.categories.reduce((a, c) => a + Number(c.total), 0);
    $('#cats').innerHTML = s.categories.map(c => `<div class="cat"><div class="row"><span>${esc(c.category)} (${c.count})</span>
      <b>${money(c.total)}, ${Math.round(c.total / spent * 100)}%</b></div><div class="bar"><i style="width:${c.total / spent * 100}%"></i></div></div>`).join('')
      || '<p>No expenses recorded yet.</p>';
    if (!$('#charts').hidden) draw(s);
  } catch (e) { toast(e.message); }
}

function draw(s) {
  if (!window.Chart) return toast('Charts need an internet connection.');
  const make = (id, config) => { charts[id]?.destroy(); charts[id] = new Chart($('#' + id), config); };
  const opts = () => ({maintainAspectRatio: false, plugins: {legend: {position: "bottom"}}});
  make('bar', {type: 'bar', options: opts(), data: {labels: s.monthly.map(m => m.month), datasets: [
    {label: 'Income', data: s.monthly.map(m => m.income), backgroundColor: '#8b6fe0', borderRadius: 8},
    {label: 'Expenses', data: s.monthly.map(m => m.expense), backgroundColor: '#e7a8c8', borderRadius: 8}]}});
  make('pie', {type: 'doughnut', options: opts(), data: {labels: s.categories.map(c => c.category), datasets: [
    {data: s.categories.map(c => c.total), backgroundColor: ['#7658d6', '#b9a5ee', '#e7a8c8', '#8fbfe8', '#9fd8c3', '#f3cf8e', '#f0a39a', '#b8b5c6']}]}});
}

function fillCategories(selected) {
  form.category.innerHTML = options(categories[form.type.value] || []);
  if (selected) form.category.value = selected;
}
function open(t) {
  editId = t?.id ?? null;
  form.reset();
  $('#error').textContent = '';
  $('#formTitle').textContent = t ? 'Edit transaction' : 'Add transaction';
  form.type.value = t?.type ?? (view() === 'income' ? 'INCOME' : 'EXPENSE');
  fillCategories(t?.category);
  form.amount.value = t?.amount ?? '';
  form.date.value = t?.date ?? today();
  form.note.value = t?.note ?? '';
  $('#dialog').showModal();
}

function openBudget(b) {
  editBudgetId = b?.id ?? null;
  budgetForm.reset();
  $('#budgetError').textContent = '';
  $('#budgetFormTitle').textContent = b ? 'Edit category budget' : 'Set category budget';
  const expenseCats = categories.EXPENSE || [];
  budgetForm.category.innerHTML = options(expenseCats);
  if (b) {
    budgetForm.category.value = b.category;
    budgetForm.monthlyLimit.value = b.monthlyLimit;
  } else {
    const used = new Set(alertItems.map(i => i.category));
    const firstUnused = expenseCats.find(c => !used.has(c));
    if (firstUnused) budgetForm.category.value = firstUnused;
  }
  $('#budgetDialog').showModal();
}

const MONTH_NAMES = ['January', 'February', 'March', 'April', 'May', 'June',
  'July', 'August', 'September', 'October', 'November', 'December'];

function openReportDialog() {
  const now = new Date();
  const currentYear = now.getFullYear();
  const fallbackMonth = String(now.getMonth() + 1).padStart(2, '0');
  const picked = $('#month').value ? $('#month').value.split('-') : [String(currentYear), fallbackMonth];
  const selectedYear = Number(picked[0]) || currentYear;
  const selectedMonth = picked[1] || fallbackMonth;

  reportForm.month.innerHTML = MONTH_NAMES.map((name, idx) => {
    const val = String(idx + 1).padStart(2, '0');
    return `<option value="${val}">${name}</option>`;
  }).join('');
  const minYear = Math.min(2020, selectedYear);
  const maxYear = Math.max(currentYear + 1, selectedYear);
  let yearHtml = '';
  for (let y = maxYear; y >= minYear; y--) {
    yearHtml += `<option value="${y}">${y}</option>`;
  }
  reportForm.year.innerHTML = yearHtml;
  reportForm.month.value = selectedMonth;
  reportForm.year.value = String(selectedYear);
  $('#reportError').textContent = '';
  $('#reportDialog').showModal();
}

$('#add').onclick = () => open();
$('#cancel').onclick = () => $('#dialog').close();
$('#downloadPdf').onclick = () => openReportDialog();
$('#reportCancel').onclick = () => $('#reportDialog').close();
reportForm.onsubmit = async e => {
  e.preventDefault();
  const btn = $('#reportSubmit');
  const year = reportForm.year.value;
  const month = reportForm.month.value;
  $('#reportError').textContent = '';
  btn.disabled = true;
  btn.textContent = 'Generating...';
  try {
    const res = await fetch(`/api/reports/pdf?year=${encodeURIComponent(year)}&month=${encodeURIComponent(month)}`, {
      credentials: 'same-origin'
    });
    if (res.status === 401) {
      location.replace('/login.html');
      return;
    }
    if (!res.ok) {
      const data = await res.json().catch(() => ({}));
      throw new Error(data.message || 'Failed to generate PDF report.');
    }
    const blob = await res.blob();
    const disposition = res.headers.get('Content-Disposition') || '';
    const match = disposition.match(/filename="([^"]+)"/);
    const filename = match ? match[1] : `finora-report-${year}-${month}.pdf`;
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = filename;
    document.body.appendChild(a);
    a.click();
    a.remove();
    URL.revokeObjectURL(url);
    $('#reportDialog').close();
    toast('PDF report downloaded');
  } catch (err) {
    $('#reportError').textContent = err.message;
  } finally {
    btn.disabled = false;
    btn.textContent = 'Download PDF';
  }
};
$('#addBudget').onclick = () => openBudget();
$('#budgetCancel').onclick = () => $('#budgetDialog').close();
budgetForm.onsubmit = async e => {
  e.preventDefault();
  try {
    await api('budgets' + (editBudgetId ? '/' + editBudgetId : ''), editBudgetId ? 'PUT' : 'POST', Object.fromEntries(new FormData(budgetForm)));
    $('#budgetDialog').close();
    toast(editBudgetId ? 'Budget updated' : 'Budget saved');
    render();
  } catch (err) { $('#budgetError').textContent = err.message; }
};
$('#budgetsList').onclick = async e => {
  const {editBudget, delBudget} = e.target.dataset;
  if (editBudget) openBudget(alertItems.find(b => b.id == editBudget));
  if (delBudget && confirm('Delete this category budget?')) {
    try { await api('budgets/' + delBudget, 'DELETE'); toast('Budget deleted'); render(); }
    catch (err) { toast(err.message); }
  }
};
form.type.onchange = () => fillCategories();
form.onsubmit = async e => {
  e.preventDefault();
  try {
    await api('transactions' + (editId ? '/' + editId : ''), editId ? 'PUT' : 'POST', Object.fromEntries(new FormData(form)));
    $('#dialog').close();
    toast('Transaction saved');
    render();
  } catch (err) { $('#error').textContent = err.message; }
};
$('#rows').onclick = async e => {
  const {edit, del} = e.target.dataset;
  if (edit) open(rows.find(t => t.id == edit));
  if (del && confirm('Delete this transaction?')) {
    try { await api('transactions/' + del, 'DELETE'); toast('Transaction deleted'); render(); }
    catch (err) { toast(err.message); }
  }
};
$('#logoutBtn').onclick = async () => {
  try {
    await fetch('/api/auth/logout', {method: 'POST', credentials: 'same-origin'});
  } finally {
    location.replace('/login.html');
  }
};
filters.oninput = render;
filters.onreset = () => setTimeout(render);
filters.onsubmit = e => e.preventDefault();
$('#month').onchange = render;
window.onhashchange = render;

(async () => {
  try {
    const authRes = await fetch('/api/auth/me', {credentials: 'same-origin'});
    if (!authRes.ok) {
      location.replace('/login.html');
      return;
    }
    const {user} = await authRes.json();
    $('#userName').textContent = user.name;
    $('#userEmail').textContent = user.email;
    document.body.classList.remove('auth-pending');
  } catch (e) {
    location.replace('/login.html');
    return;
  }
  window.lucide?.createIcons();
  try { categories = await api('categories'); } catch (e) { toast(e.message); }
  filters.category.innerHTML = '<option value="">All categories</option>' + options([...new Set(Object.values(categories).flat())]);
  render();
})();
