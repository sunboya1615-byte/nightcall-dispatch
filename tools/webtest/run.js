/*
 * clicker.js + DispatchActivity 클릭 로직을 실제 크롬(모바일 에뮬레이션)에서 검증.
 * DispatchActivity.kt 의 상태머신(찾기→실제터치→확인팝업→재시도(JS클릭)→재터치→성공판정)을 그대로 옮김.
 * 실제터치(MotionEvent) ≒ Playwright touchscreen.tap (isTrusted=true 터치 이벤트)
 */
const { chromium, devices } = require('playwright');
const http = require('http'); const fs = require('fs'); const path = require('path');

const ROOT = __dirname;
const CLICKER = fs.readFileSync(path.join(ROOT, '../../app/src/main/assets/clicker.js'), 'utf8');
const CFG = { targets: ['출동하기'], confirm: ['확인', '예', '네'], exclude: ['취소'] };

function serve() {
  const files = {
    '/react.js': 'node_modules/react/umd/react.production.min.js',
    '/react-dom.js': 'node_modules/react-dom/umd/react-dom.production.min.js',
  };
  return new Promise(res => {
    const s = http.createServer((req, rsp) => {
      const p = files[req.url] || (req.url.startsWith('/pages/') ? req.url.slice(1) : null);
      if (!p || !fs.existsSync(path.join(ROOT, p))) { rsp.writeHead(404); return rsp.end(); }
      rsp.writeHead(200, { 'content-type': p.endsWith('.js') ? 'text/javascript' : 'text/html; charset=utf-8' });
      rsp.end(fs.readFileSync(path.join(ROOT, p)));
    }).listen(0, () => res(s));
  });
}

const sleep = ms => new Promise(r => setTimeout(r, ms));

async function runEngine(page, url, timeoutSec, log) {
  const js = async expr => {
    try { return await page.evaluate(`(function(){try{${CLICKER};return ${expr};}catch(e){return {error:String(e)};}})()`); }
    catch (e) { return null; } // 페이지 이동 중
  };
  const cfg = JSON.stringify(CFG);
  const t0 = Date.now(); let lastLoad = t0, reloads = 0, attempts = 0, lastAttempt = 0, gone = 0, confirms = 0;
  let phase = 'SEARCHING';
  const tap = async r => { await page.touchscreen.tap(r.x, r.y); };
  const attempt = async r => {
    attempts++; lastAttempt = Date.now();
    if (attempts === 2 || r.hit === false) { await js(`__NC.jsClick('main', ${cfg})`); log(`  스크립트 클릭 (시도 ${attempts})`); }
    else { await tap(r); log(`  터치 (${r.x.toFixed(0)},${r.y.toFixed(0)}) <${r.tag}> '${r.text}' (시도 ${attempts})`); }
  };
  await page.goto(url, { waitUntil: 'domcontentloaded' });
  while (true) {
    if (Date.now() - t0 > timeoutSec * 1000) {
      const st = await js('__NC.state()');
      return { ok: false, msg: st && st.closed ? '이미 마감' : '시간 초과', ms: Date.now() - t0 };
    }
    if (phase === 'SEARCHING') {
      const r = await js(`__NC.find('main', ${cfg})`);
      if (!r) { await sleep(400); continue; }
      if (r.found && !r.disabled) {
        await attempt(r); phase = 'VERIFYING'; await sleep(700); continue;
      }
      if (r.found) { await sleep(250); continue; }
      const sinceLoad = Date.now() - lastLoad;
      if (r.closed && sinceLoad > 4000) return { ok: false, msg: '이미 마감', ms: Date.now() - t0 };
      if (sinceLoad > timeoutSec * 1000 / 3 && reloads < 2) { reloads++; log('  새로고침'); lastLoad = Date.now(); await page.reload(); }
      await sleep(350); continue;
    }
    // VERIFYING
    const c = await js(`__NC.find('confirm', ${cfg})`);
    if (c && c.found && confirms < 3) {
      confirms++; log(`  확인팝업 '${c.text}' 누름`);
      if (confirms === 2) await js(`__NC.jsClick('confirm', ${cfg})`); else await tap(c);
      gone = 0; await sleep(900); continue;
    }
    const m = await js(`__NC.find('main', ${cfg})`);
    if (!m) { await sleep(500); continue; }
    if (!m.found || m.disabled) {
      if (++gone >= 3) return { ok: true, msg: `클릭 완료 (${attempts}회 시도)`, ms: Date.now() - t0 };
      await sleep(500); continue;
    }
    if (Date.now() - lastAttempt > 1800 && attempts < 3) { gone = 0; log('  버튼 그대로 → 재시도'); await attempt(m); await sleep(700); continue; }
    if (attempts >= 3 && Date.now() - lastAttempt > 3000) return { ok: false, msg: '3회 눌러도 변화 없음', ms: Date.now() - t0 };
    await sleep(400);
  }
}

const CASES = [
  ['01_plain_button', 'ok', b => b.result?.startsWith('clicked')],
  ['02_div_onclick_delayed_confirm', 'ok', b => b.result?.startsWith('clicked')],
  ['03_react', 'ok', b => b.result?.startsWith('clicked')],
  ['04_trusted_only', 'ok', b => b.result === 'clicked:trusted'],
  ['05_touch_only', 'ok', b => b.result === 'clicked:touch'],
  ['06_custom_modal', 'ok', b => b.result === 'clicked:modal-confirm' && !b.cancel],
  ['07_below_fold', 'ok', b => b.result?.startsWith('clicked')],
  ['08_disabled_then_enabled', 'ok', b => b.result?.startsWith('clicked')],
  ['09_closed_like_screenshot', 'fail', b => !b.result && !b.bad],
  ['10_instruction_text_and_button', 'ok', b => b.result?.startsWith('clicked') && !b.bad],
  ['11_iframe', 'ok', b => b.result?.startsWith('clicked')],
  ['12_link_navigation', 'ok', b => b.result === 'clicked:navigated'],
  ['13_shadow_dom', 'ok', b => b.result?.startsWith('clicked')],
  ['14_toggle_cancel', 'ok', b => b.result?.startsWith('clicked') && b.count === '1'],
  ['15_slow_8s', 'ok', b => b.result?.startsWith('clicked')],
  ['16_pointer_only_div', 'ok', b => b.result === 'clicked:pointer-trusted'],
  ['17_covered_by_overlay', 'ok', b => b.result === 'clicked:synthetic'],
  ['18_disable_while_processing', 'ok', b => b.result?.startsWith('clicked') && b.count === '1'],
];

(async () => {
  const server = await serve(); const port = server.address().port;
  const browser = await chromium.launch();
  const only = process.argv[2];
  const rows = []; let pass = 0;
  for (const [name, expect, check] of CASES) {
    if (only && !name.includes(only)) continue;
    const ctx = await browser.newContext({ ...devices['Galaxy S9+'], locale: 'ko-KR' });
    const page = await ctx.newPage();
    page.on('dialog', d => { console.log(`  확인창 자동승인: "${d.message()}"`); d.accept(); });
    console.log(`▶ ${name}`);
    const r = await runEngine(page, `http://127.0.0.1:${port}/pages/${name}.html`, name === '09_closed_like_screenshot' ? 20 : 30, s => console.log(s));
    await sleep(300);
    const b = await page.evaluate(() => ({ result: document.body.getAttribute('data-result'), bad: document.body.getAttribute('data-bad'),
      cancel: document.body.getAttribute('data-cancel'), count: document.body.getAttribute('data-count') })).catch(() => ({}));
    const good = (r.ok ? 'ok' : 'fail') === expect && check(b);
    if (good) pass++;
    fs.mkdirSync(path.join(ROOT, 'out'), { recursive: true });
    await page.screenshot({ path: path.join(ROOT, 'out', name + '.png') });
    console.log(`  → 엔진결과: ${r.ok ? '성공' : '실패'}(${r.msg}, ${(r.ms / 1000).toFixed(1)}s) | 페이지상태: ${JSON.stringify(b)} | ${good ? 'PASS' : 'FAIL'}`);
    rows.push({ name, engine: r.msg, sec: (r.ms / 1000).toFixed(1), page: b.result || (b.bad ? 'BAD:' + b.bad : '-'), verdict: good ? 'PASS' : 'FAIL' });
    await ctx.close();
  }
  await browser.close(); server.close();
  console.log(`\n결과: ${pass}/${rows.length} PASS`);
  fs.writeFileSync(path.join(ROOT, 'out', 'results.json'), JSON.stringify(rows, null, 1));
  process.exit(pass === rows.length ? 0 : 1);
})();
