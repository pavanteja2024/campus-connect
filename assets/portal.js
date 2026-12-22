// Runs inside the portal page about every 0.7 s. Each call looks at the screen, does ONE step, reports it.
// attempt: 1 or 2 = which login attempt this is, 0 = do not log in any more
(function (user, pass, attempt) {
  var cc = window.__cc || (window.__cc = { fills: 0, terms: 0, sent: 0, agree: 0, born: Date.now() });
  var realTap = false;

  function visible(el) {
    if (!el || !el.getClientRects().length) return false;
    var s = getComputedStyle(el);
    return s.visibility !== 'hidden' && s.display !== 'none';
  }
  function all(sel) { return Array.prototype.slice.call(document.querySelectorAll(sel)); }
  function label(el) { return (el.innerText || el.value || '').replace(/\s+/g, ' ').trim(); }
  function button(re) {
    return all('button,input[type=submit],input[type=button],a,[role=button],[onclick]')
      .filter(function (e) { return visible(e) && !e.disabled && re.test(label(e)); })[0] || null;
  }
  function setValue(el, v) {
    var d = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value');
    el.focus();
    d.set.call(el, v);
    ['input', 'keyup', 'change'].forEach(function (n) { el.dispatchEvent(new Event(n, { bubbles: true })); });
    el.blur();
  }
  function out(state, info, el) {
    var o = { state: state, info: info || '' };
    if (el) {
      el.scrollIntoView({ block: 'center' });
      var r = el.getBoundingClientRect();
      var k = window.devicePixelRatio * (window.visualViewport ? window.visualViewport.scale : 1);
      // Aim at the left end of a label: the right side can be a link to the terms
      o.x = (r.left + (el.tagName === 'LABEL' ? Math.min(r.width / 2, 8) : r.width / 2)) * k;
      o.y = (r.top + r.height / 2) * k;
    }
    return JSON.stringify(o);
  }
  // Click by script, or hand back the position so the app can tap it
  function press(state, info, el) {
    if (realTap) return out(state, info, el);
    el.click();
    return out(state, info);
  }
  function box(el) {      // styled checkboxes are often hidden, so use the first parent that has a size
    for (var i = 0; el && i < 3; i++, el = el.parentElement) {
      if (el.getBoundingClientRect().height > 0) return el.getBoundingClientRect();
    }
    return null;          // belongs to a hidden tab
  }
  function labelOf(c) {
    var l = (c.labels && c.labels[0]) || c.closest('label');
    return l || null;
  }
  function termsBox() {
    var boxes = all('input[type=checkbox]').filter(function (c) {
      return !(labelOf(c) && /show/i.test(label(labelOf(c)))) && !/show/i.test(c.id + c.name);
    });
    var byLabel = boxes.filter(function (c) { return labelOf(c) && /agree/i.test(label(labelOf(c))) && box(c); });
    byLabel = byLabel.filter(function (c) { return visible(labelOf(c)); });
    if (byLabel.length) return byLabel[0];
    // No proper label: take the checkbox on the same line as the words "I agree"
    var words = all('*').filter(function (e) { return visible(e) && /agree/i.test(label(e)); }).pop();
    if (!words) return null;
    var w = words.getBoundingClientRect(), best = null, gap = 40;
    boxes.forEach(function (c) {
      var r = box(c);
      if (!r) return;
      var d = Math.abs(r.top + r.height / 2 - w.top - Math.min(w.height, 30) / 2);
      if (d < gap) { gap = d; best = c; }
    });
    return best;
  }
  function pageMessage() {
    var m = all('[class*=err i],[id*=err i],[class*=alert i],[class*=msg i],[id*=msg i],[class*=warn i],[class*=toast i],[class*=modal i]')
      .filter(visible).map(label).filter(function (t) { return t && t.length < 200 && !/forgot password/i.test(t); });
    return m[0] || '';
  }

  var text = document.body ? document.body.innerText.replace(/\s+/g, ' ') : '';

  if (button(/^log\s?out\b/i) || /you are now connected/i.test(text)) return out('connected');

  // Plan page: read the data left, then press Continue
  var go = button(/^continue$/i);
  if (go && /current plans?/i.test(text)) {
    var left = text.match(/([\d.]+\s*[KMGT]B)\s*remaining/i);
    var exp = text.match(/expires?\s*on\s*:?\s*([\d\/-]+)/i);
    var info = (left ? left[1] + ' left' : '') + (exp ? ', plan ends ' + exp[1] : '');
    if (cc.go && Date.now() - cc.go < 6000) return out('plan', info);
    // First press by script; if the page is still here 6 s later, use a real tap
    if (cc.go) realTap = true;
    cc.go = Date.now();
    return press('plan', info, go);
  }

  var pw = all('input[type=password]').filter(visible)[0];

  // Login was pressed and the form is hidden: Jio is working on it. Touching the tabs now cancels the login.
  if (!pw && cc.sent && Date.now() - cc.sent < 15000) return out('waiting', pageMessage());
  // The page reloaded after a login: give it a moment to show what comes next
  if (attempt !== 1 && Date.now() - cc.born < 3000) return out('waiting', pageMessage());

  if (pw) {
    var inputs = all('input').filter(visible);
    var id = inputs.slice(0, inputs.indexOf(pw)).filter(function (e) {
      return /^(text|email|tel|)$/.test(e.getAttribute('type') || '');
    }).pop();
    var login = button(/^(log\s?in|sign\s?in)$/i);
    if (!id || !login) return out('unknown', 'login form looks different');

    if (attempt !== 1 || cc.sent) {       // something was already submitted: look for Jio's answer
      var bad = text.match(/[^.!]{0,80}\b(invalid|incorrect|wrong|does not match|not registered|locked|blocked|exceeded|maximum|limit reached)\b[^.!]{0,80}/i);
      if (bad) return out('rejected', bad[0].trim());
    }
    // Jio refused to send the login because it did not register the tick, even if the box looks ticked.
    // Close the message, untick, and let the steps below tick it again in a different way.
    if (cc.sent && cc.agree < 4 && /please (agree|accept)/i.test(text)) {
      cc.agree++;
      cc.sent = 0;
      var x = button(/^(\u00d7|x)?\s*(close|ok)?$/i);
      if (x && label(x)) x.click();
      var again = termsBox();
      if (again && again.checked) again.click();
      return out('agree');
    }
    if (cc.sent) {
      var emptied = !pw.value || !id.value;
      if (!emptied || Date.now() - cc.sent < 8000) return out('waiting', pageMessage());
      window.__cc = null;                 // the page cleared itself without logging in
      return out('cleared', pageMessage());
    }
    if (!attempt) return out('stopped', pageMessage());

    // 1. type the details, and check on the next call that they stayed
    if (id.value !== user || pw.value !== pass) {
      if (cc.fills++ > 5) return out('stopped', 'the page keeps clearing the details');
      setValue(id, user);
      setValue(pw, pass);
      return out('filled');
    }
    // 2. tick the terms, and check on the next call that the tick stayed
    var t = termsBox();
    if (t && !t.checked && cc.terms < 9) {
      var l = labelOf(t) || t.parentElement;
      var way = cc.terms++ % 4;           // a different way each time, in case the page ignores one
      if (way === 0) t.click();
      if (way === 1) l.click();
      if (way === 2) {
        realTap = true;
        return press('terms', '', visible(t) && box(t).width > 4 ? t : l);
      }
      if (way === 3) {
        Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'checked').set.call(t, true);
        ['input', 'change'].forEach(function (n) { t.dispatchEvent(new Event(n, { bubbles: true })); });
      }
      return out('terms');
    }
    if (t && !t.checked) return out('stopped', 'the terms box could not be ticked');
    // 3. only now press Login
    cc.sent = Date.now();
    return press('login', 'terms ' + (t ? (t.checked ? 'ticked' : 'NOT ticked') : 'box not found')
      + ', button ' + login.tagName.toLowerCase(), login);
  }

  // The OTP tab is showing: switch to the JioID tab
  var tab = all('a,button,li,div,span,label').filter(function (e) {
    return visible(e) && /^jio\s?id$/i.test(label(e));
  }).pop();
  if (tab) { tab.click(); return out('tab'); }
  return out('unknown');
})
