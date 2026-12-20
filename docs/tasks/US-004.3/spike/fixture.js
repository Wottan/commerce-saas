const config = { name: "commerce-pos-spike", store: "identity" };

function requestValue(request) {
    return new Promise((resolve, reject) => {
        request.onsuccess = () => resolve(request.result);
        request.onerror = () => reject(request.error);
    });
}

async function database() {
    const opening = indexedDB.open(config.name, 1);
    opening.onupgradeneeded = () => opening.result.createObjectStore(config.store);
    const db = await requestValue(opening);
    db.onversionchange = () => db.close();
    return db;
}

async function transaction(mode, operation) {
    const db = await database();
    try {
        const tx = db.transaction(config.store, mode);
        const done = new Promise((resolve, reject) => {
            tx.oncomplete = resolve;
            tx.onabort = () => reject(tx.error);
        });
        const result = await operation(tx.objectStore(config.store));
        await done;
        return result;
    } finally {
        db.close();
    }
}

async function insertOrRead(slot, value) {
    return transaction("readwrite", async store => {
        const existing = await requestValue(store.get(slot));
        if (existing) return existing;
        await requestValue(store.add(value, slot));
        return value;
    });
}

async function newPair() {
    const pair = await crypto.subtle.generateKey({ name: "ECDSA", namedCurve: "P-256" }, false, ["sign", "verify"]);
    const raw = await crypto.subtle.exportKey("raw", pair.publicKey);
    return { ...pair, fingerprint: await thumbprint(raw) };
}

async function initialize() {
    const saved = await active();
    if (saved) return summary(saved);
    return summary(await insertOrRead("active", {
        id: crypto.randomUUID(),
        generation: 1,
        ...(await newPair()),
    }));
}

function active() {
    return transaction("readonly", store => requestValue(store.get("active")));
}

async function stage() {
    const previous = await active();
    const predecessor = await summary(previous);
    const candidate = await insertOrRead("candidate:" + predecessor.fingerprint, {
        id: previous.id,
        generation: previous.generation + 1,
        predecessor: predecessor.fingerprint,
        ...(await newPair()),
    });
    return summary(candidate);
}

async function promote(serverGeneration, serverFingerprint, expectedPredecessor) {
    const candidateSlot = "candidate:" + expectedPredecessor;
    return transaction("readwrite", async store => {
        const current = await requestValue(store.get("active"));
        if (current?.generation === serverGeneration && current.fingerprint === serverFingerprint) return "CURRENT";
        const candidate = await requestValue(store.get(candidateSlot));
        if (current?.generation !== serverGeneration - 1 || current.fingerprint !== expectedPredecessor ||
            candidate?.predecessor !== expectedPredecessor || candidate.id !== current.id ||
            candidate.generation !== serverGeneration || candidate.fingerprint !== serverFingerprint) return "STALE";
        await requestValue(store.put(candidate, "active"));
        await requestValue(store.delete(candidateSlot));
        return "PROMOTED";
    });
}

async function readSlot(slot) {
    return transaction("readonly", store => requestValue(store.get(slot)));
}

function b64(bytes) {
    return btoa(String.fromCharCode(...bytes)).replaceAll("+", "-").replaceAll("/", "_").replace(/=+$/, "");
}

function unb64(text) {
    return Uint8Array.from(atob(text.replaceAll("-", "+").replaceAll("_", "/")), char => char.charCodeAt(0));
}

async function thumbprint(raw) {
    const digest = new Uint8Array(await crypto.subtle.digest("SHA-256", raw));
    return Array.from(digest, byte => byte.toString(16).padStart(2, "0")).join("");
}

async function summary(identity) {
    const raw = new Uint8Array(await crypto.subtle.exportKey("raw", identity.publicKey));
    return {
        id: identity.id,
        generation: identity.generation,
        fingerprint: await thumbprint(raw),
        publicPoint: b64(raw),
        pointLength: raw.byteLength,
        pointPrefix: raw[0],
        privateExtractable: identity.privateKey.extractable,
    };
}

async function privateExportDenied() {
    const key = (await active()).privateKey;
    try {
        await crypto.subtle.exportKey("pkcs8", key);
        return false;
    } catch (error) {
        return error.name === "InvalidAccessError";
    }
}

async function post(path, values) {
    const response = await fetch(path, {method: "POST", body: values.join("|")});
    if (!response.ok) throw new Error("fixture HTTP " + response.status);
    return response.text();
}

async function challenge(purpose, ttl = 30000) {
    const previous = await summary(await active());
    let candidate = "";
    if (purpose === "ROTATE") candidate = (await summary(await readSlot("candidate:" + previous.fingerprint))).publicPoint;
    const [id, bytes] = (await post("/challenge", [purpose, previous.id, previous.publicPoint, candidate, ttl])).split("|");
    if (!bytes) throw new Error("fixture challenge unavailable");
    return { id, bytes };
}

async function proof(challenge, {altered = false, rotate = false, loseResponse = false} = {}) {
    const previous = await active();
    const bytes = unb64(challenge.bytes);
    if (altered) bytes[bytes.length - 1] ^= 1;
    const params = { name: "ECDSA", hash: "SHA-256" };
    const currentProof = new Uint8Array(await crypto.subtle.sign(params, previous.privateKey, bytes));
    if (currentProof.length !== 64) return "FORMAT";
    let candidateProof = "";
    if (rotate) {
        const pending = await readSlot("candidate:" + (await summary(previous)).fingerprint);
        candidateProof = b64(new Uint8Array(await crypto.subtle.sign(params, pending.privateKey, bytes)));
    }
    const body = [challenge.id, b64(currentProof), candidateProof];
    if (loseResponse) {
        const response = await fetch("/proof", {method: "POST", body: body.join("|")});
        await response.body.cancel();
        return "SIMULATED_RESPONSE_LOSS";
    }
    return post("/proof", body);
}

async function clearFixtureStorage() {
    const { hostname, protocol, pathname } = location;
    if (hostname !== "127.0.0.1" || protocol !== "https:" || pathname !== "/" ||
        document.title !== "Commerce POS Spike") throw new Error("invalid fixture scope");
    await requestValue(indexedDB.deleteDatabase(config.name));
}

window.spike = { initialize, active, summary, privateExportDenied, stage, promote, challenge, proof,
    clearFixtureStorage, status: id => post("/status", [id]) };
if ("serviceWorker" in navigator) navigator.serviceWorker.register("/worker.js").catch(() => {});

