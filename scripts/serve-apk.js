#!/usr/bin/env node
// Serves ONE APK file on the local network so a phone on the same Wi-Fi can download and install it (no USB or
// debugging needed). Used by scripts/run.ps1 send-apk ("Send APK to phone.cmd"/".sh").
// Usage: node scripts/serve-apk.js <path-to-apk> [port]
// Stops by itself after the download, after 10 minutes, or on Ctrl+C.
'use strict';
const http = require('http');
const fs = require('fs');
const os = require('os');
const path = require('path');

const apk = process.argv[2];
if (!apk || !fs.existsSync(apk)) { console.error('APK not found: ' + apk); process.exit(1); }
const PORT = Number(process.argv[3] || process.env.NAGARE_SEND_PORT || 8080);
const NAME = path.basename(apk);
const URL_PATH = '/' + encodeURIComponent(NAME);

function lanAddresses() {
  const out = [];
  for (const list of Object.values(os.networkInterfaces())) {
    for (const a of list || []) {
      if (a.family === 'IPv4' && !a.internal && !a.address.startsWith('169.254.')) out.push(a.address);
    }
  }
  const isHome = (ip) => /^(192\.168\.|10\.|172\.(1[6-9]|2\d|3[01])\.)/.test(ip);
  return out.sort((x, y) => Number(isHome(y)) - Number(isHome(x)));
}

const server = http.createServer((req, res) => {
  if (req.url.split('?')[0] !== URL_PATH) {
    res.writeHead(302, { Location: URL_PATH });
    return res.end();
  }
  const size = fs.statSync(apk).size;
  res.writeHead(200, {
    'Content-Type': 'application/vnd.android.package-archive',
    'Content-Length': size,
    'Content-Disposition': 'attachment; filename="' + NAME + '"',
  });
  if (req.method === 'HEAD') return res.end();
  fs.createReadStream(apk).pipe(res);
  res.on('finish', () => {
    console.log('\nThe phone downloaded the APK. Open the downloaded file (or its notification) on the phone and tap Install.');
    setTimeout(() => process.exit(0), 3000);
  });
});

server.on('error', (e) => {
  console.error(e.code === 'EADDRINUSE'
    ? 'Port ' + PORT + ' is already in use. Close the other window and try again, or set NAGARE_SEND_PORT.'
    : String(e));
  process.exit(1);
});

server.listen(PORT, '0.0.0.0', () => {
  const ips = lanAddresses();
  console.log('Serving ' + NAME + ' (' + (fs.statSync(apk).size / 1048576).toFixed(1) + ' MB)');
  console.log('\nOn the phone (same Wi-Fi as this computer), open this link in the browser:\n');
  if (ips.length === 0) console.log('  No network address found. Is this computer on Wi-Fi or LAN?');
  for (const ip of ips) console.log('  http://' + ip + ':' + PORT + URL_PATH);
  console.log('\nIf Windows asks about the firewall, allow Node.js on PRIVATE networks.');
  console.log('First time only: Android asks to allow your browser to install apps; allow it.');
  console.log('Waiting for the phone... (Ctrl+C to cancel; stops by itself after 10 minutes)');
  setTimeout(() => { console.log('\nTimed out, server stopped.'); process.exit(0); }, 10 * 60 * 1000);
});
