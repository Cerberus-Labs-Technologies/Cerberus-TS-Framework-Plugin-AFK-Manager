import fs from 'node:fs/promises';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';
import { spawn, execFileSync } from 'node:child_process';
import readline from 'node:readline';
import assert from 'node:assert/strict';
const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const [frameworkLib, playwrightModule] = process.argv.slice(2);
assert.ok(frameworkLib && playwrightModule, 'Usage: node tools/check-integration.mjs <framework-lib> <playwright-index.mjs>');
const { chromium, expect } = await import(pathToFileURL(path.resolve(playwrightModule)));
const classes = await fs.mkdtemp(path.join(os.tmpdir(), 'afk-classes-'));
const java = name => process.env.JAVA_HOME ? path.join(process.env.JAVA_HOME, 'bin', name) : name;
const separator = process.platform === 'win32' ? ';' : ':';
execFileSync(java('javac'), ['-cp', path.join(frameworkLib, '*'), '-d', classes, path.join(root, 'tools/AfkIntegration.java')], { stdio: 'inherit' });
const child = spawn(java('java'), ['-cp', [classes, path.join(frameworkLib, '*')].join(separator), 'AfkIntegration', process.env.AFK_TEST_PORT || '5181'], { stdio: ['pipe', 'pipe', 'pipe'] });
let readyResolve, readyReject, pending;
const ready = new Promise((resolve,reject) => { readyResolve=resolve; readyReject=reject; });
const lines = readline.createInterface({ input: child.stdout });
let dump;
lines.on('line', line => {
  if (line.startsWith('READY ')) readyResolve(line.slice(6));
  else if (line.startsWith('DUMP ')) dump=JSON.parse(line.slice(5));
  else if (line==='DONE') { pending?.(); pending=undefined; }
});
child.stderr.on('data', data => process.stderr.write(data));
child.on('exit', code => { readyReject(new Error('Harness exited: '+code)); pending?.(); });
async function input(line) { await new Promise(resolve => { pending=resolve; child.stdin.write(line+'\n'); }); }
const checks=[];let browser, meta;
async function check(name,work) { await work(); checks.push({name,passed:true}); console.log('PASS '+name); }
try {
  const timer=setTimeout(()=>readyReject(new Error('Harness startup timed out')),30000);
  try { meta=JSON.parse(await fs.readFile(await ready,'utf8')); } finally { clearTimeout(timer); }
  const api=async (endpoint,method='GET',body,token=meta.admin) => fetch(meta.url+endpoint,{method,body,headers:{...(token?{Authorization:'Bearer '+token}:{}),...(body?{'Content-Type':'application/java-archive'}:{})}});
  const status=async()=>{const r=await api('/api/plugins/afk-manager/status');assert.equal(r.status,200);return r.json();};
  await check('Plugin JAR uploads and enables in the real framework without restart',async()=>{
    const r=await api('/api/web/plugins/upload?filename=afk-manager-1.0.0.jar','POST',await fs.readFile(path.join(root,'build/libs/afk-manager-1.0.0.jar')));
    assert.equal(r.status,201,await r.clone().text());
    const enable=await api('/api/web/plugins/afk-manager/enable','POST');assert.equal(enable.status,200,await enable.clone().text());
    await expect.poll(async()=>(await status()).clients.length).toBe(2);
    await input('dump');assert.equal(dump.channels['9'],'AFK');assert.deepEqual([...dump.moves].sort(),['11:9','12:9']);
  });
  await check('Status is protected and read-only tokens cannot reload',async()=>{
    assert.equal((await api('/api/plugins/afk-manager/status','GET',undefined,null)).status,401);
    assert.equal((await api('/api/plugins/afk-manager/status','GET',undefined,meta.read)).status,200);
    assert.equal((await api('/api/plugins/afk-manager/status/reload','POST',undefined,meta.read)).status,401);
  });
  await check('Chat permissions reject admin commands until permission is granted',async()=>{
    await input('chat !afkreload');await input('dump');assert.match(dump.messages.at(-1).msg,/Berechtigung/);
    await input('admin');await input('chat !afkstatus');await input('dump');assert.match(dump.messages.at(-1).msg,/AFK-Manager: aktiv/);
  });
  await check('AFK and back commands move only the issuing voice client',async()=>{
    await input('chat !afk');assert.equal((await status()).clients.length,3);
    await input('chat !zurueck');assert.equal((await status()).clients.length,2);
    await input('dump');assert.deepEqual(dump.moves.slice(-2),['10:9','10:2']);assert.match(dump.messages.at(-1).msg,/Willkommen zurück/);
  });
  browser=await chromium.launch({headless:true,...(process.env.CERBERUS_BROWSER?{executablePath:process.env.CERBERUS_BROWSER}:{}),args:['--use-angle=swiftshader','--enable-unsafe-swiftshader']});
  const page=await browser.newPage({viewport:{width:1440,height:1100},locale:'de-DE',reducedMotion:'reduce'});
  const errors=[];page.on('pageerror',error=>errors.push(error.message));
  async function nav(name) {
    const toggle=page.getByRole('button',{name:'Navigation öffnen',exact:true});if(await toggle.isVisible())await toggle.click();
    await page.getByRole('navigation',{name:'Hauptnavigation'}).getByRole('link',{name,exact:true}).click();
  }
  await check('Web page shows real AFK reasons and previous channels',async()=>{
    await page.goto(meta.url);await page.getByLabel('Zugriffstoken',{exact:true}).fill(meta.admin);await page.getByRole('button',{name:'Mit Token anmelden',exact:true}).click();
    await nav('AFK-Manager');await expect(page.locator('[data-plugin-page="afk-manager/status"] [data-count]')).toHaveText('2');
    await expect(page.locator('[data-plugin-page="afk-manager/status"] tbody')).toContainText('Away');
    await expect(page.locator('[data-plugin-page="afk-manager/status"] tbody')).toContainText('Inaktiv');
  });
  for(const width of [1440,768,390,320]) await check('AFK page fits '+width+'px',async()=>{
    await page.setViewportSize({width,height:1100});assert.ok(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth+1));
    if(width===390)await page.screenshot({path:path.join(root,'build/afk-mobile.png'),fullPage:true});
  });
  await check('Invalid reload leaves running settings untouched and recovery works',async()=>{
    await input('invalid-config');const response=await api('/api/plugins/afk-manager/status/reload','POST');assert.equal(response.status,400);
    assert.equal((await status()).settings.idleSeconds,900);
    await input('valid-config');await page.getByRole('button',{name:'Konfiguration neu laden',exact:true}).click();
    await expect(page.locator('[data-plugin-page="afk-manager/status"] [data-rules]')).toContainText('10 Minuten');
  });
  await check('Automatically moved clients return when away and idle clear',async()=>{
    // Reload changed grace to its bundled default; set it to zero for a quick deterministic test.
    await fs.writeFile(path.join(meta.data,'plugins/afk-manager/config.yml'),'check-interval-seconds: 5\nreturn-grace-seconds: 0\nignore:\n  unique-ids: [external-bot]\n');
    assert.equal((await api('/api/plugins/afk-manager/status/reload','POST')).status,200);
    await input('active');await expect.poll(async()=>(await status()).clients.length,{timeout:15000}).toBe(0);
    await input('dump');assert.ok(dump.moves.includes('11:2'));assert.ok(dump.moves.includes('12:3'));
  });
  await check('Disable removes web routes and cancels scans; re-enable preserves configuration',async()=>{
    assert.equal((await api('/api/web/plugins/afk-manager/disable','POST')).status,200);
    assert.equal((await api('/api/plugins/afk-manager/status')).status,404);
    await expect(page.getByRole('navigation',{name:'Hauptnavigation'}).getByRole('link',{name:'AFK-Manager',exact:true})).toHaveCount(0,{timeout:15000});
    assert.equal((await api('/api/web/plugins/afk-manager/enable','POST')).status,200);
    assert.equal((await status()).settings.checkIntervalSeconds,5);
  });
  assert.deepEqual(errors,[]);
  await fs.mkdir(path.join(root,'docs'),{recursive:true});
  await fs.writeFile(path.join(root,'docs/integration-validation.json'),JSON.stringify({mode:'isolated-real-framework',frameworkCommit:'6be3006',checks,browserErrors:errors},null,2)+'\n');
} finally {
  await browser?.close();child.stdin.write('stop\n');
  const stop=setTimeout(()=>child.kill('SIGTERM'),5000);
  if(child.exitCode===null)await new Promise(resolve=>child.once('exit',resolve));clearTimeout(stop);
}
