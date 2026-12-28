/**
 * RIME / 我的输入法 Cloudflare 同步 Worker
 *
 * KV binding: RIME_KV
 * Required secret: SYNC_TOKEN
 *
 * 所有 /api/* 请求必须通过 Bearer Token 认证。
 * SYNC_TOKEN 缺失、为空或长度不足 32 字符时，一律拒绝 API 请求。
 *
 * 域名不写死在代码中。workers.dev、自定义域名均可直接使用同一份 Worker。
 */

const PREFIX = "rime/";
const MAX_BYTES = 2 * 1024 * 1024;
const NAME_RE = /^[A-Za-z0-9][A-Za-z0-9._-]{0,80}$/;
const TOKEN_PREFIX_RE = /^Bearer\s+/i;

const CORS = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "GET,PUT,DELETE,OPTIONS",
  "Access-Control-Allow-Headers": "Authorization,Content-Type",
  "Access-Control-Max-Age": "86400",
  "Vary": "Origin",
};

function json(data, status = 200, extraHeaders = {}) {
  return new Response(JSON.stringify(data), {
    status,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      "Cache-Control": "no-store",
      ...CORS,
      ...extraHeaders,
    },
  });
}

function text(data, status = 200, extraHeaders = {}) {
  return new Response(data, {
    status,
    headers: {
      "Content-Type": "text/plain; charset=utf-8",
      "Cache-Control": "no-store",
      ...CORS,
      ...extraHeaders,
    },
  });
}

function normalizeToken(value) {
  let token = typeof value === "string" ? value.trim() : "";
  while (TOKEN_PREFIX_RE.test(token)) {
    token = token.replace(TOKEN_PREFIX_RE, "").trim();
  }
  return token;
}

/** 定长比较，避免直接使用普通字符串相等比较。 */
function constantTimeEqual(a, b) {
  if (typeof a !== "string" || typeof b !== "string") return false;
  const length = Math.max(a.length, b.length);
  let diff = a.length ^ b.length;
  for (let i = 0; i < length; i++) {
    diff |= (a.charCodeAt(i) || 0) ^ (b.charCodeAt(i) || 0);
  }
  return diff === 0;
}

function authorized(request, env) {
  const expected = normalizeToken(env.SYNC_TOKEN);
  // Fail closed：未配置、空值或弱 Token 均不得降级为免密模式。
  if (expected.length < 32) return false;
  const supplied = normalizeToken(request.headers.get("Authorization"));
  return constantTimeEqual(supplied, expected);
}

function getFileName(pathname) {
  const prefix = "/api/files/";
  if (!pathname.startsWith(prefix)) return null;
  const encoded = pathname.slice(prefix.length);
  if (!encoded || encoded.includes("/")) return "";
  try {
    const name = decodeURIComponent(encoded);
    return NAME_RE.test(name) ? name : "";
  } catch {
    return "";
  }
}

async function sha16(value) {
  const digest = await crypto.subtle.digest(
    "SHA-256",
    new TextEncoder().encode(value)
  );
  return Array.from(new Uint8Array(digest))
    .map((byte) => byte.toString(16).padStart(2, "0"))
    .join("")
    .slice(0, 16);
}

async function listAll(kv) {
  const files = [];
  let cursor;

  do {
    const page = await kv.list({
      prefix: PREFIX,
      limit: 1000,
      ...(cursor ? { cursor } : {}),
    });

    for (const item of page.keys) {
      files.push({
        name: item.name.slice(PREFIX.length),
        hash: item.metadata?.h || "",
        updated: item.metadata?.t || 0,
      });
    }

    cursor = page.list_complete ? undefined : page.cursor;
  } while (cursor);

  return files.sort((a, b) => a.name.localeCompare(b.name));
}

async function handleApi(request, env, url) {
  const { pathname } = url;
  const method = request.method.toUpperCase();

  if (!env.RIME_KV) {
    return json({
      ok: false,
      error: "kv_not_bound",
      message: "KV 未绑定，请将 KV Namespace 绑定到变量 RIME_KV",
    }, 500);
  }

  if (!authorized(request, env)) {
    return json({
      ok: false,
      error: "unauthorized",
      message: "认证失败：请检查 Worker 的 SYNC_TOKEN Secret（至少 32 个字符）及客户端 Token",
    }, 401);
  }

  if (pathname === "/api/health") {
    if (method !== "GET") {
      return json({ ok: false, error: "method_not_allowed" }, 405, { Allow: "GET" });
    }
    return json({
      ok: true,
      service: "rime-sync",
      auth: normalizeToken(env.SYNC_TOKEN) ? "enabled" : "disabled",
      ts: Date.now(),
    });
  }

  if (pathname === "/api/manifest" || pathname === "/api/manifest.txt") {
    if (method !== "GET") {
      return json({ ok: false, error: "method_not_allowed" }, 405, { Allow: "GET" });
    }
    const files = await listAll(env.RIME_KV);

    if (pathname === "/api/manifest.txt") {
      const rows = files.map((file) => file.name + "\t" + file.hash).join("\n");
      return text(rows ? rows + "\n" : "");
    }
    return json({ ok: true, files });
  }

  const name = getFileName(pathname);
  if (name !== null) {
    if (!name) {
      return json({ ok: false, error: "invalid_filename" }, 400);
    }

    const key = PREFIX + name;

    if (method === "GET") {
      const result = await env.RIME_KV.getWithMetadata(key);
      if (result.value === null) {
        // 这是唯一代表“云端文件尚不存在”的 404 响应。
        return json({ ok: false, error: "not_found", name }, 404);
      }
      return text(result.value, 200, {
        "X-Rime-Hash": result.metadata?.h || "",
      });
    }

    if (method === "PUT") {
      const declaredLength = Number(request.headers.get("Content-Length") || 0);
      if (declaredLength > MAX_BYTES) {
        return json({ ok: false, error: "file_too_large", maxBytes: MAX_BYTES }, 413);
      }

      const bytes = await request.arrayBuffer();
      if (bytes.byteLength > MAX_BYTES) {
        return json({ ok: false, error: "file_too_large", maxBytes: MAX_BYTES }, 413);
      }

      let body;
      try {
        body = new TextDecoder("utf-8", { fatal: true }).decode(bytes);
      } catch {
        return json({ ok: false, error: "invalid_utf8" }, 400);
      }

      const hash = await sha16(body);
      const current = await env.RIME_KV.getWithMetadata(key);

      if (current.value !== null && current.metadata?.h === hash) {
        return json({ ok: true, changed: false, name, hash });
      }

      await env.RIME_KV.put(key, body, {
        metadata: { h: hash, t: Date.now() },
      });
      return json({ ok: true, changed: true, name, hash });
    }

    if (method === "DELETE") {
      await env.RIME_KV.delete(key);
      return json({ ok: true, deleted: name });
    }

    return json({ ok: false, error: "method_not_allowed" }, 405, {
      Allow: "GET, PUT, DELETE, OPTIONS",
    });
  }

  return json({ ok: false, error: "route_not_found" }, 404);
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    const pathname = url.pathname;

    if (request.method === "OPTIONS") {
      return new Response(null, { status: 204, headers: CORS });
    }

    // 首页仅提供静态编辑器；所有数据 API 均强制 Token 认证。
    if ((pathname === "/" || pathname === "/index.html") && request.method === "GET") {
      return new Response(HTML, {
        headers: {
          "Content-Type": "text/html; charset=utf-8",
          "Cache-Control": "no-store",
          "X-Content-Type-Options": "nosniff",
        },
      });
    }

    if (!pathname.startsWith("/api/")) {
      return json({ ok: false, error: "route_not_found" }, 404);
    }

    try {
      return await handleApi(request, env, url);
    } catch (error) {
      // 不把请求头、Token 或 KV 内容写入日志/响应。
      console.error("RIME Worker internal error:", error?.name || "Error");
      return json({ ok: false, error: "internal_error", message: "Worker 内部错误，请检查 KV 绑定和运行日志" }, 500);
    }
  },
};

const HTML = `<!doctype html>
<html lang="zh-CN"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>RIME 配置同步</title>
<style>
body{font-family:system-ui,-apple-system,"Segoe UI",sans-serif;margin:0;padding:18px;max-width:880px;color:#1a1a1a}
h1{font-size:17px;font-weight:600;margin:0 0 4px}.sub{font-size:12px;color:#777;margin:0 0 14px}
.row{display:flex;gap:8px;flex-wrap:wrap;margin-bottom:12px;align-items:center}
input[type=password]{flex:1;min-width:200px;padding:9px;border:1px solid #d0d0d0;border-radius:8px;font:inherit}
button{padding:9px 15px;border:1px solid #d0d0d0;background:#fafafa;border-radius:8px;cursor:pointer;font:inherit}
button.primary{background:#2563eb;color:#fff;border-color:#2563eb}
ul{list-style:none;padding:0;margin:0 0 12px;border:1px solid #eee;border-radius:8px;overflow:hidden}
li{padding:9px 12px;border-bottom:1px solid #f0f0f0;cursor:pointer;display:flex;justify-content:space-between;font-size:13px}
li:hover{background:#f7f7f7}li.active{background:#eff6ff}
code{font-family:ui-monospace,Consolas,monospace;color:#888;font-size:12px}
textarea{width:100%;height:340px;padding:11px;border:1px solid #d0d0d0;border-radius:8px;font-family:ui-monospace,Consolas,monospace;font-size:13px;line-height:1.6;box-sizing:border-box;resize:vertical}
#status{font-size:12px;color:#555;min-height:18px;margin-bottom:8px}
.note{font-size:12px;color:#666;margin:8px 0}
</style></head><body>
<h1>RIME 配置同步</h1><p class="sub">文件存储在绑定的 Cloudflare KV 中。</p>
<div class="row"><input type="password" id="token" placeholder="输入 Cloudflare SYNC_TOKEN（至少 32 个字符）"><button onclick="toggleToken()">显示/隐藏</button><button onclick="saveToken()">连接</button></div>
<p class="note">Worker 必须配置至少 32 个字符的 SYNC_TOKEN；未配置或 Token 错误时，数据 API 一律拒绝访问。</p>
<div id="main" style="display:none">
<div class="row"><button onclick="loadList()">刷新列表</button><button class="primary" onclick="upload()">保存当前文件</button><button onclick="download()" id="dlbtn" style="display:none">下载到本机</button></div>
<div id="status">选择一个文件</div><ul id="list"></ul><textarea id="editor" placeholder="先选择一个文件"></textarea></div>
<script>
var cur="";
function tok(){return document.getElementById("token").value.trim();}
function headers(){return tok()?{Authorization:"Bearer "+tok()}:{};}
function status(s){document.getElementById("status").textContent=s;}
function toggleToken(){var e=document.getElementById("token");e.type=e.type==="password"?"text":"password";}
function saveToken(){sessionStorage.setItem("rime_token",tok());loadList();}
function api(path,opts){opts=opts||{};opts.headers=Object.assign({},headers(),opts.headers||{});return fetch(path,opts);}
async function loadList(){
 status("正在连接 Worker…");
 try{
  var r=await api("/api/manifest");
  var d=await r.json();
  if(!r.ok)throw new Error(d.message||d.error||("HTTP "+r.status));
  document.getElementById("main").style.display="block";
  var ul=document.getElementById("list");ul.innerHTML="";
  d.files.forEach(function(f){
   var li=document.createElement("li"),name=document.createElement("span"),hash=document.createElement("code");
   name.textContent=f.name;hash.textContent=f.hash;li.appendChild(name);li.appendChild(hash);
   li.onclick=function(){openFile(f.name,li);};ul.appendChild(li);
  });
  status("连接成功，共 "+d.files.length+" 个文件");
 }catch(e){status("连接失败："+e.message);}
}
async function openFile(n,li){
 cur=n;document.querySelectorAll("#list li").forEach(function(x){x.className="";});
 if(li)li.className="active";document.getElementById("dlbtn").style.display="inline-block";
 status("正在下载 "+n+"…");
 try{var r=await api("/api/files/"+encodeURIComponent(n));if(!r.ok)throw new Error("HTTP "+r.status);document.getElementById("editor").value=await r.text();status("已打开 "+n);}
 catch(e){status("下载失败："+e.message);}
}
async function upload(){
 if(!cur){status("请先选择文件");return;}
 status("正在上传…");
 try{var r=await api("/api/files/"+encodeURIComponent(cur),{method:"PUT",headers:{"Content-Type":"text/plain; charset=utf-8"},body:document.getElementById("editor").value});
 var d=await r.json();if(!r.ok)throw new Error(d.message||d.error||("HTTP "+r.status));
 status(d.changed?"保存成功":"内容未变化，无需上传");loadList();}
 catch(e){status("保存失败："+e.message);}
}
function download(){
 var blob=new Blob([document.getElementById("editor").value],{type:"text/plain;charset=utf-8"});
 var a=document.createElement("a");a.href=URL.createObjectURL(blob);a.download=cur||"rime.txt";a.click();URL.revokeObjectURL(a.href);
}
document.getElementById("token").value=sessionStorage.getItem("rime_token")||"";
loadList();
</script></body></html>`;
