import assert from "node:assert/strict";
import { spawn, spawnSync, execFileSync } from "node:child_process";
import { createHash, randomBytes, X509Certificate } from "node:crypto";
import { once } from "node:events";
import { mkdtemp, readFile, realpath, rm } from "node:fs/promises";
import https from "node:https";
import os from "node:os";
import path from "node:path";
import { createInterface } from "node:readline";
import { setTimeout as delay } from "node:timers/promises";
import { fileURLToPath } from "node:url";

const fixture = path.dirname(fileURLToPath(import.meta.url));
const chrome = "C:/Program Files/Google/Chrome/Application/chrome.exe";
const prefix = "commerce-pos-s10-";
const temp = await mkdtemp(path.join(os.tmpdir(), prefix));
const profile = path.join(temp, "profile");
let java;
let chromeProcess;
let cdp;
let manifestId;
let normal;
let installed = false;
let stage = "HTTPS_SETUP";

class DevTools {
    constructor(process) {
        this.input = process.stdio[3];
        this.nextId = 0;
        this.pending = new Map();
        this.attachedPages = new Map();
        let buffer = "";
        process.stdio[4].setEncoding("utf8").on("data", chunk => {
            buffer += chunk;
            for (let index = buffer.indexOf("\0"); index !== -1; index = buffer.indexOf("\0")) {
                const response = JSON.parse(buffer.slice(0, index));
                buffer = buffer.slice(index + 1);
                this.pending.get(response.id)?.(response);
                if (response.method === "Target.attachedToTarget" && response.params.targetInfo.type === "page") {
                    this.attachedPages.set(response.sessionId, response.params);
                }
            }
        });
    }

    async send(method, params = {}, sessionId) {
        const id = ++this.nextId;
        let timer;
        try {
            return await new Promise((resolve, reject) => {
                timer = setTimeout(() => reject(new Error(method + "_TIMEOUT")), 7000);
                this.pending.set(id, response => {
                    if (response.error) reject(new Error(method + "_CDP_" + response.error.code));
                    else resolve(response.result);
                });
                this.input.write(JSON.stringify({ id, method, params, sessionId }) + "\0");
            });
        } finally {
            clearTimeout(timer);
            this.pending.delete(id);
        }
    }
}

async function until(action, name, timeout = 15000) {
    const deadline = Date.now() + timeout;
    do {
        const result = await action();
        if (result) return result;
        await delay(200);
    } while (Date.now() < deadline);
    throw new Error(name + "_TIMEOUT");
}

async function startFixture() {
    const keystore = path.join(temp, "local.p12");
    const der = path.join(temp, "local.der");
    const env = { ...process.env, POS_SPIKE_CERT_PASSWORD: randomBytes(24).toString("hex") };
    const keytool = args => execFileSync("keytool", args, { env, windowsHide: true, stdio: "ignore" });
    keytool(["-genkeypair", "-noprompt", "-alias", "local", "-keyalg", "EC",
        "-groupname", "secp256r1", "-validity", "2", "-dname", "CN=Commerce POS S10",
        "-ext", "SAN=ip:127.0.0.1", "-storetype", "PKCS12", "-keystore", keystore,
        "-storepass:env", "POS_SPIKE_CERT_PASSWORD"]);
    keytool(["-exportcert", "-alias", "local", "-keystore", keystore, "-file", der,
        "-storepass:env", "POS_SPIKE_CERT_PASSWORD"]);
    const certificate = new X509Certificate(await readFile(der));
    java = spawn("java", [path.join(fixture, "SpikeServer.java"), keystore, fixture], {
        env, windowsHide: true, stdio: ["ignore", "pipe", "ignore"],
    });
    let port;
    createInterface({ input: java.stdout }).on("line", line => {
        const match = /^READY (\d+)$/.exec(line);
        if (match) port = match[1];
    });
    await until(() => port, "JAVA_READY", 30000);
    manifestId = "https://127.0.0.1:" + port + "/";
    await new Promise((resolve, reject) => {
        const request = https.get(manifestId, { ca: certificate.toString(), timeout: 8000 }, response => {
            response.resume();
            response.on("end", () => response.statusCode === 200 ? resolve() : reject(new Error("HTTPS_STATUS")));
        });
        request.on("timeout", () => request.destroy(new Error("HTTPS_TIMEOUT"))).on("error", reject);
    });
    console.log("HTTPS loopback: respuesta verificada con certificado efímero.");
    const version = spawnSync("java", ["-version"], { encoding: "utf8", windowsHide: true });
    assert.equal(version.status, 0);
    console.log(version.stderr.split(/\r?\n/)[0]);
    return createHash("sha256").update(certificate.publicKey.export({ type: "spki", format: "der" })).digest("base64");
}

async function startChrome(pin) {
    chromeProcess = spawn(chrome, ["--user-data-dir=" + profile, "--remote-debugging-pipe",
        "--no-first-run", "--no-default-browser-check", "--disable-background-networking",
        "--no-proxy-server", "--ignore-certificate-errors-spki-list=" + pin, "about:blank"],
        { stdio: ["ignore", "ignore", "ignore", "pipe", "pipe"] });
    cdp = new DevTools(chromeProcess);
    const version = await cdp.send("Browser.getVersion");
    console.log("Chrome visible: " + version.product + " | " + os.type() + " " + os.release() + " | Node " + process.version);
    const { targetId } = await cdp.send("Target.createTarget", { url: manifestId });
    normal = await attach(targetId);
    await ready(normal);
}

async function attach(targetId) {
    const { sessionId } = await cdp.send("Target.attachToTarget", { targetId, flatten: true });
    return { targetId, sessionId };
}

async function evaluate(target, expression) {
    const response = await cdp.send("Runtime.evaluate", { expression, awaitPromise: true, returnByValue: true }, target.sessionId);
    if (response.exceptionDetails) throw new Error("RUNTIME_EXCEPTION");
    return response.result.value;
}

async function ready(target) {
    return until(async () => {
        try {
            return await evaluate(target,
                '[location.href, isSecureContext, Boolean(window.spike), matchMedia("(display-mode: standalone)").matches]')
                .then(value => value[0] === manifestId && value[1] && value[2] ? value : false);
        } catch (error) {
            if (error.message === "Runtime.evaluate_CDP_-32000") return false;
            throw error;
        }
    }, "FIXTURE_READY");
}

async function prove(target, purpose) {
    assert.ok(["ENROLL", "CHECK"].includes(purpose));
    const result = await evaluate(target, 'spike.challenge("' + purpose + '").then(challenge => spike.proof(challenge))');
    assert.equal(result, "APPLIED", "Java debe verificar la firma del reto nuevo");
}

async function openInstalled(initial) {
    const { targetId } = await cdp.send("PWA.launch", { manifestId }, normal.sessionId);
    assert.notEqual(targetId, normal.targetId, "El target instalado debe ser distinto de la pestaña de control");
    const { targetInfo: app } = await cdp.send("Target.getTargetInfo", { targetId });
    const { targetInfo: tab } = await cdp.send("Target.getTargetInfo", { targetId: normal.targetId });
    assert.ok(app.browserContextId && app.browserContextId === tab.browserContextId, "El contexto debe ser el del perfil sintético");
    console.log("PWA.launch: target distinto, tipo " + app.type + ", mismo browserContextId.");
    let installedTarget = await attach(targetId);
    if (app.type === "tab") {
        await assert.rejects(evaluate(installedTarget, "location.href"), { message: "Runtime.evaluate_CDP_-32601" });
        console.log("Diagnóstico: Runtime.evaluate en el target tab devuelve CDP -32601.");
        await cdp.send("Target.setAutoAttach", {
            autoAttach: true, waitForDebuggerOnStart: false, flatten: true,
            filter: [{ type: "page", exclude: false }, { exclude: true }],
        }, installedTarget.sessionId);
        const child = await until(() => cdp.attachedPages.get(installedTarget.sessionId), "APP_PAGE");
        assert.equal(child.targetInfo.browserContextId, tab.browserContextId);
        installedTarget = { targetId: child.targetInfo.targetId, sessionId: child.sessionId };
        console.log("CDP: página hija de la ventana instalada adjunta por sesión plana.");
    } else {
        assert.equal(app.type, "page");
    }
    const appWindow = await cdp.send("Browser.getWindowForTarget", { targetId: installedTarget.targetId });
    const browserWindow = await cdp.send("Browser.getWindowForTarget", { targetId: normal.targetId });
    assert.notEqual(appWindow.windowId, browserWindow.windowId, "La PWA debe ocupar una ventana distinta");
    const display = await ready(installedTarget);
    assert.equal(display[3], true, "La ventana instalada debe observar standalone");
    const identity = await evaluate(installedTarget, "spike.active().then(value => value ? spike.summary(value) : null)");
    assert.ok(identity && identity.id === initial.id && identity.fingerprint === initial.fingerprint,
        "La identidad persistida debe coincidir sin inicializar otra");
    await prove(installedTarget, "CHECK");
    console.log("Ventana instalada distinta: origen HTTPS y standalone comprobados, UUID y huella coinciden, Java verificó reto nuevo.");
}

async function stopChrome() {
    if (chromeProcess && chromeProcess.exitCode === null && chromeProcess.signalCode === null) {
        const stopped = once(chromeProcess, "exit", { signal: AbortSignal.timeout(10000) });
        if (cdp) {
            await cdp.send("Browser.close").catch(() => {});
        } else {
            chromeProcess.kill();
        }
        await stopped.catch(async error => {
            if (!chromeProcess.kill()) throw error;
            await once(chromeProcess, "exit", { signal: AbortSignal.timeout(5000) });
        });
    }
    cdp?.input.destroy();
    cdp = undefined;
    chromeProcess = undefined;
}

async function uninstall() {
    if (!installed || !cdp || !normal) return;
    await cdp.send("PWA.uninstall", { manifestId }, normal.sessionId);
    installed = false;
    console.log("Desinstalación de la PWA sintética confirmada por CDP.");
}

try {
    const pin = await startFixture();
    stage = "VISIBLE_TAB";
    await startChrome(pin);
    assert.equal((await ready(normal))[3], false);
    const initial = await evaluate(normal, "spike.initialize()");
    assert.ok(initial.id && initial.fingerprint);
    await prove(normal, "ENROLL");
    console.log("Pestaña convencional: identidad generada y persistida, Java verificó ENROLL.");
    stage = "PWA_INSTALL";
    await cdp.send("PWA.install", { manifestId, installUrlOrBundleUrl: manifestId }, normal.sessionId);
    installed = true;
    await cdp.send("PWA.changeAppUserSettings", { manifestId, displayMode: "standalone" }, normal.sessionId);
    stage = "PWA_FIRST_WINDOW";
    await openInstalled(initial);
    stage = "BROWSER_RESTART";
    await stopChrome();
    console.log("Proceso Chrome del perfil sintético finalizado. Se inicia otro con el mismo perfil.");
    await startChrome(pin);
    stage = "PWA_REOPEN";
    await openInstalled(initial);
    stage = "PWA_UNINSTALL";
    await uninstall();
} catch (error) {
    process.exitCode = 1;
    const safe = /^[A-Za-z0-9._-]+$/.test(error.message) ? error.message : error.name;
    console.log("S-10 interrumpido en " + stage + ": " + safe);
} finally {
    const cleanup = await Promise.allSettled([
        (async () => {
            try {
                await uninstall();
            } finally {
                await stopChrome();
            }
        })(),
        (async () => {
            if (java && java.exitCode === null && java.signalCode === null) {
                const stopped = once(java, "exit", { signal: AbortSignal.timeout(5000) });
                java.kill();
                await stopped;
            }
        })(),
    ]);
    try {
        assert.ok(cleanup.every(result => result.status === "fulfilled") && !installed);
        const [resolved, parent] = await Promise.all([realpath(temp), realpath(os.tmpdir())]);
        assert.equal(path.dirname(resolved), parent);
        assert.ok(path.basename(resolved).startsWith(prefix));
        await rm(resolved, { recursive: true, maxRetries: 5, retryDelay: 300 });
        console.log("Limpieza: solo el directorio sintético verificado.");
    } catch {
        process.exitCode = 1;
        console.log("Limpieza incompleta.");
    }
    console.log("S-10 " + (process.exitCode ? "FAIL" : "PASS"));
}
