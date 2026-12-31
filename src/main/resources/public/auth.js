const errorEl = document.querySelector('#authError');
const submitBtn = document.querySelector('#authSubmit');
const loginForm = document.querySelector('#loginForm');
const registerForm = document.querySelector('#registerForm');

function setError(msg) {
  errorEl.textContent = msg || '';
}

function setLoading(loading, idleText, busyText) {
  submitBtn.disabled = loading;
  submitBtn.textContent = loading ? busyText : idleText;
}

async function postJson(url, payload) {
  const res = await fetch(url, {
    method: 'POST',
    credentials: 'same-origin',
    headers: {'Content-Type': 'application/json'},
    body: JSON.stringify(payload)
  });
  const data = await res.json().catch(() => ({}));
  if (!res.ok) {
    throw new Error(data.message || 'Request failed. Please try again.');
  }
  return data;
}

// Redirect already-authenticated users straight to the dashboard.
(async () => {
  try {
    const res = await fetch('/api/auth/me', {credentials: 'same-origin'});
    if (res.ok) {
      location.replace('/');
    }
  } catch (_) {}
})();

if (loginForm) {
  loginForm.onsubmit = async e => {
    e.preventDefault();
    setError('');
    const payload = {
      email: loginForm.email.value.trim(),
      password: loginForm.password.value
    };
    if (!payload.email || !payload.password) {
      return setError('Enter both email and password.');
    }
    setLoading(true, 'Log in', 'Logging in...');
    try {
      await postJson('/api/auth/login', payload);
      location.replace('/');
    } catch (err) {
      setError(err.message);
      setLoading(false, 'Log in', 'Logging in...');
    }
  };
}

if (registerForm) {
  registerForm.onsubmit = async e => {
    e.preventDefault();
    setError('');
    const payload = {
      name: registerForm.name.value.trim(),
      email: registerForm.email.value.trim(),
      password: registerForm.password.value,
      confirmPassword: registerForm.confirmPassword.value
    };
    if (payload.name.length < 2) {
      return setError('Enter a name with at least 2 characters.');
    }
    if (!/^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(payload.email)) {
      return setError('Enter a valid email address.');
    }
    if (payload.password.length < 8) {
      return setError('Password must be at least 8 characters long.');
    }
    if (payload.password !== payload.confirmPassword) {
      return setError('Passwords do not match.');
    }
    setLoading(true, 'Create account', 'Creating account...');
    try {
      await postJson('/api/auth/register', payload);
      location.replace('/');
    } catch (err) {
      setError(err.message);
      setLoading(false, 'Create account', 'Creating account...');
    }
  };
}
