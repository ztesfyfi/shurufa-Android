import test from "node:test";
import assert from "node:assert/strict";
import worker from "./index.js";

const TOKEN = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";

function makeKv() {
  const values = new Map();
  return {
    async list() {
      return {
        keys: [...values.keys()].map((name) => ({ name, metadata: values.get(name).metadata })),
        list_complete: true,
      };
    },
    async getWithMetadata(key) {
      const item = values.get(key);
      return { value: item?.value ?? null, metadata: item?.metadata ?? null };
    },
    async put(key, value, options = {}) {
      values.set(key, { value, metadata: options.metadata ?? null });
    },
    async delete(key) {
      values.delete(key);
    },
  };
}

async function call(path, { token, secret = TOKEN, kv = makeKv(), method = "GET" } = {}) {
  const headers = token ? { Authorization: `Bearer ${token}` } : {};
  return worker.fetch(new Request(`https://sync.example.test${path}`, { method, headers }), {
    SYNC_TOKEN: secret,
    RIME_KV: kv,
  });
}

test("rejects requests when SYNC_TOKEN is missing", async () => {
  const response = await call("/api/manifest", { secret: "" });
  assert.equal(response.status, 401);
});

test("rejects weak configured secrets", async () => {
  const response = await call("/api/manifest", { secret: "short", token: "short" });
  assert.equal(response.status, 401);
});

test("rejects missing and incorrect bearer tokens", async () => {
  assert.equal((await call("/api/manifest")).status, 401);
  assert.equal((await call("/api/manifest", { token: "x".repeat(64) })).status, 401);
});

test("allows a valid token to read the manifest", async () => {
  const response = await call("/api/manifest", { token: TOKEN });
  assert.equal(response.status, 200);
  assert.deepEqual(await response.json(), { ok: true, files: [] });
});

test("requires authentication before revealing KV binding state", async () => {
  const response = await worker.fetch(
    new Request("https://sync.example.test/api/manifest"),
    { SYNC_TOKEN: TOKEN }
  );
  assert.equal(response.status, 401);
});

test("health endpoint is authenticated and reports auth enabled", async () => {
  const denied = await call("/api/health");
  assert.equal(denied.status, 401);
  const allowed = await call("/api/health", { token: TOKEN });
  assert.equal(allowed.status, 200);
  assert.equal((await allowed.json()).auth, "enabled");
});

test("CORS preflight does not expose data and remains available", async () => {
  const response = await call("/api/manifest", { method: "OPTIONS" });
  assert.equal(response.status, 204);
});
