(function () {
  if (window.__qpw || !window.QPW || !/^https?:$/.test(location.protocol)) return;
  window.__qpw = 1;
  var vis = function (el) { var r = el.getBoundingClientRect(), cs = getComputedStyle(el); return r.width > 2 && r.height > 2 && cs.visibility !== 'hidden' && cs.display !== 'none'; };
  var pwFields = function (root) { return [].slice.call((root || document).querySelectorAll('input[type="password"]')).filter(vis); };
  var userFieldFor = function (pw) {
    var scope = pw.form || document, best = null, first = null;
    [].slice.call(scope.querySelectorAll('input')).filter(function (i) { return /^(text|email|tel|)$/i.test(i.type || '') && vis(i) && !/search|captcha|otp|code/i.test(i.name + ' ' + i.id + ' ' + i.autocomplete); }).forEach(function (c) {
      if (!first) first = c;
      if (c.compareDocumentPosition(pw) & Node.DOCUMENT_POSITION_FOLLOWING) best = c;
    });
    return best || first;
  };
  var LU = '__q_lastuser';
  var remember = function (v) { try { if (v && /^\S{2,200}$/.test(v)) sessionStorage.setItem(LU, v); } catch (e) {} };
  var lastUser = function () { try { return sessionStorage.getItem(LU) || ''; } catch (e) { return ''; } };
  var lastSent = '';
  var capture = function () {
    var pws = pwFields().filter(function (f) { return f.value; });
    if (!pws.length) {
      var e = [].slice.call(document.querySelectorAll('input[type="email"],input[autocomplete*="username"],input[name*="user" i],input[name*="email" i],input[id*="email" i],input[id*="user" i]')).filter(function (i) { return vis(i) && i.value; })[0];
      if (e) remember(e.value.trim());
      return;
    }
    var pw = pws.filter(function (f) { return /new-password/.test(f.autocomplete); })[0] || pws[0];
    var uf = userFieldFor(pw);
    var user = ((uf && uf.value) || lastUser() || '').trim();
    var key = location.origin + '|' + user + '|' + pw.value;
    if (key === lastSent) return;
    lastSent = key; setTimeout(function () { if (lastSent === key) lastSent = ''; }, 4000);
    try { QPW.submit(JSON.stringify({ origin: location.origin, user: user, pw: pw.value })); } catch (e) {}
  };
  addEventListener('submit', capture, true);
  addEventListener('keydown', function (e) { if (e.key === 'Enter' && e.target && e.target.tagName === 'INPUT') capture(); }, true);
  addEventListener('click', function (e) { var b = e.target && e.target.closest && e.target.closest('button,input[type="submit"],input[type="button"],[role="button"],a'); if (b) capture(); }, true);

  var filling = false;
  var setVal = function (el, v) {
    filling = true; setTimeout(function () { filling = false; }, 400);
    var d = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value');
    el.focus(); if (d && d.set) d.set.call(el, v); else el.value = v;
    el.dispatchEvent(new Event('input', { bubbles: true })); el.dispatchEvent(new Event('change', { bubbles: true }));
  };
  var target = null;
  window.__qpwFill = function (user, pw) {
    var from = target; if (!from || !document.contains(from)) return;
    var p = from.type === 'password' ? from : pwFields(from.form || document)[0];
    var uf = p ? userFieldFor(p) : (from.type !== 'password' ? from : null);
    if (uf && user) setVal(uf, user);
    if (p) setVal(p, pw);
  };
  var isLogin = function (el) { return el && el.tagName === 'INPUT' && (el.type === 'password' || (/^(text|email|tel|)$/i.test(el.type || '') && (/user|email|login|mail|konto|brugernavn/i.test(el.name + ' ' + el.id + ' ' + el.autocomplete + ' ' + el.placeholder) || pwFields(el.form || document).length > 0))); };
  addEventListener('focusin', function (e) { if (!filling && isLogin(e.target) && !e.target.value) { target = e.target; try { QPW.focus(); } catch (x) {} } }, true);
})();
