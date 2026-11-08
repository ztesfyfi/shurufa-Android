/**
 * RIME 配置同步 Worker
 * ------------------------------------------------------------------
 * 单用户自用设计：一个 Token 管全部，不做多账号。
 *
 * KV 结构：
 *   键      rime/<文件名>
 *   值      文件原始内容（纯文本）
 *   元数据   { h: 内容哈希前16位, t: 写入时间戳 }
 *
 * 为什么不用单独的 manifest 键：
 *   KV 同一个键每秒只能写 1 次。若把清单单独存一个键，
 *   连续上传多个文件会撞上这个限制。改用 KV 自带的
 *   键元数据 + list 接口，天然避开冲突。
 */

const PREFIX = "rime/";
const MAX_BYTES = 2 * 1024 * 1024;
const NAME_RE = /^[A-Za-z0-9][A-Za-z0-9._-]{0,80}$/;

const CORS = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "GET,PUT,DELETE,OPTIONS",
  "Access-Control-Allow-Headers": "Authorization,Content-Type",
  "Access-Control-Max-Age": "86400",
};

const json = (obj, status = 200) =>
  new Response(JSON.stringify(obj), {
    status,
    headers: { "content-type": "application/json;charset=utf-8", ...CORS },
  });

async function sha16(text) {
  const buf = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(text));
  return Array.from(new Uint8Array(buf))
    .map((b) => b.toString(16).padStart(2, "0"))
    .join("")
    .slice(0, 16);
}

/** 定长比较，避免通过响应时间猜测 Token */
function constEq(a, b) {
  if (typeof a !== "string" || typeof b !== "string" || a.length !== b.length) return false;
  let r = 0;
  for (let i = 0; i < a.length; i++) r |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return r === 0;
}

async function listAll(env) {
  const out = [];
  let cursor;
  for (;;) {
    const page = await env.RIME_KV.list({ prefix: PREFIX, cursor, limit: 1000 });
    for (const k of page.keys) {
      out.push({
        name: k.name.slice(PREFIX.length),
        hash: (k.metadata && k.metadata.h) || "",
        updated: (k.metadata && k.metadata.t) || 0,
      });
    }
    if (page.list_complete) break;
    cursor = page.cursor;
  }
  return out.sort((a, b) => a.name.localeCompare(b.name));
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    const p = url.pathname;

    if (request.method === "OPTIONS") return new Response(null, { status: 204, headers: CORS });

    if (p === "/" || p === "/index.html") {
      return new Response(HTML, { headers: { "content-type": "text/html;charset=utf-8" } });
    }

    if (!env.RIME_KV) return json({ error: "KV 未绑定，请检查变量名是否为 RIME_KV" }, 500);

    // 自用可以完全不要密码：没设 SYNC_TOKEN 这个变量就等于「免密模式」；
    // 设了才校验，两种模式都不用改代码。
    // 兼容纯 Token 和误带 "Bearer " 前缀的填写方式。
    // 客户端会自动添加 Bearer，因此这里去掉所有重复前缀后再比较。
    const normalizeToken = (value) => {
      let result = typeof value === "string" ? value.trim() : "";
      while (/^Bearer\s+/i.test(result)) {
        result = result.replace(/^Bearer\s+/i, "").trim();
      }
      return result;
    };
    const token = normalizeToken(request.headers.get("Authorization"));
    const expectedToken = normalizeToken(env.SYNC_TOKEN);
    if (expectedToken && !constEq(token, expectedToken)) {
      return json({ error: "unauthorized" }, 401);
    }

    if (p === "/api/health") return json({ ok: true, ts: Date.now() });

    if (p === "/api/manifest") return json({ files: await listAll(env) });

    // 纯文本清单，供 shell 脚本直接解析，免去 jq 依赖
    if (p === "/api/manifest.txt") {
      const rows = (await listAll(env)).map((f) => f.name + "\t" + f.hash).join("\n");
      return new Response(rows + "\n", {
        headers: { "content-type": "text/plain;charset=utf-8", ...CORS },
      });
    }

    const m = p.match(/^\/api\/files\/(.+)$/);
    if (m) {
      const name = decodeURIComponent(m[1]);
      if (!NAME_RE.test(name)) return json({ error: "文件名不合法" }, 400);
      const key = PREFIX + name;

      if (request.method === "GET") {
        const r = await env.RIME_KV.getWithMetadata(key);
        if (r.value === null) return json({ error: "not found" }, 404);
        return new Response(r.value, {
          headers: {
            "content-type": "text/plain;charset=utf-8",
            "x-rime-hash": (r.metadata && r.metadata.h) || "",
            ...CORS,
          },
        });
      }

      if (request.method === "PUT") {
        const body = await request.text();
        if (body.length > MAX_BYTES) return json({ error: "文件超过 2MB" }, 413);
        const h = await sha16(body);
        const cur = await env.RIME_KV.getWithMetadata(key);
        if (cur.value !== null && cur.metadata && cur.metadata.h === h) {
          return json({ ok: true, changed: false, name, hash: h });
        }
        await env.RIME_KV.put(key, body, { metadata: { h, t: Date.now() } });
        return json({ ok: true, changed: true, name, hash: h });
      }

      if (request.method === "DELETE") {
        await env.RIME_KV.delete(key);
        return json({ ok: true, deleted: name });
      }
    }

    return json({ error: "not found" }, 404);
  },
};

const HTML = `<!doctype html>
<html lang="zh-CN"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>RIME 配置同步</title>
<style>
body{font-family:system-ui,-apple-system,"Segoe UI",sans-serif;margin:0;padding:18px;max-width:880px;color:#1a1a1a}
h1{font-size:17px;font-weight:600;margin:0 0 4px}
.sub{font-size:12px;color:#777;margin:0 0 14px}
.row{display:flex;gap:8px;flex-wrap:wrap;margin-bottom:12px;align-items:center}
input[type=password]{flex:1;min-width:200px;padding:9px;border:1px solid #d0d0d0;border-radius:8px;font:inherit}
button{padding:9px 15px;border:1px solid #d0d0d0;background:#fafafa;border-radius:8px;cursor:pointer;font:inherit}
button:hover{background:#f0f0f0}
button.primary{background:#2563eb;color:#fff;border-color:#2563eb}
button.primary:hover{background:#1d4ed8}
ul{list-style:none;padding:0;margin:0 0 12px;border:1px solid #eee;border-radius:8px;overflow:hidden}
li{padding:9px 12px;border-bottom:1px solid #f0f0f0;cursor:pointer;display:flex;justify-content:space-between;font-size:13px}
li:last-child{border-bottom:none}
li:hover{background:#f7f7f7}
li.active{background:#eff6ff}
code{font-family:ui-monospace,Consolas,monospace;color:#888;font-size:12px}
textarea{width:100%;height:340px;padding:11px;border:1px solid #d0d0d0;border-radius:8px;
  font-family:ui-monospace,Consolas,monospace;font-size:13px;line-height:1.6;box-sizing:border-box;resize:vertical}
#status{font-size:12px;color:#555;min-height:18px;margin-bottom:8px}
.warn{font-size:12px;color:#b45309;background:#fffbeb;border:1px solid #fde68a;padding:8px 10px;border-radius:8px;margin-bottom:12px}
</style></head><body>
<h1>RIME 配置同步</h1>
<p class="sub">在这里改完，三端下次同步就能拿到。改完记得点"保存当前文件"。</p>
<div class="row">
  <input type="password" id="token" placeholder="同步密码（Worker 没设 SYNC_TOKEN 就留空，只存本机浏览器）">
  <button onclick="saveToken()">记住</button>
</div>
<div class="warn">KV 写入后各区域生效有延迟，保存后建议等 30 秒再让其他设备同步。</div>
<div id="main" style="display:none">
  <div class="row">
    <button onclick="loadList()">刷新列表</button>
    <button class="primary" onclick="upload()">保存当前文件</button>
    <button onclick="download()" id="dlbtn" style="display:none">下载到本机</button>
  </div>
  <div id="status">选择一个文件</div>
  <ul id="list"></ul>
  <textarea id="editor" placeholder="先点上面的文件名"></textarea>
</div>
<script>
var cur = "";
function tok(){ return document.getElementById("token").value.trim(); }
function setStatus(s){ document.getElementById("status").textContent = s; }
function saveToken(){ localStorage.setItem("rime_token", tok()); loadList(); }
// 免密模式下不带 Authorization 头也能用；服务端没设 SYNC_TOKEN 就不校验
function authH(){ return tok() ? { Authorization: "Bearer " + tok() } : {}; }
function loadList(){
  setStatus("加载中…");
  fetch("/api/manifest", { headers: authH() }).then(function(r){
    if(r.status === 401){ setStatus("密码不对（这个 Worker 开了校验，需要填 SYNC_TOKEN）"); return null; }
    return r.json();
  }).then(function(d){
    if(!d) return;
    document.getElementById("main").style.display = "block";
    var ul = document.getElementById("list");
    ul.innerHTML = "";
    d.files.forEach(function(f){
      var li = document.createElement("li");
      li.innerHTML = "<span>" + f.name + "</span><code>" + f.hash + "</code>";
      li.onclick = function(){ openFile(f.name, li); };
      ul.appendChild(li);
    });
    setStatus("共 " + d.files.length + " 个文件");
  }).catch(function(e){ setStatus("出错了：" + e.message); });
}
function openFile(n, li){
  cur = n;
  var all = document.querySelectorAll("#list li");
  for(var i = 0; i < all.length; i++) all[i].className = "";
  if(li) li.className = "active";
  document.getElementById("dlbtn").style.display = "inline-block";
  setStatus("正在打开 " + n);
  fetch("/api/files/" + encodeURIComponent(n), { headers: authH() })
    .then(function(r){ return r.text(); })
    .then(function(t){
      document.getElementById("editor").value = t;
      setStatus("已打开 " + n + "，共 " + t.length + " 字符");
    });
}
function upload(){
  if(!cur){ setStatus("先选一个文件"); return; }
  var body = document.getElementById("editor").value;
  fetch("/api/files/" + encodeURIComponent(cur), { method: "PUT", headers: authH(), body: body })
    .then(function(r){ return r.json(); })
    .then(function(d){
      setStatus(d.changed ? "已保存。其他设备等 30 秒后再同步。" : "内容没变化，无需上传");
      loadList();
    })
    .catch(function(e){ setStatus("保存失败：" + e.message); });
}
function download(){
  var blob = new Blob([document.getElementById("editor").value], { type: "text/plain;charset=utf-8" });
  var a = document.createElement("a");
  a.href = URL.createObjectURL(blob);
  a.download = cur || "rime.txt";
  a.click();
  URL.revokeObjectURL(a.href);
}
document.getElementById("token").value = localStorage.getItem("rime_token") || "";
loadList();   // 免密模式下直接进，不用先输密码
</script></body></html>`;
