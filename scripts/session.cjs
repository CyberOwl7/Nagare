#!/usr/bin/env node
// Session helper for repos where several sessions work in parallel, one branch each. Node, no dependencies.
//   start                                               restart the branch if its PR merged, fetch, print notes
//   save [--default] [--tag <tag>] "<message>" [paths]  stage paths, commit, push, list files left uncommitted
//   sync                                                merge in the latest default branch (run before opening a PR)
'use strict';
const fs = require('fs');
const path = require('path');
const { spawnSync } = require('child_process');

const NOTES_FILES = ['NOTES.md', 'HANDOFF.md', 'docs/NOTES.md', 'docs/HANDOFF.md'];
const HANDOFF = 'docs/handoff';

function git(...args) {
  const r = spawnSync('git', args, { encoding: 'utf8' });
  return { ok: r.status === 0, code: r.status, out: (r.stdout || '').trim(), err: (r.stderr || '').trim() };
}
function die(msg) { console.error(msg); process.exit(1); }
function must(...args) {
  const r = git(...args);
  if (!r.ok) die(`git ${args[0]} failed:\n${r.err || r.out}`);
  return r.out;
}
const sleep = (s) => Atomics.wait(new Int32Array(new SharedArrayBuffer(4)), 0, 0, s * 1000);
const slug = (b) => b.replace(/[^A-Za-z0-9._-]/g, '-');
const pad = (n) => String(n).padStart(2, '0');
const today = () => { const d = new Date(); return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`; };
const noteSlug = (file) => (path.basename(file).match(/^\d{4}-\d{2}-\d{2}-(.+)\.md$/) || [])[1];
const branch = () => git('branch', '--show-current').out;

const top = git('rev-parse', '--show-toplevel');
if (!top.ok) die('not a git repository');
process.chdir(top.out);

function defaultBranch() {
  const local = git('symbolic-ref', '--short', 'refs/remotes/origin/HEAD').out;
  if (local.startsWith('origin/')) return local.slice('origin/'.length);
  const m = git('ls-remote', '--symref', 'origin', 'HEAD').out.match(/^ref: refs\/heads\/(\S+)\s+HEAD/m);
  return m ? m[1] : die('cannot find the default branch: is origin reachable?');
}

function push(...args) {
  for (let i = 0; ; i++) {
    const r = git('push', '-q', ...args);
    if (r.ok) return;
    if (i === 3 || /rejected|denied|forbidden|403|protected|declined/i.test(r.err)) die(`push failed:\n${r.err}`);
    sleep(2 ** (i + 1));
  }
}

// GitHub deletes merged branches, so a branch that was pushed but is gone from origin had its PR merged.
// Replay only the commits made since the last push onto the latest default branch. The last push is the upstream ref,
// or, if something pruned that ref, the commit `save` recorded in branch.<name>.kitpushed.
function restartIfMerged(def) {
  const b = branch();
  if (!b || b === def) return;
  const base = git('rev-parse', '-q', '--verify', '@{u}').out || git('config', `branch.${b}.kitpushed`).out;
  if (!base || !git('cat-file', '-e', `${base}^{commit}`).ok) return; // never pushed
  const ref = git('config', `branch.${b}.merge`).out || `refs/heads/${b}`;
  const r = git('ls-remote', '--exit-code', 'origin', ref);
  if (r.ok && r.out.split('\n').some((l) => l.endsWith(`\t${ref}`))) return;
  if (!r.ok && r.code !== 2) die(`cannot reach origin:\n${r.err}`);
  must('fetch', '-q', 'origin', def);
  // Forget the old push first, so a retry after a conflict or failed push can't replay merged commits again.
  git('config', '--unset', `branch.${b}.kitpushed`);
  git('branch', '--unset-upstream');
  const rb = git('rebase', '-q', '--autostash', '--onto', 'FETCH_HEAD', base);
  if (!rb.ok) die(`Your branch's PR merged. Replaying new commits onto ${def} hit a conflict: resolve it and run \`git rebase --continue\` (don't abort), then save again.\n${rb.err || rb.out}`);
  console.log(`PR merged: restarted ${b} on the latest ${def}, keeping only unmerged commits.`);
}

// First line of every handoff note on origin, labelled by the branch that owns it ("merged" if on the default branch).
// Copies of other branches' notes, including ones already folded in at a release, are skipped.
function summaries(def, own) {
  const refs = git('for-each-ref', '--format=%(refname:short)', 'refs/remotes/origin').out.split('\n')
    .filter((r) => r.startsWith('origin/') && r !== 'origin/HEAD');
  const onDefault = new Set(git('ls-tree', '-r', '--name-only', `origin/${def}`, '--', HANDOFF).out.split('\n'));
  const lines = [];
  const seen = new Set();
  const grep = refs.length ? git('grep', '-n', '-I', '', ...refs, '--', HANDOFF).out : '';
  for (const line of grep.split('\n')) {
    const m = line.match(/^origin\/([^:]+):([^:]+):1:(.*)$/);
    if (!m) continue;
    const [, ref, file, summary] = m;
    const s = noteSlug(file);
    if (!s || s === own || seen.has(file)) continue;
    const label = onDefault.has(file) ? 'merged' : slug(ref) === s ? ref : null;
    if (!label) continue;
    seen.add(file);
    lines.push(`${label}: ${summary.trim()} (${file})`);
  }
  return lines.length ? lines : ['(none)'];
}

function start() {
  const def = defaultBranch();
  restartIfMerged(def);
  must('fetch', '-q', '--prune', 'origin', '+refs/heads/*:refs/remotes/origin/*');
  const b = branch();
  const own = b && b !== def ? slug(b) : null;
  const out = [`default: ${def}, branch: ${b || '(detached)'}`];
  if (!own) out.push('On the default branch: create a branch before committing.');
  else {
    const frag = `changelog.d/${own}.md`;
    const mine = fs.existsSync(HANDOFF) && fs.readdirSync(HANDOFF).find((f) => noteSlug(f) === own);
    out.push(`fragment: ${frag}${fs.existsSync(frag) ? '' : ' (create with: node scripts/changelog.cjs new)'}`);
    out.push(`note: ${HANDOFF}/${mine || `${today()}-${own}.md (create)`}`);
  }
  const notes = NOTES_FILES.find((f) => fs.existsSync(f));
  if (notes) out.push('', `=== ${notes} ===`, fs.readFileSync(notes, 'utf8').trim());
  out.push('', '=== handoff notes on other branches ===', ...summaries(def, own));
  console.log(out.join('\n'));
}

function save(argv) {
  let allowDefault = false;
  let tag = null;
  const pos = [];
  for (let i = 0; i < argv.length; i++) {
    if (argv[i] === '--default') allowDefault = true;
    else if (argv[i] === '--tag') tag = argv[++i] || die('--tag needs a value');
    else pos.push(argv[i]);
  }
  const [msg, ...paths] = pos;
  if (!msg) die('usage: node scripts/session.cjs save [--default] [--tag <tag>] "<message>" [paths...]');
  const def = defaultBranch();
  const b = branch() || die('detached HEAD: check out a branch first');
  if (b === def && !allowDefault) die(`On ${def}: create a branch first (pass --default only when asked to push to ${def}).`);
  const missing = paths.filter((p) => !fs.existsSync(p) && !git('ls-files', '--', p).out);
  if (missing.length) console.log(`Skipped (no such file): ${missing.join(' ')}`);
  const present = paths.filter((p) => !missing.includes(p));
  if (present.length) must('add', '--', ...present);
  if (!git('diff', '--cached', '--quiet').ok) must('commit', '-q', '-m', msg);
  restartIfMerged(def);
  push('-u', 'origin', 'HEAD');
  git('config', `branch.${b}.kitpushed`, must('rev-parse', 'HEAD'));
  if (tag) { must('tag', tag); push('origin', `refs/tags/${tag}`); }
  console.log(`${b} @ ${must('rev-parse', '--short', 'HEAD')}: pushed${tag ? `, tag ${tag}` : ''}`);
  const left = git('status', '-s').out;
  if (left) console.log(`Not committed (stage what you missed; add the rest to .gitignore):\n${left}`);
}

function sync() {
  const def = defaultBranch();
  must('fetch', '-q', 'origin', def);
  for (let attempt = 0; ; attempt++) {
    const r = git('merge', '-q', '--no-edit', 'FETCH_HEAD');
    if (r.ok) { console.log(`Merged the latest ${def}.`); return; }
    if (attempt || !/untracked working tree files would be overwritten/.test(r.err)) die(`merge failed:\n${r.err || r.out}`);
    // Untracked files identical to the incoming ones (e.g. a hand-copied CLAUDE.md) are safe to remove.
    const blocked = [...r.err.matchAll(/^\t(.+)$/gm)].map((m) => m[1].trim());
    const differ = blocked.filter((f) => git('show', `FETCH_HEAD:${f}`).out !== fs.readFileSync(f, 'utf8').trim());
    if (differ.length) die(`merge blocked by untracked files that differ from ${def}:\n${differ.join('\n')}`);
    blocked.forEach((f) => fs.unlinkSync(f));
  }
}

const [cmd, ...rest] = process.argv.slice(2);
if (cmd === 'start') start();
else if (cmd === 'save') save(rest);
else if (cmd === 'sync') sync();
else die('usage: node scripts/session.cjs start | save [--default] [--tag <tag>] "<message>" [paths...] | sync');
