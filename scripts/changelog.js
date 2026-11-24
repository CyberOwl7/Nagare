#!/usr/bin/env node
// Changelog fragments, so parallel branches never conflict on CHANGELOG.md.
//   node scripts/changelog.js new            create changelog.d/<branch>.md for the current branch
//   node scripts/changelog.js release X.Y.Z  merge all fragments into CHANGELOG.md under "## X.Y.Z" and delete them
'use strict';
const fs = require('fs');
const path = require('path');
const { execSync } = require('child_process');

const root = path.resolve(__dirname, '..');
const dir = path.join(root, 'changelog.d');
const changelog = path.join(root, 'CHANGELOG.md');
const SECTIONS = ['Added', 'Changed', 'Fixed'];

function fragments() {
  return fs.readdirSync(dir).filter((f) => f.endsWith('.md') && f !== 'README.md').sort();
}

function cmdNew() {
  const branch = execSync('git rev-parse --abbrev-ref HEAD', { cwd: root }).toString().trim();
  const file = path.join(dir, branch.replace(/\//g, '-') + '.md');
  if (fs.existsSync(file)) return console.log(`${path.relative(root, file)} already exists`);
  fs.writeFileSync(file, SECTIONS.map((s) => `### ${s}\n`).join('\n'));
  console.log(`Created ${path.relative(root, file)}`);
}

function cmdRelease(version) {
  if (!/^\d+\.\d+\.\d+$/.test(version || '')) throw new Error('Usage: changelog.js release X.Y.Z');
  const merged = Object.fromEntries(SECTIONS.map((s) => [s, []]));
  const files = fragments();
  for (const f of files) {
    let current = null;
    for (const line of fs.readFileSync(path.join(dir, f), 'utf8').split('\n')) {
      const h = line.match(/^###\s+(\w+)/);
      if (h) { current = SECTIONS.includes(h[1]) ? h[1] : null; continue; }
      if (current && line.trim()) merged[current].push(line);
    }
  }
  const date = new Date().toISOString().slice(0, 10);
  let section = `## ${version} - ${date}\n`;
  for (const s of SECTIONS) if (merged[s].length) section += `\n### ${s}\n${merged[s].join('\n')}\n`;
  const old = fs.readFileSync(changelog, 'utf8');
  const marker = old.indexOf('\n## ');
  const updated = marker === -1 ? `${old.trimEnd()}\n\n${section}` : `${old.slice(0, marker + 1)}${section}\n${old.slice(marker + 1)}`;
  fs.writeFileSync(changelog, updated);
  for (const f of files) fs.unlinkSync(path.join(dir, f));
  console.log(`CHANGELOG.md: added ${version} from ${files.length} fragment(s)`);
}

const [cmd, arg] = process.argv.slice(2);
if (cmd === 'new') cmdNew();
else if (cmd === 'release') cmdRelease(arg);
else { console.error('Usage: changelog.js new | release X.Y.Z'); process.exit(1); }
