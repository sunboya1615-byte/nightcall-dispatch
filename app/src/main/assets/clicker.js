/*
 * 출동 버튼 탐색/클릭 스크립트 (WebView 에 주입됨)
 * 버튼이 <button>, <a>, <input>, role=button, onclick 달린 div, React/Vue 등
 * 어떤 방식으로 만들어졌든 "글자"로 찾아서 위치를 돌려주거나 클릭한다.
 */
(function () {
  if (window.__NC && window.__NC.v === 4) return 'ready';
  var NC = { v: 4 };

  var DIALOG_RE = /modal|dialog|popup|pop-up|layer|sheet|alert|confirm|toast/i;
  var CLOSED_PHRASES = ['마감되었습니다', '(마감됨)', '모집이마감', '종료되었습니다'];

  function norm(s) { return (s || '').replace(/\s+/g, ''); }

  function textOf(el) {
    if (el.tagName === 'INPUT') return el.value || el.getAttribute('aria-label') || '';
    var t = el.innerText;
    if (t == null || t === '') t = el.textContent || '';
    if (!t && el.getAttribute) t = el.getAttribute('aria-label') || el.getAttribute('title') || '';
    return t;
  }

  function styleOf(el) {
    try { return (el.ownerDocument.defaultView || window).getComputedStyle(el); } catch (e) { return null; }
  }

  function isVisible(el) {
    var r = el.getBoundingClientRect();
    if (r.width < 2 || r.height < 2) return false;
    var cur = el;
    for (var i = 0; cur && cur.nodeType === 1 && i < 30; i++) {
      var cs = styleOf(cur);
      if (cs && (cs.display === 'none' || cs.visibility === 'hidden' || parseFloat(cs.opacity) === 0)) return false;
      cur = cur.parentElement;
    }
    return true;
  }

  function isDisabled(el) {
    var cur = el;
    for (var i = 0; cur && cur.nodeType === 1 && i < 4; i++) {
      if (cur.disabled === true) return true;
      if (cur.getAttribute && cur.getAttribute('aria-disabled') === 'true') return true;
      var cls = typeof cur.className === 'string' ? cur.className : '';
      if (/(^|[\s_-])disabled?($|[\s_-])/i.test(cls) || /is-disabled/i.test(cls)) return true;
      cur = cur.parentElement;
    }
    var cs = styleOf(el);
    return !!(cs && cs.pointerEvents === 'none');
  }

  function isSemanticClickable(el) {
    var tag = el.tagName;
    if (tag === 'BUTTON' || tag === 'A' || tag === 'INPUT' || tag === 'SUMMARY' || tag === 'LABEL') return true;
    var role = el.getAttribute && el.getAttribute('role');
    if (role === 'button' || role === 'link' || role === 'menuitem' || role === 'tab') return true;
    if (typeof el.onclick === 'function') return true;
    if (el.hasAttribute && (el.hasAttribute('onclick') || el.hasAttribute('ng-click') ||
        el.hasAttribute('v-on:click') || el.hasAttribute('@click') || el.hasAttribute('data-action'))) return true;
    return false;
  }

  /* 글자가 들어있는 요소에서 실제로 눌러야 할 요소(버튼)를 찾는다 */
  function clickTarget(el, wanted) {
    var cur = el;
    for (var i = 0; cur && cur.nodeType === 1 && i < 8; i++) {
      if (isSemanticClickable(cur)) return cur;
      cur = cur.parentElement;
    }
    // 의미상 버튼이 없으면 cursor:pointer 인 가장 바깥 요소 (글자가 크게 늘어나지 않는 범위)
    var best = el; cur = el.parentElement;
    for (var j = 0; cur && cur.nodeType === 1 && j < 6; j++) {
      var cs = styleOf(cur);
      if (!cs || cs.cursor !== 'pointer') break;
      if (norm(textOf(cur)).length > wanted.length + 12) break;
      best = cur; cur = cur.parentElement;
    }
    return best;
  }

  function inDialog(el) {
    var cur = el;
    for (var i = 0; cur && cur.nodeType === 1 && i < 25; i++) {
      var role = cur.getAttribute && cur.getAttribute('role');
      if (role === 'dialog' || role === 'alertdialog') return true;
      if (cur.getAttribute && cur.getAttribute('aria-modal') === 'true') return true;
      if (cur.tagName === 'DIALOG') return true;
      var idc = (cur.id || '') + ' ' + (typeof cur.className === 'string' ? cur.className : '');
      if (DIALOG_RE.test(idc)) return true;
      var cs = styleOf(cur);
      if (cs && cs.position === 'fixed') return true;
      cur = cur.parentElement;
    }
    return false;
  }

  /* 문서(+같은 출처 iframe, open shadow root) 안의 모든 요소를 offset 과 함께 순회 */
  function walk(root, ox, oy, cb, depth) {
    if (!root || depth > 4) return;
    var all = root.querySelectorAll('*');
    for (var i = 0; i < all.length; i++) {
      var el = all[i];
      cb(el, ox, oy);
      if (el.shadowRoot) walk(el.shadowRoot, ox, oy, cb, depth + 1);
      if (el.tagName === 'IFRAME' || el.tagName === 'FRAME') {
        try {
          var d = el.contentDocument;
          if (d) { var r = el.getBoundingClientRect(); walk(d, ox + r.left, oy + r.top, cb, depth + 1); }
        } catch (e) { /* cross-origin */ }
      }
    }
  }

  function search(kind, cfg) {
    var targets = (kind === 'confirm' ? cfg.confirm : cfg.targets).map(norm).filter(Boolean);
    var excludes = (cfg.exclude || []).map(norm).filter(Boolean);
    var best = null;
    walk(document, 0, 0, function (el, ox, oy) {
      var tag = el.tagName;
      if (tag === 'SCRIPT' || tag === 'STYLE' || tag === 'HTML' || tag === 'BODY' || tag === 'HEAD') return;
      var t = norm(textOf(el));
      if (!t || t.length > 40) return;
      for (var k = 0; k < targets.length; k++) {
        var w = targets[k];
        var exact = t === w;
        if (kind === 'confirm' && !exact) {
          // "네, 출동합니다" / "[확인]" 은 허용, "예약"·"네이버"·"아니오"·"취소" 는 제외
          var raw = (textOf(el) || '').trim();
          if (t.length > 12 || /취소|아니|닫기/.test(t)) continue;
          var symOnly = t.indexOf(w) >= 0 && !/[가-힣A-Za-z0-9]/.test(t.split(w).join(''));
          var wordThen = raw.indexOf(w) === 0 && raw.length > w.length && !/[가-힣A-Za-z0-9]/.test(raw.charAt(w.length));
          if (!symOnly && !wordThen) continue;
        }
        // 부분일치는 '앞뒤에 기호/아이콘만 붙은 경우'만 허용 (예: "🚨출동하기", "출동하기 >")
        // "출동하기안내", "출동하기버튼을눌러주세요" 같은 글은 제외
        var loose = false;
        if (kind !== 'confirm' && !exact && !(t.indexOf(w) >= 0 && t.length <= w.length + 8 && !/[가-힣A-Za-z0-9]/.test(t.split(w).join('')))) {
          // 버튼/링크 자체면 "출동하기 (20:47까지)" 처럼 글이 더 붙어도 인정 (안내·취소·철회 문구 제외, 점수 낮게)
          if (!(isSemanticClickable(el) && t.indexOf(w) >= 0 && t.length <= w.length + 30 && !/취소|철회|불가|안내|방법|설명|눌러|누르|버튼|클릭|터치/.test(t))) continue;
          loose = true;
        }
        var bad = false;
        for (var x = 0; x < excludes.length; x++) if (t.indexOf(excludes[x]) >= 0 && w.indexOf(excludes[x]) < 0) bad = true;
        if (bad) continue;
        if (!isVisible(el)) continue;
        var target = clickTarget(el, w);
        if (kind === 'confirm' && !inDialog(target)) continue;
        if (kind === 'main' && cfg.skipDialogMain && inDialog(target)) continue;
        var r = target.getBoundingClientRect();
        var score = (exact ? 1000000 : 0) + (isSemanticClickable(target) ? 500000 : 0) - (loose ? 900000 : 0) - Math.min(r.width * r.height, 499999);
        if (!best || score > best.score) best = { el: target, ox: ox, oy: oy, score: score, text: t, word: w };
      }
    });
    return best;
  }

  function pageState() {
    var body = document.body ? (document.body.innerText || '') : '';
    var flat = norm(body);
    var closed = false;
    for (var i = 0; i < CLOSED_PHRASES.length; i++) if (flat.indexOf(norm(CLOSED_PHRASES[i])) >= 0) closed = true;
    return { closed: closed, snippet: body.replace(/\s+/g, ' ').trim().slice(0, 300), ready: document.readyState };
  }

  function describe(kind, cfg) {
    var res = pageState();
    res.kind = kind;
    res.url = location.href;
    res.dpr = window.devicePixelRatio || 1;
    var hit = search(kind, cfg);
    if (!hit) { res.found = false; return res; }
    var el = hit.el;
    var r = el.getBoundingClientRect();
    var vh = window.innerHeight, vw = window.innerWidth;
    var cy0 = hit.oy + r.top + r.height / 2;
    if (cy0 < 0 || cy0 > vh || hit.ox + r.left + r.width / 2 > vw) {
      try { el.scrollIntoView({ block: 'center', inline: 'center', behavior: 'instant' }); } catch (e) { el.scrollIntoView(); }
      r = el.getBoundingClientRect();
    }
    var cx = hit.ox + r.left + r.width / 2, cy = hit.oy + r.top + r.height / 2;
    var vv = window.visualViewport;
    var scale = vv ? vv.scale : 1;
    var offX = vv ? vv.offsetLeft : 0, offY = vv ? vv.offsetTop : 0;
    var top = null;
    try {
      // shadow DOM / iframe 안이면 그 문서 기준 좌표로 가림 여부 확인
      var rn = el.getRootNode ? el.getRootNode() : document;
      var doc = rn && rn.elementFromPoint ? rn : el.ownerDocument;
      top = doc.elementFromPoint(r.left + r.width / 2, r.top + r.height / 2);
    } catch (e) {}
    res.found = true;
    res.text = hit.text;
    res.tag = el.tagName.toLowerCase();
    res.disabled = isDisabled(el);
    res.hit = !!(top && (top === el || el.contains(top)));
    res.x = (cx - offX) * scale;
    res.y = (cy - offY) * scale;
    res.w = r.width; res.h = r.height;
    return res;
  }

  function fire(el) {
    var r = el.getBoundingClientRect();
    var o = { bubbles: true, cancelable: true, composed: true, view: window,
              clientX: r.left + r.width / 2, clientY: r.top + r.height / 2, button: 0 };
    try { el.focus && el.focus(); } catch (e) {}
    try { el.dispatchEvent(new PointerEvent('pointerdown', Object.assign({ pointerType: 'touch', isPrimary: true, pointerId: 1 }, o))); } catch (e) {}
    try { el.dispatchEvent(new MouseEvent('mousedown', o)); } catch (e) {}
    try { el.dispatchEvent(new PointerEvent('pointerup', Object.assign({ pointerType: 'touch', isPrimary: true, pointerId: 1 }, o))); } catch (e) {}
    try { el.dispatchEvent(new MouseEvent('mouseup', o)); } catch (e) {}
    if (typeof el.click === 'function') el.click();
    else el.dispatchEvent(new MouseEvent('click', o));
  }

  NC.find = function (kind, cfg) { return describe(kind, cfg); };
  NC.jsClick = function (kind, cfg) {
    var hit = search(kind, cfg);
    if (!hit) return { clicked: false };
    fire(hit.el);
    return { clicked: true, text: hit.text, tag: hit.el.tagName.toLowerCase() };
  };
  NC.state = pageState;
  window.__NC = NC;
  return 'ready';
})();
