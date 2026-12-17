// The F-Droid repository of Ghost Messenger, private or public.
//
// The Worker is deployed by hand in the Cloudflare dashboard: it owns an R2
// bucket binding called REPO and the bindings and secrets the deployment needs.
// See the "F-Droid" section of README.md for the one-time setup.
//
// A private deployment guards reads with HTTP Basic auth, because that is the
// only scheme the F-Droid client sends (it cannot do bearer tokens, Cloudflare
// Access or signed URLs). A public deployment sets PUBLIC_READS to "true" and
// serves reads without credentials. Writes always need the admin token, so the
// credentials the phone carries cannot change the repository.
//
// The bucket stays private: the objects are never served by Cloudflare directly
// and no r2.dev address is enabled.

const REALM = "Ghost Messenger";

export default {
  async fetch(request, env) {
    const key = new URL(request.url).pathname.replace(/^\/+/, "");
    if (key === "") return notFound();

    if (request.method === "PUT" || request.method === "DELETE") {
      // Fail closed: a missing token is reported as a forbidden write, so an
      // unauthenticated caller learns nothing about the configuration.
      if (!env.ADMIN_TOKEN || !safeEqual(request.headers.get("Authorization") || "", `Bearer ${env.ADMIN_TOKEN}`)) {
        return new Response("forbidden\n", { status: 403 });
      }
      if (!isR2Bucket(env.REPO)) return configurationError(env);
      if (request.method === "DELETE") {
        await env.REPO.delete(key);
        return new Response(null, { status: 204 });
      }
      const stored = await env.REPO.put(key, request.body, {
        httpMetadata: { contentType: contentTypeOf(key) },
      });
      return new Response(`stored ${stored.size} bytes\n`, { status: 201 });
    }

    if (env.PUBLIC_READS !== "true" && !basicAuthOK(request.headers.get("Authorization"), env)) {
      return new Response("unauthorized\n", {
        status: 401,
        headers: {
          "WWW-Authenticate": `Basic realm="${REALM}", charset="UTF-8"`,
          "Cache-Control": "no-store",
        },
      });
    }
    if (!isR2Bucket(env.REPO)) return configurationError(env);
    return serve(env.REPO, key, request);
  },
};

// isR2Bucket tells an R2 binding apart from a plain variable that happens to
// carry the bucket name as a string.
function isR2Bucket(value) {
  return typeof value?.get === "function" && typeof value?.head === "function";
}

// configurationError answers with what this Worker actually sees. A missing
// binding, one added under another name, one left in a version that was never
// deployed and a plain variable holding the bucket name all end up as an opaque
// "error code: 1101", so the message names the entries that are there and the
// type of REPO. Names only and only after the password, so the values never
// leave the Worker.
function configurationError(env) {
  const names = Object.keys(env).sort().join(", ") || "(none)";
  const type = env.REPO === undefined ? "missing" : `a ${typeof env.REPO}`;
  return new Response(`configuration error: the REPO R2 bucket binding is ${type}; env has: ${names}\n`, { status: 500, headers: { "Cache-Control": "no-store" } });
}

// serve streams an object out of R2. Cloudflare does not limit the size of a
// streamed response, which is why the APK is served from R2 and not from the
// Worker's own storage or from Cloudflare Pages (25 MiB per file).
async function serve(bucket, key, request) {
  const headers = new Headers();
  headers.set("Accept-Ranges", "bytes");
  headers.set("Cache-Control", "no-store");

  if (request.method === "HEAD") {
    const head = await bucket.head(key);
    if (head === null) return notFound();
    head.writeHttpMetadata(headers);
    headers.set("ETag", head.httpEtag);
    headers.set("Content-Length", String(head.size));
    return new Response(null, { status: 200, headers });
  }
  if (request.method !== "GET") {
    return new Response("method not allowed\n", { status: 405, headers: { Allow: "GET, HEAD, PUT, DELETE" } });
  }

  const range = parseRange(request.headers.get("Range"));
  const object = await bucket.get(key, range ? { range } : undefined);
  if (object === null || object.body === null) return notFound();
  object.writeHttpMetadata(headers);
  headers.set("ETag", object.httpEtag);
  if (range === null) {
    headers.set("Content-Length", String(object.size));
    return new Response(object.body, { status: 200, headers });
  }
  const start = object.range?.offset ?? range.offset;
  const length = object.range?.length ?? object.size - start;
  headers.set("Content-Length", String(length));
  headers.set("Content-Range", `bytes ${start}-${start + length - 1}/${object.size}`);
  return new Response(object.body, { status: 206, headers });
}

// parseRange understands the single "bytes=<from>-<to>" form an APK download
// resume sends, and ignores anything else, so a malformed header cannot make
// the Worker fail.
function parseRange(value) {
  if (!value) return null;
  const match = /^bytes=(\d+)-(\d*)$/.exec(value.trim());
  if (match === null) return null;
  const offset = Number(match[1]);
  if (match[2] === "") return { offset };
  const last = Number(match[2]);
  if (last < offset) return null;
  return { offset, length: last - offset + 1 };
}

function basicAuthOK(header, env) {
  if (!header || !header.startsWith("Basic ")) return false;
  if (!env.BASIC_USER || !env.BASIC_PASS) return false;
  let decoded;
  try {
    decoded = atob(header.slice("Basic ".length));
  } catch {
    return false;
  }
  const separator = decoded.indexOf(":");
  if (separator < 0) return false;
  return safeEqual(decoded.slice(0, separator), env.BASIC_USER) && safeEqual(decoded.slice(separator + 1), env.BASIC_PASS);
}

// safeEqual compares without leaking the length or the position of the mismatch
// through timing.
function safeEqual(got, want) {
  const left = new TextEncoder().encode(got);
  const right = new TextEncoder().encode(want);
  let diff = left.length ^ right.length;
  const length = Math.max(left.length, right.length);
  for (let i = 0; i < length; i++) {
    diff |= (left[i] ?? 0) ^ (right[i] ?? 0);
  }
  return diff === 0;
}

function contentTypeOf(key) {
  if (key.endsWith(".apk")) return "application/vnd.android.package-archive";
  if (key.endsWith(".jar")) return "application/java-archive";
  if (key.endsWith(".json")) return "application/json";
  if (key.endsWith(".png")) return "image/png";
  return "application/octet-stream";
}

function notFound() {
  return new Response("not found\n", { status: 404 });
}
