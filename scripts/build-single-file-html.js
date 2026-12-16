const crypto = require('crypto');
const fs = require('fs');
const path = require('path');

const webDir = path.join(__dirname, '..', 'web-preview');
const indexPath = path.join(webDir, 'index.html');
const cssPath = path.join(webDir, 'style.css');
const clockPath = path.join(webDir, 'clock.js');
const commitmentsConfigPath = path.join(webDir, 'commitments-config.js');
const goalStepEnginePath = path.join(webDir, 'goal-step-engine.js');
const commitmentStateMachinePath = path.join(webDir, 'commitment-state-machine.js');
const delayMetricsEnginePath = path.join(webDir, 'delay-metrics-engine.js');
const rewardLedgerEnginePath = path.join(webDir, 'reward-ledger-engine.js');
const dayClosureEnginePath = path.join(webDir, 'day-closure-engine.js');
const weeklyLogEnginePath = path.join(webDir, 'weekly-log-engine.js');
const backupEnginePath = path.join(webDir, 'backup-engine.js');
const moodEnginePath = path.join(webDir, 'mood-checkin-engine.js');
const stepTemplatesPath = path.join(webDir, 'step-templates.js');
const icsImportPath = path.join(webDir, 'ics-import-engine.js');
const reminderPlannerPath = path.join(webDir, 'reminder-planner.js');
const jsPath = path.join(webDir, 'app.js');
const imgPath = path.join(webDir, 'gatinha_referencia.jpg');
const iconPath = path.join(webDir, 'icon-192.png');

let html = fs.readFileSync(indexPath, 'utf8');
const css = fs.readFileSync(cssPath, 'utf8');
const clockJs = fs.readFileSync(clockPath, 'utf8');
const commitmentsConfigJs = fs.readFileSync(commitmentsConfigPath, 'utf8');
const goalStepEngineJs = fs.readFileSync(goalStepEnginePath, 'utf8');
const commitmentStateMachineJs = fs.readFileSync(commitmentStateMachinePath, 'utf8');
const delayMetricsEngineJs = fs.readFileSync(delayMetricsEnginePath, 'utf8');
const rewardLedgerEngineJs = fs.readFileSync(rewardLedgerEnginePath, 'utf8');
const dayClosureEngineJs = fs.readFileSync(dayClosureEnginePath, 'utf8');
const weeklyLogEngineJs = fs.readFileSync(weeklyLogEnginePath, 'utf8');
const backupEngineJs = fs.readFileSync(backupEnginePath, 'utf8');
const moodEngineJs = fs.readFileSync(moodEnginePath, 'utf8');
const stepTemplatesJs = fs.readFileSync(stepTemplatesPath, 'utf8');
const icsImportJs = fs.readFileSync(icsImportPath, 'utf8');
const reminderPlannerJs = fs.readFileSync(reminderPlannerPath, 'utf8');
const js = fs.readFileSync(jsPath, 'utf8');
const imgBase64 = fs.readFileSync(imgPath).toString('base64');
const imgDataUri = `data:image/jpeg;base64,${imgBase64}`;

if (fs.existsSync(iconPath)) {
  const iconBase64 = fs.readFileSync(iconPath).toString('base64');
  const iconDataUri = `data:image/png;base64,${iconBase64}`;
  html = html.replace(/href="icon-192\.png"/g, () => `href="${iconDataUri}"`);
}

// Substitui imagem por data URI
html = html.replace(/gatinha_referencia\.jpg/g, () => imgDataUri);

// Substitui link css por <style>
html = html.replace('<link rel="stylesheet" href="style.css">', () => `<style>\n${css}\n</style>`);

// Substitui scripts clock.js, commitments-config.js, goal-step-engine.js e app.js por <script> inlined
html = html.replace('<script src="clock.js"></script>', () => `<script>\n${clockJs}\n</script>`);
html = html.replace('<script src="commitments-config.js"></script>', () => `<script>\n${commitmentsConfigJs}\n</script>`);
html = html.replace('<script src="goal-step-engine.js"></script>', () => `<script>\n${goalStepEngineJs}\n</script>`);
html = html.replace('<script src="commitment-state-machine.js"></script>', () => `<script>\n${commitmentStateMachineJs}\n</script>`);
html = html.replace('<script src="delay-metrics-engine.js"></script>', () => `<script>\n${delayMetricsEngineJs}\n</script>`);
html = html.replace('<script src="reward-ledger-engine.js"></script>', () => `<script>\n${rewardLedgerEngineJs}\n</script>`);
html = html.replace('<script src="day-closure-engine.js"></script>', () => `<script>\n${dayClosureEngineJs}\n</script>`);
html = html.replace('<script src="weekly-log-engine.js"></script>', () => `<script>\n${weeklyLogEngineJs}\n</script>`);
html = html.replace('<script src="backup-engine.js"></script>', () => `<script>\n${backupEngineJs}\n</script>`);
html = html.replace('<script src="mood-checkin-engine.js"></script>', () => `<script>\n${moodEngineJs}\n</script>`);
html = html.replace('<script src="step-templates.js"></script>', () => `<script>\n${stepTemplatesJs}\n</script>`);
html = html.replace('<script src="ics-import-engine.js"></script>', () => `<script>\n${icsImportJs}\n</script>`);
html = html.replace('<script src="reminder-planner.js"></script>', () => `<script>\n${reminderPlannerJs}\n</script>`);
html = html.replace('<script src="app.js"></script>', () => `<script>\n${js}\n</script>`);

const outPath = path.join(__dirname, '..', 'CatLine-App.html');
fs.writeFileSync(outPath, html, 'utf8');

// Emite pacote OTA para atualizacao automatica dentro do app Android (GitHub Pages -> docs/ota/)
const versionMatch = js.match(/const\s+APP_VERSION\s*=\s*['"]([^'"]+)['"]/);
const buildApkJs = fs.readFileSync(path.join(__dirname, 'build-apk.js'), 'utf8');
const codeMatch = buildApkJs.match(/android:versionCode="(\d+)"/);
const otaVersion = versionMatch ? versionMatch[1] : '3.11.0';
const minNativeCode = codeMatch ? parseInt(codeMatch[1], 10) : 23;
const otaDir = path.join(__dirname, '..', 'docs', 'ota');
fs.mkdirSync(otaDir, { recursive: true });
const otaBundlePath = path.join(otaDir, 'bundle.html');
fs.writeFileSync(otaBundlePath, html, 'utf8');
const otaBuf = fs.readFileSync(otaBundlePath);
const otaSha = crypto.createHash('sha256').update(otaBuf).digest('hex');
const otaManifest = {
  version: otaVersion,
  sha256: otaSha,
  size: otaBuf.length,
  url: 'https://marxpao.github.io/cat-line/ota/bundle.html',
  minNativeCode
};
fs.writeFileSync(path.join(otaDir, 'version.json'), JSON.stringify(otaManifest, null, 2) + '\n', 'utf8');

console.log('Single-file CatLine-App.html generated successfully at:', outPath);
console.log('OTA bundle + manifest emitted:', otaManifest);
console.log('File size:', (fs.statSync(outPath).size / 1024).toFixed(2), 'KB');
