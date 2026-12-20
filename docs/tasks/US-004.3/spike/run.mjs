import assert from "node:assert/strict";
import { spawn, spawnSync } from "node:child_process";
import { randomBytes, X509Certificate, createHash } from "node:crypto";
import { createRequire } from "node:module";
import { mkdtemp, readFile, realpath, rm, stat } from "node:fs/promises";
import os from "node:os";
import https from "node:https";
import path from "node:path";
import { createInterface } from "node:readline";
import { fileURLToPath } from "node:url";

const fixture = path.dirname(fileURLToPath(import.meta.url));
const require = createRequire(path.resolve(fixture, "../../../../frontend/package.json"));
const { chromium } = require("playwright");
const certPassword = randomBytes(24).toString("hex");
const env = { ...process.env, POS_SPIKE_CERT_PASSWORD: certPassword };
const chrome = "C:/Program Files/Google/Chrome/Application/chrome.exe";
const result = new Map(Array.from({ length: 10 }, (_, i) => ["S-" + String(i + 1).padStart(2,"0"), "NOT RUN"]));
const runHeadful = process.argv.includes("--pwa");
let temp;
let server;
let origin;
let pin;
let currentTest;
let stageName = "SETUP";
const browsers = new Set();

function command(exe, args) {
    const answer = spawnSync(exe, args, { env, encoding: "utf8", windowsHide: true });
    if (answer.error || answer.status !== 0) throw new Error("TOOL_" + exe.toUpperCase() + "_UNAVAILABLE");
    return answer.stdout || answer.stderr;
}

function awaitReady(subprocess) {
    return new Promise((resolve, reject) => {
        const lines = createInterface({ input: subprocess.stdout });
        const timeout = setTimeout(() => reject(new Error("HTTPS_FIXTURE_TIMEOUT")), 30000);
        const fail = () => { clearTimeout(timeout); reject(new Error("HTTPS_FIXTURE_START_FAILED")); };
        subprocess.once("error", fail).once("exit", fail);
        lines.on("line", line => {
            if (!/^READY \d+$/.test(line)) return;
            clearTimeout(timeout);
            subprocess.off("error", fail).off("exit", fail);
            resolve(Number(line.split(" ")[1]));
        });
    });
}

async function setup() {
    await stat(chrome);
    temp = await mkdtemp(path.join(os.tmpdir(), "commerce-pos-spike-"));
    const keystore = path.join(temp, "local.p12");
    const cert = path.join(temp, "local.der");
    command("keytool", ["-genkeypair", "-noprompt", "-alias", "local", "-keyalg", "EC", "-groupname", "secp256r1",
        "-validity", "2", "-dname", "CN=Commerce POS Spike", "-ext", "SAN=ip:127.0.0.1",
        "-storetype", "PKCS12", "-keystore", keystore, "-storepass:env", "POS_SPIKE_CERT_PASSWORD"]);
    command("keytool", ["-exportcert", "-alias", "local", "-keystore", keystore, "-storepass:env",
        "POS_SPIKE_CERT_PASSWORD", "-file", cert]);
    const certificate = new X509Certificate(await readFile(cert));
    pin = createHash("sha256").update(certificate.publicKey.export({ type: "spki", format: "der" })).digest("base64");
    server = spawn("java", [path.join(fixture, "SpikeServer.java"), keystore, fixture],
        { env, windowsHide: true, stdio: ["ignore", "pipe", "ignore"] });
    origin = "https://127.0.0.1:" + await awaitReady(server);
    stageName = "NODE_HTTPS_PROBE";
    await new Promise((resolve, reject) => {
        const request = https.get(origin, { ca: certificate.toString(), timeout: 8000 }, response => {
            response.resume();
            response.on("end", () => response.statusCode === 200 ? resolve() : reject(new Error("HTTPS_PROBE_FAILED")));
        });
        request.on("timeout", () => request.destroy(new Error("HTTPS_PROBE_TIMEOUT"))).on("error", reject);
    });
    console.log("HTTPS: preflight con certificado efímero verificado, solo loopback.");
    console.log("OS " + os.type() + " " + os.release());
    console.log(command("java", ["-version"]).split(/\r?\n/)[0]);
    console.log("Node " + process.version + " | Playwright " + require("playwright/package.json").version);
    console.log("Modo inicial: Chrome headless, dos directorios de perfil persistente sintéticos.");
}

async function launch(name, headless = true) {
    stageName = "CHROME_PROFILE_START";
    const context = await chromium.launchPersistentContext(path.join(temp, name), {
        executablePath: chrome,
        headless,
        timeout: 20000,
        args: ["--ignore-certificate-errors-spki-list=" + pin, "--disable-background-networking", "--no-proxy-server"],
    });
    browsers.add(context);
    context.once("close", () => browsers.delete(context));
    return context;
}

async function tab(context) {
    stageName = "CHROME_NEW_TAB";
    const page = await context.newPage();
    stageName = "CHROME_HTTPS_NAVIGATION";
    await page.goto(origin, { waitUntil: "domcontentloaded", timeout: 15000 });
    stageName = "CHROME_FIXTURE_LOAD";
    await page.waitForFunction(() => Boolean(window.spike), null, { timeout: 10000 });
    assert.equal(await page.evaluate(() => window.isSecureContext), true);
    return page;
}

function call(page, method, ...args) {
    return page.evaluate(({ method, args }) => window.spike[method](...args), { method, args });
}

async function check(id, action) {
    currentTest = id;
    stageName = id;
    await action();
    result.set(id, "PASS");
    currentTest = undefined;
}

async function tests() {
    let a = await launch("profile-a");
    let first = await tab(a);
    let second = await tab(a);
    console.log("Chrome " + (await first.evaluate(() => navigator.userAgent.match(/(?:HeadlessChrome|Chrome)\/([\d.]+)/)?.[1])));
    const cdp = await a.newCDPSession(first);
    console.log("Chrome build " + (await cdp.send("Browser.getVersion")).product);
    await cdp.detach();
    assert.equal(await call(first, "active"), undefined);
    const [initial, simultaneous] = await Promise.all([call(first, "initialize"), call(second, "initialize")]);

    await check("S-01", async () => {
        assert.ok(!initial.privateExtractable);
        assert.equal(initial.pointPrefix, 4);
        assert.equal(initial.pointLength, 65);
        assert.ok(await call(first, "privateExportDenied"));
    });
    await check("S-02", async () => {
        const reopened = await tab(a);
        const recovered = await reopened.evaluate(async () => spike.summary(await spike.active()));
        assert.deepEqual(recovered, initial);
        assert.ok(await call(reopened, "privateExportDenied"));
        await reopened.close();
    });
    await check("S-05", async () => {
        assert.deepEqual(simultaneous, initial);
        assert.deepEqual(await second.evaluate(async () => spike.summary(await spike.active())), initial);
    });
    await check("S-03", async () => {
        assert.equal(await call(first, "proof", await call(first, "challenge", "ENROLL")), "APPLIED");
        assert.equal(await call(first, "proof", await call(first, "challenge", "CHECK")), "APPLIED");
    });

    await check("S-04", async () => {
        await a.close();
        a = await launch("profile-a");
        first = await tab(a);
        second = await tab(a);
        assert.deepEqual(await call(first, "initialize"), initial);
        assert.equal(await call(first, "proof", await call(first, "challenge", "CHECK")), "APPLIED");
    });

    const b = await launch("profile-b");
    const independent = await tab(b);
    let other;
    await check("S-06", async () => {
        other = await call(independent, "initialize");
        assert.notEqual(other.id, initial.id);
        assert.notEqual(other.fingerprint, initial.fingerprint);
        assert.equal(await call(independent, "proof", await call(independent, "challenge", "ENROLL")), "APPLIED");
    });

    await check("S-07", async () => {
        const checkProof = await call(first, "challenge", "CHECK");
        assert.equal(await call(first, "proof", checkProof, { altered: true }), "BAD_PROOF");
        assert.equal(await call(first, "proof", checkProof), "APPLIED");
        assert.equal(await call(first, "proof", checkProof), "USED");
        const expiring = await call(first, "challenge", "CHECK", 2);
        await new Promise(resolve => setTimeout(resolve, 80));
        assert.equal(await call(first, "proof", expiring), "EXPIRED");
    });

    await check("S-08", async () => {
        assert.equal(independent.url(), origin + "/");
        await call(independent, "clearFixtureStorage");
        assert.equal(await call(independent, "active"), undefined);
        const replacement = await call(independent, "initialize");
        assert.notEqual(replacement.id, other.id);
        assert.notEqual(replacement.fingerprint, other.fingerprint);
        assert.equal(await call(independent, "status", replacement.id), "UNREGISTERED");
        assert.ok((await call(independent, "status", other.id)).startsWith("1|"));
    });

    await check("S-09", async () => {
        const [firstCandidate, secondCandidate] = await Promise.all([call(first, "stage"), call(second, "stage")]);
        assert.deepEqual(firstCandidate, secondCandidate);
        assert.notEqual(firstCandidate.fingerprint, initial.fingerprint);
        const [rotation, competing] = await Promise.all([call(first, "challenge", "ROTATE"), call(second, "challenge", "ROTATE")]);
        assert.equal(await call(first, "proof", rotation, { rotate: true, loseResponse: true }), "SIMULATED_RESPONSE_LOSS");
        assert.equal(await call(second, "proof", competing, { rotate: true }), "STALE");
        await a.close();
        a = await launch("profile-a");
        first = await tab(a);
        second = await tab(a);
        assert.deepEqual(await call(first, "initialize"), initial);
        const [generation, fingerprint] = (await call(first, "status", initial.id)).split("|");
        assert.equal(Number(generation), 2);
        assert.equal(fingerprint, firstCandidate.fingerprint);
        assert.equal(await call(first, "promote", Number(generation), fingerprint, "wrong"), "STALE");
        const outcomes = await Promise.all([first, second].map(page =>
            call(page, "promote", Number(generation), fingerprint, initial.fingerprint)));
        assert.equal(outcomes.filter(value => value === "PROMOTED").length, 1);
        assert.ok(outcomes.some(value => ["CURRENT", "CONCURRENT"].includes(value)));
        assert.deepEqual(await call(first, "initialize"), firstCandidate);
        assert.deepEqual(await call(second, "initialize"), firstCandidate);
        assert.equal(await call(first, "proof", await call(first, "challenge", "CHECK")), "APPLIED");
    });
}

let requestId = 0;
function commandPwa(cdp, sessionId, method, params = {}) {
    const id = ++requestId;
    return new Promise((resolve, reject) => {
        const finish = () => {
            clearTimeout(timeout);
            cdp.off("Target.receivedMessageFromTarget", listener);
        };
        const listener = event => {
            if (event.sessionId !== sessionId) return;
            const reply = JSON.parse(event.message);
            if (reply.id !== id) return;
            finish();
            if (reply.error || reply.result.exceptionDetails) return reject(new Error("PWA_RUNTIME_EVALUATION_FAILED"));
            resolve(reply.result);
        };
        const timeout = setTimeout(() => { finish(); reject(new Error("PWA_RUNTIME_TIMEOUT")); }, 13000);
        cdp.on("Target.receivedMessageFromTarget", listener);
        const message = JSON.stringify({ id, method, params });
        cdp.send("Target.sendMessageToTarget", { sessionId, message }).catch(() => {
            finish();
            reject(new Error("PWA_RUNTIME_TRANSPORT_FAILED"));
        });
    });
}
async function evaluatePwa(cdp, sessionId, expression) {
    const reply = await commandPwa(cdp, sessionId, "Runtime.evaluate", { expression, awaitPromise: true, returnByValue: true });
    return reply.result.value;
}
async function pwa() {
    let app;
    let installed = false;
    try {
        app = await launch("profile-pwa", false);
        const normal = await tab(app);
        const identity = await call(normal, "initialize");
        assert.equal(await call(normal, "proof", await call(normal, "challenge", "ENROLL")), "APPLIED");
        const session = await app.newCDPSession(normal);
        const manifestId = origin + "/";
        try {
            await session.send("PWA.install", { manifestId, installUrlOrBundleUrl: manifestId });
            installed = true;
            currentTest = "S-10";
            stageName = "PWA_DISPLAY_SETTING";
            await session.send("PWA.changeAppUserSettings", { manifestId, displayMode: "standalone" });
            stageName = "PWA_LAUNCH";
            const { targetId } = await session.send("PWA.launch", { manifestId });
            stageName = "PWA_TARGET";
            const { sessionId } = await session.send("Target.attachToTarget", { targetId, flatten: false });
            try {
                stageName = "PWA_TARGET_RESUME";
                await commandPwa(session, sessionId, "Runtime.runIfWaitingForDebugger");
                stageName = "PWA_TARGET_STATE";
                const target = await evaluatePwa(session, sessionId, "location.href");
                console.log("PWA target: " + (target === manifestId ? "URL del fixture" : target === "about:blank" ? "ventana en blanco" : "URL inesperada"));
                if (target === "about:blank") {
                    stageName = "PWA_NAVIGATE_FIXTURE";
                    const navigation = await commandPwa(session, sessionId, "Page.navigate", { url: manifestId });
                    assert.ok(!navigation.errorText);
                } else {
                    assert.equal(target, manifestId);
                }
                stageName = "PWA_NAVIGATION";
                let ready = false;
                for (let attempt = 0; !ready && attempt < 40; attempt++) {
                    ready = await evaluatePwa(session, sessionId, "Boolean(window.spike)")
                        .catch(error => {
                            if (error.message !== "PWA_RUNTIME_EVALUATION_FAILED") throw error;
                            return false;
                        });
                    if (!ready) await new Promise(resolve => setTimeout(resolve, 250));
                }
                assert.ok(ready);
                stageName = "PWA_DISPLAY_MODE";
                const display = await evaluatePwa(session, sessionId, 'JSON.stringify({href: location.href, standalone: matchMedia("(display-mode: standalone)").matches})');
                assert.deepEqual(JSON.parse(display), { href: manifestId, standalone: true });
                stageName = "PWA_INDEXEDDB";
                assert.deepEqual(await evaluatePwa(session, sessionId, "window.spike.initialize()"), identity);
                assert.equal(await evaluatePwa(session, sessionId, 'spike.challenge("CHECK").then(challenge => spike.proof(challenge))'), "APPLIED");
            } finally {
                await session.send("Target.detachFromTarget", { sessionId });
            }
            result.set("S-10", "PASS");
            currentTest = undefined;
        } finally {
            if (installed) {
                try {
                    await session.send("PWA.uninstall", { manifestId });
                    console.log("PWA: desinstalación CDP de la aplicación sintética confirmada.");
                } catch {
                    stageName = "PWA_UNINSTALL";
                    currentTest = "S-10";
                    throw new Error("PWA_CLEANUP_FAILED");
                }
            }
        }
    } catch {
        if (installed) throw new Error("INSTALLED_PWA_VERIFICATION_OR_CLEANUP_FAILED");
        console.log("S-10 limitación: Chrome con interfaz o instalación PWA por CDP indisponible.");
    } finally {
        await app?.close();
    }
}

async function cleanup() {
    for (const browser of browsers) await browser.close().catch(() => {});
    if (server && server.exitCode === null) {
        await new Promise(resolve => { server.once("exit", resolve); if (!server.kill()) resolve(); });
    }
    if (temp) {
        const [confirmedTemp, confirmedParent] = await Promise.all([realpath(temp), realpath(os.tmpdir())]);
        if (path.dirname(confirmedTemp) !== confirmedParent || !path.basename(confirmedTemp).startsWith("commerce-pos-spike-")) {
            throw new Error("UNEXPECTED_FIXTURE_PATH");
        }
        await rm(confirmedTemp, { recursive: true, force: true, maxRetries: 5, retryDelay: 200 });
        console.log("Limpieza: solo el directorio temporal sintético de esta ejecución.");
    }
}

try {
    await setup();
    await tests();
    if (runHeadful) await pwa();
} catch (error) {
    if (currentTest) result.set(currentTest, "FAIL");
    const reason = typeof error.message === "string" && /^[A-Z_]+$/.test(error.message) ? error.message : error.name;
    console.log("Ejecución interrumpida en " + stageName + ": " + reason);
    process.exitCode = 1;
} finally {
    await cleanup().catch(() => { console.log("Limpieza automática incompleta."); process.exitCode = 1; });
    for (const [id, status] of result) console.log(id + " " + status);
}

