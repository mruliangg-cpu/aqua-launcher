const fs = require('fs');
const L = require('./i18n');
const path = require('path');
const paths = require('./paths');
const store = require('./store');
const { getJson, download } = require('./net');

const MR = 'https://api.modrinth.com/v2';
const CF_LOADER = { forge: 1, fabric: 4, quilt: 5, neoforge: 6 };
const CF_CLASS = { mod: 6, resourcepack: 12, shader: 6552 };
const FOLDER = { mod: 'mods', resourcepack: 'resourcepacks', shader: 'shaderpacks' };

/** Моды для максимального FPS — ставятся автоматически, если включён «FPS Boost». */
const FPS_PACK = {
  fabric: ['sodium', 'lithium', 'ferrite-core', 'entityculling', 'immediatelyfast', 'modernfix', 'dynamic-fps', 'moreculling', 'cloth-config', 'badoptimizations', 'krypton', 'not-enough-fps'],
  quilt: ['sodium', 'lithium', 'ferrite-core', 'entityculling', 'immediatelyfast', 'modernfix', 'dynamic-fps', 'badoptimizations'],
  forge: ['embeddium', 'ferrite-core', 'entityculling', 'modernfix', 'immediatelyfast'],
  neoforge: ['sodium', 'ferrite-core', 'entityculling', 'modernfix', 'immediatelyfast'],
};

// Моды, которые ломают запуск (несовместимы с новыми версиями) — удаляются автоматически перед стартом.
const BAD_MODS = [/smart[-_]?fps[-_]?booster/i];

function instance(id) {
  const inst = store.state.instances.find((i) => i.id === id);
  if (!inst) throw new Error(L('Сборка не найдена', 'Profile not found'));
  return inst;
}

function metaFile(inst) { return path.join(paths.instanceDir(inst.id), 'aqua-mods.json'); }
function readMeta(inst) { try { return JSON.parse(fs.readFileSync(metaFile(inst), 'utf8')); } catch { return {}; } }
function writeMeta(inst, meta) {
  fs.mkdirSync(paths.instanceDir(inst.id), { recursive: true });
  fs.writeFileSync(metaFile(inst), JSON.stringify(meta, null, 2));
}

function mrLoaders(inst, type) {
  if (type !== 'mod') return null;
  if (inst.loader === 'quilt') return ['quilt', 'fabric'];
  return [inst.loader];
}

// ------------------------------------------------------------------ ПОИСК
async function search({ source, type = 'mod', query = '', offset = 0, instanceId }) {
  const inst = instance(instanceId);
  if (type === 'mod' && inst.loader === 'vanilla') throw new Error(L('Для модов нужна сборка с Fabric, Quilt, Forge или NeoForge.', 'Mods need a Fabric, Quilt, Forge or NeoForge profile.'));

  const facets = [[`project_type:${type === 'shader' ? 'shader' : type}`], [`versions:${inst.mc}`]];
  const loaders = mrLoaders(inst, type);
  if (loaders) facets.push(loaders.map((l) => `categories:${l}`));
  const url = `${MR}/search?limit=20&offset=${offset}&index=${query ? 'relevance' : 'downloads'}&query=${encodeURIComponent(query)}&facets=${encodeURIComponent(JSON.stringify(facets))}`;
  const data = await getJson(url);
  const installed = readMeta(inst);
  return {
    total: data.total_hits,
    hits: data.hits.map((h) => ({
      source: 'modrinth', id: h.project_id, slug: h.slug, title: h.title, author: h.author,
      description: h.description, icon: h.icon_url, downloads: h.downloads, follows: h.follows,
      url: `https://modrinth.com/${h.project_type}/${h.slug}`,
      installed: Object.values(installed).some((m) => m.projectId === h.project_id),
    })),
  };
}


// ------------------------------------------------------------------ УСТАНОВКА
async function install({ source, projectId, instanceId, type = 'mod' }, onLog) {
  const inst = instance(instanceId);
  const meta = readMeta(inst);
  const seen = new Set();
  const installed = [];
  const fn = installModrinth; // только Modrinth
  await fn(inst, projectId, type, meta, seen, installed, onLog, true);
  writeMeta(inst, meta);
  return installed;
}

async function installModrinth(inst, projectId, type, meta, seen, installed, onLog, required) {
  if (seen.has(projectId)) return;
  seen.add(projectId);
  if (Object.values(meta).some((m) => m.projectId === projectId)) return; // уже стоит
  const params = new URLSearchParams({ game_versions: JSON.stringify([inst.mc]) });
  const loaders = mrLoaders(inst, type);
  if (loaders) params.set('loaders', JSON.stringify(loaders));
  const versions = await getJson(`${MR}/project/${encodeURIComponent(projectId)}/version?${params}`);
  const version = versions.find((v) => v.version_type === 'release') || versions[0];
  if (!version) {
    if (required) throw new Error(L(`Нет версии для Minecraft ${inst.mc} (${inst.loader})`, `No version for Minecraft ${inst.mc} (${inst.loader})`));
    onLog && onLog(L(`[Моды] ${projectId}: нет версии для ${inst.mc}, пропускаю`, `[Mods] ${projectId}: no version for ${inst.mc}, skipping`));
    return;
  }
  const file = version.files.find((f) => f.primary) || version.files[0];
  const dest = path.join(paths.instanceDir(inst.id), FOLDER[type], file.filename);
  if (!fs.existsSync(dest)) await download(file.url, dest);
  const project = await getJson(`${MR}/project/${encodeURIComponent(projectId)}`).catch(() => null);
  meta[file.filename] = {
    source: 'modrinth', projectId: version.project_id, title: project ? project.title : file.filename,
    icon: project ? project.icon_url : null, version: version.version_number, type,
  };
  installed.push(meta[file.filename].title);
  onLog && onLog(L(`[Моды] Установлен ${meta[file.filename].title} ${version.version_number}`, `[Mods] Installed ${meta[file.filename].title} ${version.version_number}`));
  for (const dep of version.dependencies || []) {
    if (dep.dependency_type !== 'required') continue;
    let pid = dep.project_id;
    // некоторые моды указывают зависимость только номером версии — узнаём по нему проект
    if (!pid && dep.version_id) pid = await getJson(`${MR}/version/${encodeURIComponent(dep.version_id)}`).then((v) => v.project_id).catch(() => null);
    if (pid) await installModrinth(inst, pid, 'mod', meta, seen, installed, onLog, false).catch((e) => onLog && onLog(`[Mods] ${pid}: ${e.message}`));
  }
}


// ------------------------------------------------------------------ УСТАНОВЛЕННЫЕ
function listInstalled(instanceId, type = 'mod') {
  const inst = instance(instanceId);
  const dir = path.join(paths.instanceDir(inst.id), FOLDER[type]);
  const meta = readMeta(inst);
  if (!fs.existsSync(dir)) return [];
  return fs.readdirSync(dir)
    .filter((f) => /\.(jar|zip)(\.disabled)?$/i.test(f) || fs.statSync(path.join(dir, f)).isDirectory())
    .map((f) => {
      const base = f.replace(/\.disabled$/, '');
      const m = meta[base] || {};
      return { file: f, title: m.title || base.replace(/\.(jar|zip)$/i, ''), icon: m.icon || null, version: m.version || '', enabled: !f.endsWith('.disabled'), source: m.source || 'local' };
    })
    .sort((a, b) => a.title.localeCompare(b.title));
}

const PROTECTED = /^aqua-client-.*\.jar(\.disabled)?$/i;
function toggle(instanceId, file, type = 'mod') {
  if (PROTECTED.test(file)) throw new Error(L('Aqua Client нельзя отключить', 'Aqua Client cannot be disabled'));
  const dir = path.join(paths.instanceDir(instanceId), FOLDER[type]);
  const target = file.endsWith('.disabled') ? file.slice(0, -9) : file + '.disabled';
  fs.renameSync(path.join(dir, file), path.join(dir, target));
  return target;
}

function remove(instanceId, file, type = 'mod') {
  if (PROTECTED.test(file)) throw new Error(L('Aqua Client нельзя удалить', 'Aqua Client cannot be removed'));
  const inst = instance(instanceId);
  fs.rmSync(path.join(paths.instanceDir(inst.id), FOLDER[type], file), { recursive: true, force: true });
  const meta = readMeta(inst);
  delete meta[file.replace(/\.disabled$/, '')];
  writeMeta(inst, meta);
}

// ------------------------------------------------------------------ ВСТРОЕННЫЕ АКВА-ПАКИ
// Кураторский список ресурс-паков — включается галочкой в клиенте (вкладка «Аква-паки»).
const BUILTIN_PACKS = [
  { slug: 'dramatic-skys',                title: 'Dramatic Skys',               desc: L('HD-небо с реалистичными облаками', 'HD skies with realistic clouds') },
  { slug: 'faithful-32x',                 title: 'Faithful 32x',                desc: L('Чёткие текстуры в ванильном стиле (32x)', 'Crisp vanilla-style textures (32x)') },
  { slug: 'faithful-64x',                 title: 'Faithful 64x',                desc: L('Ещё детальнее (64x)', 'Even more detailed (64x)') },
  { slug: 'clear-lava-and-water',         title: 'Clear Lava and Water',        desc: L('Прозрачные лава и вода — лучше видно', 'Clear lava and water — better visibility') },
  { slug: 'actually-3d-blocks-and-items', title: 'Actually 3D Blocks & Items',  desc: L('Объёмные блоки и предметы', '3D blocks and items') },
  { slug: 'bare-bones',                   title: 'Bare Bones',                  desc: L('Чистый мультяшный стиль (как в трейлерах Mojang)', 'Clean cartoon style (Mojang-trailer look)') },
];

function optionsPath(inst) { return path.join(paths.instanceDir(inst.id), 'options.txt'); }
function getEnabledPacks(inst) {
  try {
    const m = fs.readFileSync(optionsPath(inst), 'utf8').match(/^resourcePacks:(\[.*\])\s*$/m);
    if (m) return JSON.parse(m[1]);
  } catch {}
  return null; // null = строки ещё нет
}
function setEnabledPacks(inst, arr) {
  const p = optionsPath(inst);
  const line = `resourcePacks:${JSON.stringify(arr)}`;
  let txt = '';
  try { txt = fs.readFileSync(p, 'utf8'); } catch {}
  if (/^resourcePacks:.*$/m.test(txt)) txt = txt.replace(/^resourcePacks:.*$/m, line);
  else txt += (txt && !txt.endsWith('\n') ? '\n' : '') + line + '\n';
  fs.mkdirSync(path.dirname(p), { recursive: true });
  fs.writeFileSync(p, txt);
}

async function resolvePackFile(inst, slug) {
  const project = await getJson(`${MR}/project/${encodeURIComponent(slug)}`);
  const params = new URLSearchParams({ game_versions: JSON.stringify([inst.mc]) });
  const versions = await getJson(`${MR}/project/${project.id}/version?${params}`);
  const version = versions.find((v) => v.version_type === 'release') || versions[0];
  if (!version) throw new Error(L(`Нет версии для Minecraft ${inst.mc}`, `No version for Minecraft ${inst.mc}`));
  const file = version.files.find((f) => f.primary) || version.files[0];
  const dest = path.join(paths.instanceDir(inst.id), 'resourcepacks', file.filename);
  if (!fs.existsSync(dest)) await download(file.url, dest);
  return {
    filename: file.filename,
    entry: { source: 'modrinth', projectId: project.id, title: project.title, icon: project.icon_url, version: version.version_number, type: 'resourcepack', builtin: slug },
  };
}

function listBuiltin(instanceId) {
  const inst = instance(instanceId);
  const dir = path.join(paths.instanceDir(inst.id), 'resourcepacks');
  const meta = readMeta(inst);
  return BUILTIN_PACKS.map((p) => {
    const found = Object.entries(meta).find(([, m]) => m.builtin === p.slug);
    const on = !!(found && fs.existsSync(path.join(dir, found[0])));
    return { slug: p.slug, title: p.title, desc: p.desc, on };
  });
}

async function toggleBuiltin(instanceId, slug, onLog) {
  const inst = instance(instanceId);
  const meta = readMeta(inst);
  const dir = path.join(paths.instanceDir(inst.id), 'resourcepacks');
  const found = Object.entries(meta).find(([, m]) => m.builtin === slug);
  if (found) { // выключаем
    const file = found[0];
    fs.rmSync(path.join(dir, file), { force: true });
    delete meta[file];
    writeMeta(inst, meta);
    const packs = getEnabledPacks(inst);
    if (packs) setEnabledPacks(inst, packs.filter((e) => e !== `file/${file}`));
    return { on: false };
  }
  // включаем
  const { filename, entry } = await resolvePackFile(inst, slug);
  meta[filename] = entry;
  writeMeta(inst, meta);
  const packs = getEnabledPacks(inst) || ['vanilla'];
  const id = `file/${filename}`;
  if (!packs.includes(id)) packs.push(id); // в конце = выше приоритет
  setEnabledPacks(inst, packs);
  onLog && onLog(L(`[Паки] Включён ${entry.title}`, `[Packs] Enabled ${entry.title}`));
  return { on: true };
}

// Скачивает встроенный шейдер в shaderpacks и прописывает его в iris.properties (выключенным).
async function ensureShader(inst, slug, onLog) {
  const dir = path.join(paths.instanceDir(inst.id), 'shaderpacks');
  const meta = readMeta(inst);
  const already = Object.entries(meta).find(([, m]) => m.builtin === slug && m.type === 'shader');
  if (already && fs.existsSync(path.join(dir, already[0]))) { ensureIrisProps(inst, already[0]); return; }
  const project = await getJson(`${MR}/project/${encodeURIComponent(slug)}`);
  const params = new URLSearchParams({ game_versions: JSON.stringify([inst.mc]) });
  const versions = await getJson(`${MR}/project/${project.id}/version?${params}`);
  const version = versions.find((v) => v.version_type === 'release') || versions[0];
  if (!version) return;
  const file = version.files.find((f) => f.primary) || version.files[0];
  const dest = path.join(dir, file.filename);
  if (!fs.existsSync(dest)) await download(file.url, dest);
  meta[file.filename] = { source: 'modrinth', projectId: project.id, title: project.title, icon: project.icon_url, version: version.version_number, type: 'shader', builtin: slug };
  writeMeta(inst, meta);
  ensureIrisProps(inst, file.filename);
  onLog && onLog(L('[Шейдеры] DreamLight готов (выключен — включи в меню «Паки»)', '[Shaders] DreamLight ready (off — enable in the “Packs” menu)'));
}

function ensureIrisProps(inst, shaderFile) {
  const p = path.join(paths.instanceDir(inst.id), 'config', 'iris.properties');
  let txt = '';
  try { txt = fs.readFileSync(p, 'utf8'); } catch {}
  if (/^shaderPack=/m.test(txt)) return; // юзер уже выбрал пак — не трогаем
  fs.mkdirSync(path.dirname(p), { recursive: true });
  const add = `enableShaders=false\nshaderPack=${shaderFile}\n`;
  fs.writeFileSync(p, txt ? (txt.endsWith('\n') ? txt : txt + '\n') + add : add);
}

/** FPS-пак + Aqua Client — вызывается перед запуском. */
async function prepareInstance(inst, onLog, onProgress) {
  const meta = readMeta(inst);

  // Чистим моды, которые ломают запуск (напр. Smart FPS Booster на 1.21.9+).
  const modsDirClean = path.join(paths.instanceDir(inst.id), 'mods');
  try {
    for (const f of fs.readdirSync(modsDirClean)) {
      if (BAD_MODS.some((re) => re.test(f))) {
        fs.rmSync(path.join(modsDirClean, f), { force: true });
        delete meta[f.replace(/\.disabled$/, '')];
        onLog && onLog(L(`[Моды] Удалён несовместимый мод ${f}`, `[Mods] Removed incompatible mod ${f}`));
      }
    }
    writeMeta(inst, meta);
  } catch {}

  // Удаляем Iris и встроенные шейдеры (по просьбе — ради FPS).
  try {
    for (const f of fs.readdirSync(modsDirClean)) {
      if (/^iris[-_]/i.test(f)) {
        fs.rmSync(path.join(modsDirClean, f), { force: true });
        delete meta[f.replace(/\.disabled$/, '')];
        onLog && onLog(L(`[Моды] Удалён Iris ${f}`, `[Mods] Removed Iris ${f}`));
      }
    }
    const shDir = path.join(paths.instanceDir(inst.id), 'shaderpacks');
    for (const [f, m] of Object.entries(meta)) {
      if (m && m.type === 'shader') { fs.rmSync(path.join(shDir, f), { force: true }); delete meta[f]; }
    }
    writeMeta(inst, meta);
  } catch {}

  const want = [];
  if (inst.fpsBoost !== false && FPS_PACK[inst.loader]) want.push(...FPS_PACK[inst.loader]); // по умолчанию включено во всех профилях
  const ac = require('./aquaclient');
  const ender = inst.loader === 'fabric' && (!!ac.jarFor(inst.mc) || ['1.21', '1.21.1'].includes(inst.mc)); // Aqua Client всегда установлен
  if (ender) want.push('fabric-api');
  const key = `${inst.mc}|${inst.loader}|${want.join(',')}`;
  if (want.length && inst.preparedFor !== key) {
    onLog && onLog(L('[Aqua] Подготовка модов для FPS-буста…', '[Aqua] Preparing FPS Boost mods…'));
    const seen = new Set(), installed = [];
    for (const slug of want) {
      try {
        const project = await getJson(`${MR}/project/${slug}`);
        await installModrinth(inst, project.id, 'mod', meta, seen, installed, onLog, false);
      } catch (e) {
        onLog && onLog(`[Aqua] ${slug}: ${e.message}`);
      }
    }
    writeMeta(inst, meta);
    inst.preparedFor = key;
    store.save();
  }

  const modsDir = path.join(paths.instanceDir(inst.id), 'mods');
  const target = path.join(modsDir, `aqua-client-${inst.mc}.jar`);
  fs.rmSync(path.join(modsDir, 'ender-client-1.21.1.jar'), { force: true }); // старое имя мода
  try { for (const f of fs.readdirSync(modsDir)) if (/^aqua-client-.*\.jar$/.test(f) && path.join(modsDir, f) !== target) fs.rmSync(path.join(modsDir, f), { force: true }); } catch {}
  if (ender) {
    const source = ac.jarFor(inst.mc) || await ac.ensureJar(onLog, onProgress);
    fs.mkdirSync(modsDir, { recursive: true });
    const need = !fs.existsSync(target) || fs.statSync(target).size !== fs.statSync(source).size;
    if (need) fs.copyFileSync(source, target);
    onLog && onLog(L('[Aqua] Aqua Client подключён — в игре нажмите правый Shift', '[Aqua] Aqua Client enabled — press Right Shift in game'));
  } else {
    if (inst.loader === 'fabric') onLog && onLog(L(`[Aqua] Нет сборки Aqua Client для ${inst.mc} — обнови лаунчер (можно добавить вручную через Edit профиля)`, `[Aqua] No Aqua Client build for ${inst.mc} — update the launcher (or add it via profile Edit)`));
    if (fs.existsSync(target)) fs.rmSync(target, { force: true });
  }
}

// Принудительно (пере)установить Aqua Client в профиль — для кнопки в Edit.
async function addAquaClient(instanceId, onLog) {
  const inst = instance(instanceId);
  if (!inst) throw new Error(L('Профиль не найден', 'Profile not found'));
  if (inst.loader !== 'fabric') throw new Error(L('Aqua Client работает только на Fabric', 'Aqua Client requires Fabric'));
  const ac = require('./aquaclient');
  const source = ac.jarFor(inst.mc);
  if (!source) throw new Error(L(`Нет сборки Aqua Client для ${inst.mc} — обнови лаунчер`, `No Aqua Client build for ${inst.mc} — update the launcher`));
  const modsDir = path.join(paths.instanceDir(inst.id), 'mods');
  fs.mkdirSync(modsDir, { recursive: true });
  try { for (const f of fs.readdirSync(modsDir)) if (/^aqua-client-.*\.jar$/.test(f)) fs.rmSync(path.join(modsDir, f), { force: true }); } catch {}
  fs.copyFileSync(source, path.join(modsDir, `aqua-client-${inst.mc}.jar`));
  onLog && onLog(L('[Aqua] Aqua Client добавлен в профиль', '[Aqua] Aqua Client added to profile'));
  try {
    const meta = readMeta(inst);
    const project = await getJson(`${MR}/project/fabric-api`);
    await installModrinth(inst, project.id, 'mod', meta, new Set(), [], onLog, false);
    writeMeta(inst, meta);
  } catch (e) { onLog && onLog(`[Aqua] fabric-api: ${e.message}`); }
  return { ok: true, mc: inst.mc };
}

module.exports = { search, install, listInstalled, toggle, remove, prepareInstance, listBuiltin, toggleBuiltin, addAquaClient, FOLDER };
