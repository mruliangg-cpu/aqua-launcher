/* Автообновление Aqua Launcher.
   Пока лаунчер открыт, он проверяет GitHub Releases (при запуске, каждые 10 минут и при возврате в окно).
   Когда есть новая версия — показывает «Доступно обновление». По нажатию «Обновить» лаунчер
   СКАЧИВАЕТ установщик новой версии и ЗАПУСКАЕТ его: установщик (NSIS oneClick) закрывает старую версию,
   удаляет её, ставит новую и сам перезапускает лаунчер. Так обновление закрепляется всегда,
   а не только на один запуск. */
const { app, shell, net } = require('electron');
const fs = require('fs');
const os = require('os');
const path = require('path');
const { spawn } = require('child_process');

const REPO = 'mruliangg-cpu/aqua-launcher';
const RELEASES = `https://github.com/${REPO}/releases/latest`;
const CHECK_EVERY = 10 * 60 * 1000;

const newer = (a, b) => {
  const pa = String(a).replace(/^v/, '').split('.').map(Number), pb = String(b).replace(/^v/, '').split('.').map(Number);
  for (let i = 0; i < 3; i++) { if ((pa[i] || 0) !== (pb[i] || 0)) return (pa[i] || 0) > (pb[i] || 0); }
  return false;
};

function init(send, enabled) {
  const portableFile = process.env.PORTABLE_EXECUTABLE_FILE || null;
  const portable = !!(portableFile || process.env.PORTABLE_EXECUTABLE_DIR);
  const state = { status: 'idle', version: null, percent: 0, portable, error: null, current: app.getVersion() };
  const emit = (patch) => { Object.assign(state, patch); send('update', { ...state }); };
  if (!app.isPackaged) return { state, check: async () => state, install: () => {}, page: () => shell.openExternal(RELEASES), focus: () => {} };

  let latest = null; // { version, url, size, installer }

  // ---- проверка последнего релиза через GitHub API (одинаково для установленной и переносной версии)
  async function checkRelease() {
    emit({ status: 'checking', error: null });
    const r = await net.fetch(`https://api.github.com/repos/${REPO}/releases/latest`, { headers: { 'User-Agent': 'AquaLauncher', Accept: 'application/vnd.github+json' } });
    if (!r.ok) throw new Error('GitHub HTTP ' + r.status);
    const j = await r.json();
    const v = String(j.tag_name || '').replace(/^v/, '');
    const assets = j.assets || [];
    // переносная версия берёт Portable .exe; установленная — обычный установщик (NSIS oneClick)
    const pick = portable
      ? assets.find((a) => /Portable.*\.exe$/i.test(a.name))
      : (assets.find((a) => /^AquaLauncher-(Setup-)?[\d.]+\.exe$/i.test(a.name) && !/Portable/i.test(a.name))
          || assets.find((a) => /\.exe$/i.test(a.name) && !/Portable/i.test(a.name) && !/\.blockmap$/i.test(a.name)));
    if (!v || !pick || !newer(v, app.getVersion())) { latest = null; emit({ status: 'latest' }); return; }
    latest = { version: v, url: pick.browser_download_url, size: pick.size, installer: !portable };
    emit({ status: 'available', version: v, percent: 0 });
  }

  // ---- скачать файл с прогрессом
  async function download(url, dest) {
    const r = await net.fetch(url, { headers: { 'User-Agent': 'AquaLauncher' } });
    if (!r.ok || !r.body) throw new Error('HTTP ' + r.status);
    const total = Number(r.headers.get('content-length')) || (latest && latest.size) || 0;
    const out = fs.createWriteStream(dest);
    const reader = r.body.getReader();
    let got = 0, last = 0;
    for (;;) {
      const { done, value } = await reader.read();
      if (done) break;
      got += value.length;
      if (!out.write(Buffer.from(value))) await new Promise((ok) => out.once('drain', ok));
      const p = total ? Math.floor(got / total * 100) : 0;
      if (p !== last) { last = p; emit({ status: 'downloading', percent: p }); }
    }
    await new Promise((ok, bad) => out.end((e) => (e ? bad(e) : ok())));
    if (total && fs.statSync(dest).size !== total) throw new Error('download incomplete');
  }

  // ---- установленная версия, шаг 1: скачать установщик новой версии
  let setupPath = null;      // путь к уже скачанному установщику
  let dl = false;            // идёт загрузка (защита от повторного клика)
  async function downloadSetup() {
    if (!latest) { shell.openExternal(RELEASES); return; }
    if (dl) return;
    dl = true;
    emit({ status: 'downloading', percent: 0 });
    const setup = path.join(os.tmpdir(), `AquaLauncher-Setup-${latest.version}.exe`);
    try {
      await download(latest.url, setup);
    } catch (e) {
      try { fs.unlinkSync(setup); } catch { /* ignore */ }
      dl = false;
      emit({ status: 'error', error: String(e.message || e).slice(0, 200) });
      return;
    }
    dl = false;
    setupPath = setup;
    emit({ status: 'ready', percent: 100 });
  }

  // ---- установленная версия, шаг 2: запустить установщик и выйти
  // NSIS oneClick сам закроет старую версию, удалит её, поставит новую и перезапустит (runAfterFinish).
  let launched = false;
  async function runSetup() {
    if (launched) return;
    if (!setupPath || !fs.existsSync(setupPath)) { downloadSetup(); return; }
    launched = true;
    // Запускаем установщик системным способом (надёжнее spawn), с запасным вариантом.
    let opened = false;
    try {
      const err = await shell.openPath(setupPath);
      opened = !err;
      if (err) throw new Error(err);
    } catch (e1) {
      try {
        spawn(setupPath, [], { detached: true, stdio: 'ignore' }).unref();
        opened = true;
      } catch (e2) {
        launched = false;
        emit({ status: 'error', error: ('не удалось запустить установщик: ' + (e1.message || e1)).slice(0, 200) });
        shell.openExternal(RELEASES);
        return;
      }
    }
    if (!opened) { launched = false; return; }
    emit({ status: 'ready', percent: 100 });
    // Принудительно закрываем лаунчер, иначе установщик не сможет заменить файлы.
    setTimeout(() => { try { app.quit(); } catch { /* ignore */ } app.exit(0); }, 1500);
  }

  // ---- переносная версия: скачать новый .exe и заменить файл после закрытия
  async function installPortable() {
    if (!latest || !portableFile) { shell.openExternal(RELEASES); return; }
    emit({ status: 'downloading', percent: 0 });
    const tmp = portableFile + '.update';
    try {
      await download(latest.url, tmp);
    } catch (e) {
      try { fs.unlinkSync(tmp); } catch { /* ignore */ }
      emit({ status: 'error', error: String(e.message || e).slice(0, 200) });
      return;
    }
    emit({ status: 'ready', percent: 100 });
    const stamp = Date.now();
    const script = path.join(os.tmpdir(), `aqua-update-${stamp}.cmd`);
    const vbs = path.join(os.tmpdir(), `aqua-update-${stamp}.vbs`);
    fs.writeFileSync(script, [
      '@echo off', 'set n=0', ':retry',
      'ping -n 2 127.0.0.1 >nul',
      `move /y "${tmp}" "${portableFile}" >nul 2>&1`,
      'if not errorlevel 1 goto ok',
      'set /a n+=1', 'if %n% lss 120 goto retry', 'goto cleanup',
      ':ok', `start "" "${portableFile}"`,
      ':cleanup', `del "${vbs}" >nul 2>&1`, 'del "%~f0" >nul 2>&1',
    ].join('\r\n'));
    fs.writeFileSync(vbs, `CreateObject("WScript.Shell").Run "cmd /c ""${script}""", 0, False`);
    spawn('wscript.exe', [vbs], { detached: true, stdio: 'ignore', windowsHide: true }).unref();
    setTimeout(() => app.quit(), 500);
  }

  let busy = false;
  const check = async () => {
    if (busy || ['downloading', 'ready'].includes(state.status)) return state;
    busy = true;
    try { await checkRelease(); }
    catch (e) { emit({ status: 'error', error: String(e.message || e).slice(0, 200) }); }
    finally { busy = false; }
    return state;
  };

  let lastCheck = 0;
  const auto = () => { if (enabled() && Date.now() - lastCheck > 60 * 1000) { lastCheck = Date.now(); check(); } };
  setTimeout(auto, 5000);
  setInterval(auto, CHECK_EVERY);

  return {
    state,
    check,
    focus: () => { if (Date.now() - lastCheck > 5 * 60 * 1000) auto(); },
    install: () => {
      if (portable) {
        if (['available', 'error'].includes(state.status)) installPortable();
        return;
      }
      // Установленная версия: «Обновить» скачивает установщик, «Перезапустить» его запускает.
      if (state.status === 'ready') runSetup();
      else if (['available', 'error'].includes(state.status)) downloadSetup();
    },
    page: () => shell.openExternal(RELEASES),
  };
}

module.exports = { init, RELEASES };
