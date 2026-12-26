// Run only on a disposable emulator with both APKs installed. No ADB access in either APK.
const assert = require('node:assert/strict');
const {execFileSync} = require('node:child_process');
const {writeFileSync, mkdirSync} = require('node:fs');
const {join} = require('node:path');
const {setTimeout: wait} = require('node:timers/promises');
const {PNG} = require('pngjs');
const jsQR = require('jsqr');
const {chromium} = require('playwright-core');

const [, , serial, output] = process.argv;
assert.match(serial, /^emulator-\d+$/);
if (output) mkdirSync(output, {recursive: true});
const adb = (...args) => execFileSync('adb', ['-s', serial, ...args], {timeout: 20000, maxBuffer: 10000000});
const shell = (...args) => adb('shell', ...args).toString().trim();
const screenshot = () => adb('exec-out', 'screencap', '-p');
const capture = (name, bytes = screenshot()) => {
    if (output) writeFileSync(join(output, name + '.png'), bytes);
};
const currentIme = () => shell('settings', 'get', 'secure', 'default_input_method');
const ui = () => shell('uiautomator dump /data/local/tmp/tvinput.xml >/dev/null && cat /data/local/tmp/tvinput.xml');
async function keys(...codes) {
    for (const code of codes) shell('input', 'keyevent', String(code));
    await wait(500);
}
const [ok, left, right, up, down, back] = [23, 21, 22, 19, 20, 4];
async function openSample() {
    shell('am', 'start', '-W', '-S', '-n', 'example.tvsearch/.SearchActivity');
    await wait(600);
}

async function submit(expectedLimit, text) {
    let code;
    for (let attempt = 0; attempt < 8; attempt++) {
        const bytes = screenshot();
        const {data, width, height} = PNG.sync.read(bytes);
        code = jsQR(data, width, height, {inversionAttempts: 'dontInvert'});
        if (code) {
            capture('scan-' + expectedLimit, bytes);
            break;
        }
        await wait(400);
    }
    assert.ok(code, 'No readable QR code');
    const url = new URL(code.data);
    assert.match(url.hostname, /^10\.0\.2\.\d+$/);
    assert.equal(url.protocol, 'http:');
    assert.ok(url.hash && url.port);
    const {hostname, port} = url;
    const added = adb('emu', 'redir', 'add', `tcp:${port}:${port}`).toString();
    assert.match(added, /^OK/);
    let browser;
    try {
        browser = await chromium.launch({channel: 'chrome', args: [
            `--host-resolver-rules=MAP ${hostname} 127.0.0.1`, '--no-proxy-server'
        ]});
        const page = await browser.newPage({viewport: {width: 390, height: 844}, isMobile: true});
        page.setDefaultTimeout(10000);
        await page.goto(url.href, {waitUntil: 'domcontentloaded', timeout: 30000});
        assert.equal(page.url(), url.origin + '/');
        const field = page.locator('textarea');
        const button = page.locator('button');
        assert.equal(await field.getAttribute('data-limit'), String(expectedLimit));
        const shot = async (name) => { if (output) await page.screenshot({path: join(output, name + '.png')}); };
        await field.fill('字'.repeat(expectedLimit - 1) + '🎬');
        await button.click();
        assert.equal(await field.getAttribute('aria-invalid'), 'true');
        if (expectedLimit === 64) await shot('over-limit');
        await field.fill(text);
        assert.equal(await field.getAttribute('aria-invalid'), 'false');
        if (expectedLimit === 64) await shot('phone');
        await button.click();
        await page.getByText('已提交给电视输入法，请在电视上确认。').waitFor();
        if (expectedLimit === 64) await shot('sent');
        await wait(1200);
        const reachable = await page.evaluate(async () => {
            try {
                await fetch('/', {cache: 'no-store', signal: AbortSignal.timeout(3000)});
                return true;
            } catch { return false; }
        });
        assert.equal(reachable, false, 'Used session still reachable');
    } finally {
        await browser?.close();
        adb('emu', 'redir', 'del', `tcp:${port}`);
    }
}

async function run() {
    const ime = currentIme();
    await openSample();
    capture('sample');
    await keys(right, ok);
    const local = ui();
    assert.ok(local.includes('接收应用：example.tvsearch') && !local.includes('手机输入'), 'Keyboard-only mode');
    await keys(left, ok, right, ok);
    capture('keyboard');
    await keys(down, down, down, right, right, right, right, ok);
    assert.ok(ui().includes('text="qw"'), 'Local result');
    await keys(ok, ok, back);
    const canceled = ui();
    assert.ok(canceled.includes('text="qw"') && canceled.includes('已取消'), 'Cancel must preserve query');
    capture('canceled');
    console.log('PASS keyboard + cancel');

    await keys(down, ok);
    await keys(left, right, ok, ok, ok, ok, ok);
    const masked = ui();
    assert.ok(masked.includes('接收应用：example.tvsearch') && masked.includes('text="•••••"') &&
        !masked.includes('wwwww') && !masked.includes('手机输入') && !masked.includes('扫码'), 'Local masked password');
    await keys(down, down, down, right, right, right, ok);
    assert.ok(ui().includes('text="••••"'), 'One password character erased');
    shell('input', 'keyevent', '--longpress', String(ok));
    await wait(500);
    assert.ok(ui().includes('text="••"'), 'Held erase removes two characters');
    await keys(right, ok);
    const received = ui();
    assert.ok(received.includes('已收到 2 位测试密码') && received.includes('text="qw"'), 'Separate password result');
    capture('password-result');
    await keys(ok);
    assert.ok(ui().includes('text="0 / 128"'), 'No password draft restored');
    await keys(ok, back);
    const aborted = ui();
    assert.ok(aborted.includes('已取消密码输入') && aborted.includes('text="qw"'), 'Cancel without a password result');
    assert.equal(currentIme(), ime);
    console.log('PASS password masking + erase + result + cancel');

    await openSample();
    await keys(right, ok);
    await keys(down, down, down, right, ok, up, up, up, ok);
    capture('uppercase');
    await keys(down, down, down, left, ok, up, up, up, ok);
    await keys(down, down, right, right, right, ok);
    capture('symbols');
    await keys(down, left, ok, up, up, up, ok);
    await keys(down, down, down, right, right, right, right, ok);
    assert.ok(ui().includes('text="E2?Q"'), 'Key actions and case must survive page changes');
    console.log('PASS uppercase + symbols + return to uppercase');

    await openSample();
    await keys(ok, right, right, right, right);
    shell('input', 'keyevent', '--longpress', String(ok));
    await keys(down, down, down, ok, up, up, up, ok);
    assert.ok(ui().includes('text="t t"'), 'Hold must not repeat letters; return from space to t, not y');
    await keys(down, down, down, right);
    shell('input', 'keyevent', '--longpress', String(ok));
    await wait(400);
    assert.ok(ui().includes('text="1 / 64"'), 'Holding backspace deletes more than one character');
    await keys(back);
    console.log('PASS vertical anchor + held keys');

    await openSample();
    await keys(right, right, ok);
    assert.ok(ui().includes('开启扫码'), 'QR mode must wait for permission');
    capture('qr-consent');
    await keys(ok);
    await wait(1500);
    assert.ok(ui().includes('扫码输入'), 'Pairing must open before cancel');
    await keys(back);
    assert.ok(ui().includes('开启扫码'), 'Back should close only pairing');
    await keys(ok);
    const film = '沙丘 2 / Dune';
    await submit(64, film);
    const review = ui();
    assert.ok(review.includes(film) && review.includes('确认发送') && review.includes('重新扫码替换文字'), 'Review before replacing or submitting');
    capture('review');
    await keys(left, ok);
    assert.ok(ui().includes('剩余 '), 'Replacement scan should open');
    await keys(back);
    assert.ok(ui().includes(film), 'Canceling a replacement must preserve the draft');
    await keys(right, ok);
    const result = ui();
    assert.ok(result.includes(film) && result.includes('已收到文字'), 'QR result');
    capture('result');
    console.log('PASS QR + review + result');

    await openSample();
    await keys(ok);
    const mixed = ui();
    assert.ok(mixed.includes('手机输入') && mixed.includes('text="q"'), 'Mixed keyboard');
    capture('both');
    await keys(left);
    assert.match(ui(), /resource-id="dev.tvinput:id\/phone"[^>]*selected="true"/, 'Left selects phone without starting a session');
    capture('selected');
    await keys(ok);
    const time = () => ui().match(/剩余 (\d):(\d\d)/)?.slice(1).join('');
    const first = time();
    await wait(1200);
    assert.ok(Number(time()) < Number(first), 'Left + OK opens a live countdown');
    await keys(back, right, down, left, right, ok);
    assert.ok(ui().includes('text="1 / 64"'), 'Cancel and return to the same row');
    await keys(left, ok);
    await submit(63, '中文🎬');
    capture('mixed-review');
    await keys(left, ok, right, ok);
    assert.ok(ui().includes('text="a中文"'), 'Return to a, append, and delete a supplementary code point');
    assert.equal(currentIme(), ime);
    console.log('PASS mixed mode + UTF-16 + unchanged default IME:', ime);

    if (ime === 'dev.tvinput/.TvInputService') {
        await openSample();
        await keys(right, right, right, ok);
        await wait(600);
        capture('ime');
        await keys(ok);
        await keys(back, right, ok);
        assert.ok(ui().includes('text="q" resource-id="example.tvsearch:id/query"'), 'Back from QR must preserve the IME and Right returns to q');
        await keys(left, ok);
        await submit(1024, film);
        const query = ui();
        assert.ok(query.includes('q' + film) && !query.includes('收到搜索动作'), 'IME must not search automatically');
        await keys(ok);
        assert.ok(ui().includes('收到搜索动作：q' + film), 'Explicit search');
        console.log('PASS IME preselection + search');
    }
}
run().catch(error => {
    capture('failure');
    console.error(error.message.replace(/#[\w-]+/g, '#…'));
    process.exitCode = 1;
}).finally(() => shell('rm', '-f', '/data/local/tmp/tvinput.xml'));
