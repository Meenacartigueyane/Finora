const $ = s => document.querySelector(s);
const money = n => new Intl.NumberFormat('en-IN', {style: 'currency', currency: 'INR'}).format(Number(n) || 0);
const esc = s => String(s ?? '').replace(/[&<>"']/g, c => `&#${c.charCodeAt(0)};`);

function toast(msg) {
  const el = $('#toast');
  if (!el) return;
  el.textContent = msg;
  el.classList.add('show');
  setTimeout(() => el.classList.remove('show'), 3200);
}

function formatDateTime(ts) {
  if (!ts) return '-';
  const normalized = String(ts).replace(' ', 'T');
  const d = new Date(normalized);
  if (Number.isNaN(d.getTime())) return String(ts);
  return d.toLocaleDateString('en-IN', {day: '2-digit', month: 'short', year: 'numeric'});
}

function formatMonth(ym) {
  const [y, m] = String(ym || '').split('-').map(Number);
  if (!y || !m) return ym || '-';
  return new Date(y, m - 1, 1).toLocaleDateString('en-IN', {month: 'short', year: 'numeric'});
}

const budgetStatusLabel = s => s === 'EXCEEDED' ? 'Over budget' : s === 'WARNING' ? 'Near limit' : 'On track';

async function adminApi(path, method = 'GET', body) {
  const res = await fetch('/api/admin/' + path, {
    method,
    credentials: 'same-origin',
    headers: {'Content-Type': 'application/json'},
    body: body ? JSON.stringify(body) : undefined
  });
  if (res.status === 401 || res.status === 403) {
    location.replace('/admin-login.html');
    throw new Error('Admin session expired. Please log in again.');
  }
  const data = await res.json().catch(() => ({}));
  if (!res.ok) {
    throw new Error(data.message || 'Request failed.');
  }
  return data;
}

// ---------- Admin Login Page ----------
const loginForm = $('#adminLoginForm');
if (loginForm) {
  const errorEl = $('#adminAuthError');
  const submitBtn = $('#adminAuthSubmit');

  (async () => {
    try {
      const res = await fetch('/api/admin/auth/me', {credentials: 'same-origin'});
      if (res.ok) {
        location.replace('/admin-dashboard.html');
      }
    } catch (_) {}
  })();

  loginForm.onsubmit = async e => {
    e.preventDefault();
    errorEl.textContent = '';
    const email = loginForm.email.value.trim();
    const password = loginForm.password.value;
    if (!email || !password) {
      errorEl.textContent = 'Enter both admin email and password.';
      return;
    }
    submitBtn.disabled = true;
    submitBtn.textContent = 'Signing in...';
    try {
      const res = await fetch('/api/admin/auth/login', {
        method: 'POST',
        credentials: 'same-origin',
        headers: {'Content-Type': 'application/json'},
        body: JSON.stringify({email, password})
      });
      const data = await res.json().catch(() => ({}));
      if (!res.ok) {
        throw new Error(data.message || 'Invalid admin credentials.');
      }
      location.replace('/admin-dashboard.html');
    } catch (err) {
      errorEl.textContent = err.message;
      submitBtn.disabled = false;
      submitBtn.textContent = 'Log in to Admin Portal';
    }
  };
}

// ---------- Admin Dashboard Page ----------
if (document.body.dataset.page === 'admin-dashboard') {
  let selectedUserId = null;
  let currentDetail = null;
  let currentTxTab = 'all';
  let searchTimer = null;

  const parseView = () => {
    const hash = location.hash.slice(1);
    if (hash.startsWith('user-')) {
      const id = Number(hash.slice(5));
      if (Number.isInteger(id) && id > 0) {
        selectedUserId = id;
        return 'detail';
      }
    }
    if (hash === 'users') return 'users';
    return 'overview';
  };

  function statusBadge(active) {
    return `<span class="status-pill ${active ? 'active' : 'inactive'}">${active ? 'Active' : 'Deactivated'}</span>`;
  }

  function renderStats(stats) {
    const netClass = Number(stats.netBalance) < 0 ? 'EXPENSE' : 'INCOME';
    $('#statsPrimary').innerHTML = `
      <div class="admin-card hero"><span>Total Registered Users</span><strong>${esc(stats.totalUsers)}</strong></div>
      <div class="admin-card"><span>Active Users</span><strong class="INCOME">${esc(stats.activeUsers)}</strong></div>
      <div class="admin-card"><span>Deactivated Users</span><strong class="EXPENSE">${esc(stats.deactivatedUsers)}</strong></div>
      <div class="admin-card"><span>Total Transactions</span><strong>${esc(stats.totalTransactions)}</strong></div>
    `;
    $('#statsSecondary').innerHTML = `
      <div class="admin-card"><span>Total Income (All Users)</span><strong class="INCOME">${money(stats.totalIncome)}</strong></div>
      <div class="admin-card"><span>Total Expenses (All Users)</span><strong class="EXPENSE">${money(stats.totalExpenses)}</strong></div>
      <div class="admin-card"><span>Combined Net Balance</span><strong class="${netClass}">${money(stats.netBalance)}</strong></div>
    `;
  }

  function renderRecentUsers(users) {
    const shown = users.slice(0, 6);
    $('#recentUsersRows').innerHTML = shown.map(u => `
      <tr>
        <td>#${esc(u.id)}</td>
        <td><strong>${esc(u.name)}</strong></td>
        <td>${esc(u.email)}</td>
        <td>${esc(formatDateTime(u.createdAt))}</td>
        <td class="num">${esc(u.transactionCount)}</td>
        <td>${statusBadge(u.active)}</td>
        <td><button type="button" data-view-user="${esc(u.id)}">View</button></td>
      </tr>
    `).join('') || '<tr><td colspan="7" class="empty-cell">No registered users yet.</td></tr>';
  }

  function renderUsersTable(users) {
    $('#usersRows').innerHTML = users.map(u => `
      <tr>
        <td>#${esc(u.id)}</td>
        <td><strong>${esc(u.name)}</strong></td>
        <td>${esc(u.email)}</td>
        <td>${esc(formatDateTime(u.createdAt))}</td>
        <td class="num">${esc(u.transactionCount)}</td>
        <td class="num INCOME">${money(u.totalIncome)}</td>
        <td class="num EXPENSE">${money(u.totalExpenses)}</td>
        <td>${statusBadge(u.active)}</td>
        <td>
          <div class="table-actions">
            <button type="button" data-view-user="${esc(u.id)}">View</button>
            <button type="button"
              class="${u.active ? 'btn-danger' : 'btn-success'}"
              data-toggle-user="${esc(u.id)}"
              data-next-active="${u.active ? 'false' : 'true'}"
              data-user-name="${esc(u.name)}">
              ${u.active ? 'Deactivate' : 'Activate'}
            </button>
          </div>
        </td>
      </tr>
    `).join('') || '<tr><td colspan="9" class="empty-cell">No users matched your search.</td></tr>';
  }

  function renderDetailTransactions() {
    if (!currentDetail) return;
    const list = currentTxTab === 'income'
      ? currentDetail.incomeTransactions
      : currentTxTab === 'expense'
        ? currentDetail.expenseTransactions
        : currentDetail.transactions;

    document.querySelectorAll('[data-tx-tab]').forEach(btn => {
      btn.classList.toggle('on', btn.dataset.txTab === currentTxTab);
    });

    $('#detailTxRows').innerHTML = (list || []).map(t => `
      <tr>
        <td>${esc(t.date)}</td>
        <td class="${esc(t.type)}"><strong>${t.type === 'INCOME' ? 'Income' : 'Expense'}</strong></td>
        <td>${esc(t.category)}</td>
        <td class="num ${esc(t.type)}">${money(t.amount)}</td>
        <td>${t.note ? esc(t.note) : '<span class="muted-note">-</span>'}</td>
      </tr>
    `).join('') || '<tr><td colspan="5" class="empty-cell">No transactions recorded in this view.</td></tr>';
  }

  function renderUserDetail(detail) {
    currentDetail = detail;
    const u = detail.user;
    const s = detail.summary;

    $('#detailMonth').value = detail.budgetMonth || '';
    $('#detailProfileCard').innerHTML = `
      <div class="profile-head">
        <div>
          <div class="profile-title">
            <h2>${esc(u.name)}</h2>
            ${statusBadge(u.active)}
          </div>
          <div class="profile-meta">
            <span>User ID: <b>#${esc(u.id)}</b></span>
            <span>Email: <b>${esc(u.email)}</b></span>
            <span>Registered: <b>${esc(formatDateTime(u.createdAt))}</b></span>
          </div>
        </div>
        <button type="button"
          class="${u.active ? 'btn-danger' : 'btn-success'}"
          data-toggle-user="${esc(u.id)}"
          data-next-active="${u.active ? 'false' : 'true'}"
          data-user-name="${esc(u.name)}">
          ${u.active ? 'Deactivate Account' : 'Activate Account'}
        </button>
      </div>
    `;

    const balClass = Number(s.balance) < 0 ? 'EXPENSE' : 'INCOME';
    $('#detailSummaryCards').innerHTML = `
      <div class="admin-card"><span>Total Income (${esc(s.incomeCount)} entries)</span><strong class="INCOME">${money(s.totalIncome)}</strong></div>
      <div class="admin-card"><span>Total Expenses (${esc(s.expenseCount)} entries)</span><strong class="EXPENSE">${money(s.totalExpenses)}</strong></div>
      <div class="admin-card"><span>Current Balance</span><strong class="${balClass}">${money(s.balance)}</strong></div>
      <div class="admin-card"><span>Total Transactions</span><strong>${esc(s.transactionCount)}</strong></div>
    `;

    $('#detailMonthlyRows').innerHTML = (detail.monthlySummary || []).map(m => {
      const mBalClass = Number(m.balance) < 0 ? 'EXPENSE' : 'INCOME';
      return `
        <tr>
          <td><strong>${esc(formatMonth(m.month))}</strong></td>
          <td class="num INCOME">${money(m.income)}</td>
          <td class="num EXPENSE">${money(m.expense)}</td>
          <td class="num ${mBalClass}"><strong>${money(m.balance)}</strong></td>
        </tr>
      `;
    }).join('') || '<tr><td colspan="4" class="empty-cell">No monthly activity yet.</td></tr>';

    $('#detailBudgets').innerHTML = (detail.budgets || []).map(b => {
      const pct = Number(b.percentUsed);
      const pctText = pct.toFixed(1).replace(/\.0$/, '');
      const width = Math.min(100, Math.max(0, pct));
      const remClass = b.status === 'EXCEEDED' ? 'EXPENSE' : '';
      return `
        <div class="budget-card ${esc(b.status)}">
          <div class="row">
            <strong>${esc(b.category)}</strong>
            <span class="pill ${esc(b.status)}">${budgetStatusLabel(b.status)}</span>
          </div>
          <div class="bar"><i class="${esc(b.status)}" style="width:${width}%"></i></div>
          <div class="budget-stats">
            <div>Budget<strong>${money(b.monthlyLimit)}</strong></div>
            <div>Spent<strong>${money(b.spent)}</strong></div>
            <div>Remaining<strong class="${remClass}">${money(b.remaining)}</strong></div>
          </div>
          <span class="muted-note">${pctText}% used in ${esc(formatMonth(detail.budgetMonth))}</span>
        </div>
      `;
    }).join('') || '<p class="budget-empty">No category budgets configured by this user.</p>';

    renderDetailTransactions();
  }

  async function loadOverview() {
    const [stats, users] = await Promise.all([
      adminApi('stats'),
      adminApi('users')
    ]);
    renderStats(stats);
    renderRecentUsers(users);
  }

  async function loadUsers() {
    const search = ($('#userSearchInput').value || '').trim();
    const qs = search ? '?search=' + encodeURIComponent(search) : '';
    const users = await adminApi('users' + qs);
    renderUsersTable(users);
  }

  async function loadDetail(userId) {
    const month = $('#detailMonth').value || '';
    const qs = month ? '?month=' + encodeURIComponent(month) : '';
    const detail = await adminApi(`users/${userId}${qs}`);
    renderUserDetail(detail);
  }

  async function render() {
    const v = parseView();
    $('#overviewSection').hidden = v !== 'overview';
    $('#usersSection').hidden = v !== 'users';
    $('#detailSection').hidden = v !== 'detail';
    $('#navUserDetail').hidden = v !== 'detail';

    document.querySelectorAll('aside nav a').forEach(a => {
      const target = a.getAttribute('href');
      const active = (v === 'overview' && target === '#overview')
        || (v === 'users' && target === '#users')
        || (v === 'detail' && target === '#user-detail');
      a.classList.toggle('on', active);
    });

    $('#pageTitle').textContent = v === 'users' ? 'User Management'
      : v === 'detail' ? 'User Financial Monitor'
      : 'Admin Overview';

    try {
      if (v === 'overview') await loadOverview();
      else if (v === 'users') await loadUsers();
      else if (v === 'detail') await loadDetail(selectedUserId);
    } catch (err) {
      toast(err.message);
    }
  }

  async function handleToggleStatus(btn) {
    const userId = btn.dataset.toggleUser;
    const nextActive = btn.dataset.nextActive === 'true';
    const userName = btn.dataset.userName || 'this user';
    const msg = nextActive
      ? `Activate account for ${userName}?`
      : `Deactivate account for ${userName}? Their transactions and budgets will be preserved, and they will be logged out immediately.`;
    if (!confirm(msg)) return;

    btn.disabled = true;
    try {
      const res = await adminApi(`users/${userId}/status`, 'PUT', {active: nextActive});
      toast(res.message || 'Account status updated.');
      await render();
    } catch (err) {
      toast(err.message);
      btn.disabled = false;
    }
  }

  document.body.addEventListener('click', e => {
    const viewBtn = e.target.closest('[data-view-user]');
    if (viewBtn) {
      currentTxTab = 'all';
      location.hash = 'user-' + viewBtn.dataset.viewUser;
      return;
    }
    const toggleBtn = e.target.closest('[data-toggle-user]');
    if (toggleBtn) {
      handleToggleStatus(toggleBtn);
      return;
    }
    const tabBtn = e.target.closest('[data-tx-tab]');
    if (tabBtn) {
      currentTxTab = tabBtn.dataset.txTab;
      renderDetailTransactions();
    }
  });

  $('#backToUsersBtn').onclick = () => { location.hash = 'users'; };
  $('#refreshBtn').onclick = () => render();
  $('#detailMonth').onchange = () => { if (selectedUserId) loadDetail(selectedUserId).catch(e => toast(e.message)); };

  $('#userSearchForm').onsubmit = e => {
    e.preventDefault();
    loadUsers().catch(err => toast(err.message));
  };
  $('#userSearchInput').oninput = () => {
    clearTimeout(searchTimer);
    searchTimer = setTimeout(() => {
      if (parseView() === 'users') {
        loadUsers().catch(err => toast(err.message));
      }
    }, 220);
  };
  $('#clearSearchBtn').onclick = () => {
    $('#userSearchInput').value = '';
    loadUsers().catch(err => toast(err.message));
  };

  $('#adminLogoutBtn').onclick = async () => {
    try {
      await fetch('/api/admin/auth/logout', {method: 'POST', credentials: 'same-origin'});
    } finally {
      location.replace('/admin-login.html');
    }
  };

  window.onhashchange = render;

  (async () => {
    try {
      const authRes = await fetch('/api/admin/auth/me', {credentials: 'same-origin'});
      if (!authRes.ok) {
        location.replace('/admin-login.html');
        return;
      }
      const {admin} = await authRes.json();
      $('#adminName').textContent = admin.name || 'Finora Admin';
      $('#adminEmail').textContent = admin.email || '';
      document.body.classList.remove('auth-pending');
    } catch (_) {
      location.replace('/admin-login.html');
      return;
    }
    window.lucide?.createIcons();
    render();
  })();
}
