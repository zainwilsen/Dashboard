const MAX = 8 * 1024 * 1024;

const headers = {"Cache-Control":"no-store, no-transform","X-Content-Type-Options":"nosniff"};
function json(value, status=200) { return Response.json(value,{status,headers}); }
export default { async fetch(request) {
  const url = new URL(request.url);
  const path = url.pathname;
  if (request.method === "GET" && path === "/ip") {
    const ip = request.headers.get("CF-Connecting-IP");
    return ip ? json({ip}) : json({error:"unavailable"},503);
  }
  if (request.method === "GET" && path === "/ping") return new Response(null,{status:204,headers});
  if (request.method === "GET" && path === "/download") {
    const size = Number(url.searchParams.get("bytes"));
    if (!Number.isSafeInteger(size) || size < 1 || size > MAX) return json({error:"invalid size"},400);
    const block = crypto.getRandomValues(new Uint8Array(65536));
    let left = size;
    const stream = new ReadableStream({pull(controller) {
      const n = Math.min(left,block.length);
      controller.enqueue(block.subarray(0,n)); left -= n;
      if (!left) controller.close();
    }});
    return new Response(stream,{headers:{...headers,"Content-Type":"application/octet-stream","Content-Length":String(size),"Content-Encoding":"identity"}});
  }
  if (request.method === "POST" && path === "/upload") {
    const size = Number(request.headers.get("Content-Length"));
    if (!Number.isSafeInteger(size) || size < 1 || size > MAX || !request.body) return json({error:"invalid size"},400);
    const reader = request.body.getReader(); let bytes = 0;
    try {
      for (;;) { const {done,value} = await reader.read(); if (done) break;
        bytes += value.byteLength;
        if (bytes > size) { await reader.cancel(); return json({error:"invalid size"},413); }
      }
    } finally { reader.releaseLock(); }
    return bytes === size ? json({bytes}) : json({error:"incomplete upload"},400);
  }
  return json({error:"not found"},404);
}};
