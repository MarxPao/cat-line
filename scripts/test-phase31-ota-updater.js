/**
 * scripts/test-phase31-ota-updater.js
 * Valida o sistema de atualização Over-The-Air (OTA) nativo Android + JS + Manifesto em docs/ota/.
 */
const assert = require('assert');
const crypto = require('crypto');
const fs = require('fs');
const path = require('path');

console.log('=== INICIANDO TESTES DO ATUALIZADOR OTA NATIVO ===\n');

const root = path.join(__dirname, '..');
const read = (p) => fs.readFileSync(path.join(root, p), 'utf8');

const updaterJava = read('android-src/com/catline/app/OtaUpdater.java');
const bridgeJava = read('android-src/com/catline/app/OtaBridge.java');
const buildApk = read('scripts/build-apk.js');
const appJs = read('web-preview/app.js');

// 1. Contrato de segurança do OtaUpdater.java
assert.ok(updaterJava.includes('https://marxpao.github.io/cat-line/ota/version.json'), 'Manifesto deve apontar para GitHub Pages oficial');
assert.ok(updaterJava.includes('ALLOWED_PREFIX = "https://marxpao.github.io/cat-line/"'), 'URLs de download devem ser restritas ao GitHub Pages');
assert.ok(updaterJava.includes('file:///android_asset/'), 'WebView deve preservar baseUrl file:///android_asset/ para manter localStorage');
assert.ok(updaterJava.includes('MessageDigest.getInstance("SHA-256")'), 'Bundle OTA deve validar checksum SHA-256');
assert.ok(updaterJava.includes('KEY_BOOT_STRIKES') && updaterJava.includes('strikes >= 2'), 'Rollback automático em caso de falha de boot deve existir');
console.log('✓ 1. Segurança, origem preservada, SHA-256 e rollback validados em OtaUpdater.java');

// 2. Contrato JavaScript @JavascriptInterface em OtaBridge.java
const ifaceMethods = [...bridgeJava.matchAll(/@JavascriptInterface\s+public\s+\w+\s+(\w+)\(/g)].map(m => m[1]);
['markBootOk', 'getStatus', 'checkNow', 'applyUpdateNow', 'resetToEmbedded'].forEach(m => {
  assert.ok(ifaceMethods.includes(m), `OtaBridge.java deve expor ${m}`);
});
console.log('✓ 2. Ponte OtaBridge.java expõe todos os métodos: ' + ifaceMethods.join(', '));

// 3. Integração no build-apk.js e app.js
assert.ok(buildApk.includes('addJavascriptInterface(new OtaBridge(this, webView), "AndroidOta")'), 'MainActivity deve registrar AndroidOta');
assert.ok(buildApk.includes('OtaUpdater.loadIntoWebView(this, webView)'), 'MainActivity deve inicializar via OtaUpdater');
assert.ok(buildApk.includes('OtaUpdater.checkInBackground(this, webView, false)'), 'MainActivity deve checar OTA em segundo plano');
assert.ok(appJs.includes('initOtaBridge()') && appJs.includes('window.onCatLineOtaReady') && appJs.includes('applyOtaUpdateNow()'), 'app.js deve integrar ciclo OTA');
console.log('✓ 3. Integração em MainActivity (build-apk.js) e app.js validada');

// 4. Integridade do pacote OTA gerado em docs/ota/
const manifestPath = path.join(root, 'docs', 'ota', 'version.json');
const bundlePath = path.join(root, 'docs', 'ota', 'bundle.html');
assert.ok(fs.existsSync(manifestPath), 'docs/ota/version.json deve existir');
assert.ok(fs.existsSync(bundlePath), 'docs/ota/bundle.html deve existir');

const manifest = JSON.parse(fs.readFileSync(manifestPath, 'utf8'));
const bundleBuf = fs.readFileSync(bundlePath);
const actualSha = crypto.createHash('sha256').update(bundleBuf).digest('hex');
const appVerMatch = appJs.match(/const\s+APP_VERSION\s*=\s*['"]([^'"]+)['"]/);

assert.strictEqual(manifest.version, appVerMatch[1], 'Versão no manifesto OTA deve coincidir com APP_VERSION');
assert.strictEqual(manifest.sha256, actualSha, 'Checksum SHA-256 do bundle OTA deve bater exatamente');
assert.strictEqual(manifest.size, bundleBuf.length, 'Tamanho do bundle OTA deve bater exatamente');
assert.strictEqual(manifest.url, 'https://marxpao.github.io/cat-line/ota/bundle.html', 'URL do bundle OTA deve apontar para GitHub Pages');
assert.ok(bundleBuf.length > 50000, 'Bundle OTA deve estar íntegro');
console.log(`✓ 4. Pacote OTA v${manifest.version} validado (SHA-256: ${actualSha.slice(0, 16)}..., ${(bundleBuf.length / 1024).toFixed(1)} KB)`);

console.log('\n=== TODOS OS TESTES DO ATUALIZADOR OTA PASSARAM COM 100% DE SUCESSO! ===');
