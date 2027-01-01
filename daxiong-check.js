// 大雄每日检测：出口IP + AI服务连通性，通知推送
function get(url) {
  return new Promise(resolve => {
    $httpClient.get({ url, timeout: 8 }, (err, resp, data) => {
      resolve({ err, status: resp ? resp.status : 0, data });
    });
  });
}
(async () => {
  const ip = await get("https://ipapi.co/json/");
  let ipText = "IP检测失败";
  try {
    const j = JSON.parse(ip.data);
    ipText = `${j.ip} · ${j.country_name || ""} ${j.city || ""} · ${j.org || ""}`;
  } catch (e) {}
  const targets = [
    ["ChatGPT", "https://chatgpt.com/"],
    ["Gemini", "https://gemini.google.com/"],
    ["Claude", "https://claude.ai/"],
    ["Netflix", "https://www.netflix.com/"]
  ];
  const results = [];
  for (const [name, url] of targets) {
    const r = await get(url);
    results.push(`${name} ${!r.err && r.status > 0 && r.status < 500 ? "✓" : "✗"}`);
  }
  $notification.post("🌐 节点与服务检测", ipText, results.join("  "));
  $done();
})();
