#!/usr/bin/env node
// Changelog fragments: each branch writes changelog.d/<slug>.md; `release` merges them into CHANGELOG.md.
// Usage: node scripts/changelog.cjs [new | release [x.y.z]]   (no argument: print what's unreleased)
// If the repo has its own scripts/changelog.js, every command is forwarded to it.
'use strict';
const fs = require('fs');
const path = require('path');
const { spawnSync } = require('child_process');

const ORDER = ['Added', 'Changed', 'Deprecated', 'Removed', 'Fixed', 'Security', 'Developer'];
const TEMPLATE = ['Added', 'Changed', 'Removed', 'Fixed', 'Developer'];

const git = (...args) => {
  const r = spawnSync('git', args, { encoding: 'utf8' });
  return r.status === 0 ? r.stdout.trim() : '';
};
const die = (msg) => { console.error(`changelog: ${msg}`); process.exit(1); };
const root = git('rev-parse', '--show-toplevel') || process.cwd();
const CHANGELOG = path.join(root, 'CHANGELOG.md');
const DIR = path.join(root, 'changelog.d');
const slug = (b) => b.replace(/[^A-Za-z0-9._-]/g, '-');
const pad = (n) => String(n).padStart(2, '0');
const today = () => { const d = new Date(); return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`; };
const isEmptyBullet = (item) => item.length === 1 && /^[-*]\s*$/.test(item[0]);

// Reads CHANGELOG.md, adding the file or its "## [Unreleased]" heading if missing (written only when `write`).
function loadChangelog(write) {
  let text = fs.existsSync(CHANGELOG) ? fs.readFileSync(CHANGELOG, 'utf8').replace(/\r\n/g, '\n') : '# Changelog\n';
  if (!/^## \[Unreleased\]/m.test(text)) {
    const i = text.search(/^## /m);
    text = i === -1 ? `${text.trimEnd()}\n\n## [Unreleased]\n` : `${text.slice(0, i)}## [Unreleased]\n\n${text.slice(i)}`;
  }
  if (write && (!fs.existsSync(CHANGELOG) || fs.readFileSync(CHANGELOG, 'utf8').replace(/\r\n/g, '\n') !== text)) {
    fs.writeFileSync(CHANGELOG, text);
  }
  const head = text.match(/^## \[Unreleased\][^\n]*(\n|$)/m);
  const start = head.index + head[0].length;
  const next = text.slice(start).search(/^## /m);
  return { text, start, end: next === -1 ? text.length : start + next };
}

// Adds each bullet (with its continuation lines) to its "### " heading in `sections`; a Map keeps first-seen order.
function collect(markdown, sections) {
  let items = null;
  let item = null;
  const bucket = (name) => { if (!sections.has(name)) sections.set(name, []); return sections.get(name); };
  for (const line of markdown.replace(/\r\n/g, '\n').split('\n')) {
    const h = line.match(/^###\s+(.*?)\s*$/);
    if (h) {
      items = bucket(h[1]);
      item = null;
    } else if (/^[-*](\s|$)/.test(line) || (line.trim() && !item)) {
      item = [line.trimEnd()];
      (items || (items = bucket(''))).push(item);
    } else if (line.trim()) {
      item.push(line.trimEnd());
    }
  }
}

function render(sections) {
  const names = [
    ...(sections.has('') ? [''] : []),
    ...ORDER.filter((n) => sections.has(n)),
    ...[...sections.keys()].filter((n) => n && !ORDER.includes(n)),
  ];
  return names.map((name) => {
    const items = sections.get(name).filter((it) => !isEmptyBullet(it));
    if (!items.length) return '';
    return (name ? `### ${name}\n` : '') + items.map((it) => it.join('\n')).join('\n');
  }).filter(Boolean).join('\n\n');
}

const fragments = () => (fs.existsSync(DIR)
  ? fs.readdirSync(DIR).filter((f) => f.endsWith('.md') && f !== 'README.md').sort().map((f) => path.join(DIR, f))
  : []);

function merged(cl) {
  const sections = new Map();
  collect(cl.text.slice(cl.start, cl.end), sections);
  for (const f of fragments()) collect(fs.readFileSync(f, 'utf8'), sections);
  return render(sections);
}

function defaultBranch() {
  const local = git('symbolic-ref', '--short', 'refs/remotes/origin/HEAD');
  if (local) return local.replace(/^origin\//, '');
  const m = git('ls-remote', '--symref', 'origin', 'HEAD').match(/^ref: refs\/heads\/(\S+)\s+HEAD/m);
  return m ? m[1] : '';
}

function versionFromFiles() {
  const xml = path.join(root, 'config.xml');
  const pkg = path.join(root, 'package.json');
  if (fs.existsSync(xml)) {
    const m = fs.readFileSync(xml, 'utf8').match(/<widget\b[^>]*?\sversion\s*=\s*["']([^"']+)["']/);
    if (m) return m[1];
  }
  if (fs.existsSync(pkg)) {
    try { const v = JSON.parse(fs.readFileSync(pkg, 'utf8')).version; if (v) return v; } catch { /* not JSON */ }
  }
  const cargo = path.join(root, 'Cargo.toml');
  if (fs.existsSync(cargo)) {
    const pkgTable = fs.readFileSync(cargo, 'utf8').match(/^\[(?:workspace\.)?package\]\s*\n([\s\S]*?)(?=^\[|(?![\s\S]))/m);
    const m = pkgTable && pkgTable[1].match(/^version\s*=\s*"([^"]+)"/m);
    if (m) return m[1];
  }
  return '';
}

// A repo with its own scripts/changelog.js keeps its own changelog format and release flow: forward everything to it.
const own = path.join(root, 'scripts', 'changelog.js');
const [cmd, arg] = process.argv.slice(2);
if (fs.existsSync(own)) {
  if (cmd === 'init') process.exit(0);
  const r = spawnSync(process.execPath, [own, ...process.argv.slice(2)], { stdio: 'inherit' });
  process.exit(r.status === null ? 1 : r.status);
}
if (!cmd) {
  console.log(merged(loadChangelog(false)) || '(nothing unreleased)');
} else if (cmd === 'new') {
  const b = git('branch', '--show-current') || die('not on a branch');
  const file = path.join(DIR, `${slug(b)}.md`);
  if (!fs.existsSync(file)) {
    fs.mkdirSync(DIR, { recursive: true });
    fs.writeFileSync(file, TEMPLATE.map((s) => `### ${s}\n- \n`).join('\n'));
  }
  console.log(path.relative(root, file).split(path.sep).join('/'));
} else if (cmd === 'init') {
  loadChangelog(true);
} else if (cmd === 'release') {
  const def = defaultBranch();
  const b = git('branch', '--show-current');
  if (def && b !== def) die(`run release on ${def}, not ${b || 'a detached HEAD'}`);
  const version = (arg || versionFromFiles() || die('no version given and none in config.xml, package.json or Cargo.toml')).replace(/^v/, '');
  const cl = loadChangelog(true);
  const escaped = version.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
  if (new RegExp(`^## \\[${escaped}\\]`, 'm').test(cl.text)) die(`${version} already has a section`);
  const body = merged(cl) || die('nothing unreleased');
  const rest = cl.text.slice(cl.end);
  fs.writeFileSync(CHANGELOG, `${cl.text.slice(0, cl.start)}\n## [${version}] - ${today()}\n\n${body}\n${rest ? `\n${rest}` : ''}`);
  for (const f of fragments()) fs.unlinkSync(f);
  console.log(`released ${version}`);
} else {
  die('usage: node scripts/changelog.cjs [new | release [x.y.z]]');
}
