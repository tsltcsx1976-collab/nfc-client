<!DOCTYPE html>
<html lang="zh-CN">
<head>
  <meta charset="UTF-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
  <title>NFC 远程读写 · 最简控制台</title>
  <style>
    body { font-family: Arial, sans-serif; max-width: 820px; margin: 28px auto; padding: 0 16px; background: #12161f; color: #e6edf3; }
    .card { background: #1b2230; border: 1px solid #2d3748; border-radius: 10px; padding: 16px; margin-bottom: 16px; }
    label { display: block; margin-bottom: 6px; font-size: 14px; color: #9fb0c7; }
    input, select, textarea { width: 100%; box-sizing: border-box; padding: 10px; border-radius: 6px; border: 1px solid #3b475e; background: #0f131b; color: #fff; margin-bottom: 12px; }
    .row { display: flex; gap: 12px; flex-wrap: wrap; }
    .col { flex: 1; min-width: 170px; }
    button { padding: 10px 16px; border: none; border-radius: 6px; background: #2563eb; color: #fff; cursor: pointer; margin-right: 8px; margin-bottom: 6px; }
    button.secondary { background: #374151; }
    button.success { background: #047857; }
    button.danger { background: #b91c1c; }
    button.warn { background: #b45309; }
    #log { background: #0b0e14; border: 1px solid #263042; border-radius: 8px; padding: 12px; height: 240px; overflow-y: auto; font-family: Consolas, monospace; font-size: 13px; white-space: pre-wrap; }
    #cardResultBox { background: #0b0e14; border: 1px solid #263042; border-radius: 8px; padding: 12px; min-height: 70px; max-height: 260px; overflow-y: auto; font-family: Consolas, monospace; font-size: 12px; white-space: pre-wrap; }
    .empty-ans { color: #34d399; font-weight: bold; font-size: 15px; margin-bottom: 8px; }
    .data-ans { color: #60a5fa; font-weight: bold; margin-bottom: 8px; }
    .ok { color: #34d399; font-weight: bold; }
    .err { color: #f87171; font-weight: bold; }
  </style>
</head>
<body>
  <h2>NFC 远程读写 · 最简控制台</h2>

  <div class="card">
    <label for="wsUrl">中继地址</label>
    <input id="wsUrl" type="text" value="ws://127.0.0.1:8765" />

    <label for="code">6 位会话码</label>
    <input id="code" type="text" placeholder="输入手机端当前显示的 6 位数字" />

    <button id="btnConnect" type="button">连接并加入会话</button>
    <button id="btnClose" type="button" class="secondary">断开</button>
    <p>状态：<span id="status" class="err">未连接</span></p>
  </div>

  <div class="card">
    <div class="row">
      <div class="col">
        <label for="cmd">指令类型</label>
        <select id="cmd">
          <option value="CMD_DUMP_ALL">全卡读取 (CMD_DUMP_ALL)</option>
          <option value="CMD_DUMP_SECTOR">单扇区读取 (CMD_DUMP_SECTOR)</option>
        </select>
      </div>
      <div class="col">
        <label for="sector">扇区（0 - 15）</label>
        <select id="sector"></select>
      </div>
      <div class="col">
        <label for="batchSize">每批密钥数</label>
        <input id="batchSize" type="number" min="1" max="200" value="15" />
      </div>
      <div class="col">
        <label for="interval">间隔（毫秒）</label>
        <input id="interval" type="number" min="300" max="60000" step="100" value="2500" />
      </div>
    </div>

    <label for="keysText">密钥列表（12 位十六进制，逗号/空格/换行分隔）</label>
    <textarea id="keysText" rows="3">FFFFFFFFFFFF, 000000000000, A0A1A2A3A4A5, D3F7D3F7D3F7, 4D3A99C351DD, 1A982C7E459A</textarea>

    <label for="jsonBox">发送 JSON</label>
    <textarea id="jsonBox" rows="2"></textarea>

    <button id="btnSend" type="button">发送当前 JSON</button>
    <button id="btnCrack16" type="button" class="warn">内置密钥扫16扇区并回传</button>
    <button id="btnBatchStart" type="button" class="success">开始分批发送</button>
    <button id="btnBatchStop" type="button" class="danger">停止分批</button>
    <button id="btnClear" type="button" class="secondary">清空日志</button>
  </div>

  <div class="card">
    <label>空卡识别与 16 扇区回传结果</label>
    <div id="cardAnswer" class="data-ans">等待读取结果...</div>
    <div id="cardResultBox">暂无数据</div>
  </div>

  <div class="card">
    <label>日志</label>
    <div id="log"></div>
  </div>

  <script>
    (function () {
      const BUILT_IN_KEYS = [
        "FFFFFFFFFFFF", "000000000000", "A0A1A2A3A4A5", "D3F7D3F7D3F7",
        "B0B1B2B3B4B5", "4D3A99C351DD", "1A982C7E459A", "AABBCCDDEEFF",
        "714C5C886E97", "587EE5F9350F", "A0478CC39091", "533CB6C723F6",
        "8FD0A4F256E9"
      ];

      const wsUrlEl = document.getElementById("wsUrl");
      const codeEl = document.getElementById("code");
      const statusEl = document.getElementById("status");
      const cmdEl = document.getElementById("cmd");
      const sectorEl = document.getElementById("sector");
      const batchSizeEl = document.getElementById("batchSize");
      const intervalEl = document.getElementById("interval");
      const keysTextEl = document.getElementById("keysText");
      const jsonBoxEl = document.getElementById("jsonBox");
      const cardAnswerEl = document.getElementById("cardAnswer");
      const cardResultBoxEl = document.getElementById("cardResultBox");
      const logEl = document.getElementById("log");

      let ws = null;
      let timer = null;
      let batches = [];
      let idx = 0;

      for (let i = 0; i < 16; i++) {
        const o = document.createElement("option");
        o.value = String(i);
        o.textContent = "扇区 " + i;
        sectorEl.appendChild(o);
      }

      function addLog(msg) {
        logEl.textContent += `[${new Date().toLocaleTimeString()}] ${msg}\n`;
        logEl.scrollTop = logEl.scrollHeight;
      }

      function setStat(ok, text) {
        statusEl.textContent = text;
        statusEl.className = ok ? "ok" : "err";
      }

      function parseKeys(includeBuiltIn) {
        const list = [];
        keysTextEl.value.split(/[\s,;，；\r\n]+/).forEach((part) => {
          const k = part.trim().toUpperCase();
          if (/^[0-9A-F]{12}$/.test(k) && !list.includes(k)) list.push(k);
        });
        if (includeBuiltIn) {
          BUILT_IN_KEYS.forEach((k) => {
            if (!list.includes(k)) list.push(k);
          });
        }
        return list;
      }

      function isZeroHex(hex) {
        return typeof hex === "string" && hex.length > 0 && /^0+$/.test(hex.trim());
      }

      function checkEmptyCard(sectors) {
        if (!Array.isArray(sectors) || sectors.length === 0) return false;
        let authed = 0;
        let hasNonZero = false;
        sectors.forEach((sec) => {
          if (sec && sec.status === "OK" && Array.isArray(sec.blocks)) {
            authed++;
            const sNo = Number(sec.sector ?? 0);
            sec.blocks.forEach((blk, i) => {
              const isData = !(sNo === 0 && i === 0) && i < sec.blocks.length - 1;
              if (isData && !isZeroHex(blk)) hasNonZero = true;
            });
          }
        });
        return authed > 0 && !hasNonZero;
      }

      function format16Sectors(sectors) {
        if (!Array.isArray(sectors) || sectors.length === 0) return "未返回扇区数据";
        const lines = [];
        for (let s = 0; s < 16; s++) {
          const sec = sectors.find((x) => Number(x.sector) === s);
          if (!sec) {
            lines.push(`扇区 ${s}: 未返回`);
          } else if (sec.status === "OK") {
            const blks = Array.isArray(sec.blocks) ? sec.blocks.join(" | ") : "";
            lines.push(`扇区 ${s}: [OK] Key=${sec.key || "-"} | ${blks}`);
          } else {
            lines.push(`扇区 ${s}: [${sec.status}]`);
          }
        }
        return lines.join("\n");
      }

      function handleDumpResult(d) {
        if (d.type === "DUMP_ALL_RESULT") {
          const sectors = Array.isArray(d.sectors) ? d.sectors : [];
          const uid = d.uid || "UNKNOWN";
          const isEmpty = d.isEmptyCard === true || checkEmptyCard(sectors);
          cardResultBoxEl.textContent = `UID: ${uid}\n` + format16Sectors(sectors);

          if (isEmpty) {
            cardAnswerEl.className = "empty-ans";
            cardAnswerEl.textContent = "这是一张空卡";
            addLog("这是一张空卡");
            if (ws && ws.readyState === WebSocket.OPEN) {
              const ack = JSON.stringify({
                type: "EMPTY_CARD_ANSWER",
                uid,
                answer: "这是一张空卡"
              });
              ws.send(ack);
              addLog("已回传：" + ack);
            }
          } else {
            const okCount = sectors.filter((x) => x.status === "OK").length;
            cardAnswerEl.className = "data-ans";
            cardAnswerEl.textContent = `已破解/读取 ${okCount}/16 个扇区（UID: ${uid}）`;
            if (ws && ws.readyState === WebSocket.OPEN) {
              const payload = JSON.stringify({
                type: "CRACKED_16_SECTORS_RESULT",
                uid,
                okCount,
                sectors
              });
              ws.send(payload);
              addLog("已回传 16 扇区数据，成功扇区数: " + okCount);
            }
          }
        } else if (d.type === "READ_RESULT") {
          cardResultBoxEl.textContent = JSON.stringify(d, null, 2);
          if (d.isEmptySector === true) {
            cardAnswerEl.className = "empty-ans";
            cardAnswerEl.textContent = "这是一张空卡";
            addLog("这是一张空卡");
          } else {
            cardAnswerEl.className = "data-ans";
            cardAnswerEl.textContent = `扇区 ${d.sector ?? "?"} 状态: ${d.status || "-"} | Key: ${d.key || "-"}`;
          }
        }
      }

      function makePayload(customKeys) {
        const ks = Array.isArray(customKeys) ? customKeys : parseKeys(false);
        if (cmdEl.value === "CMD_DUMP_SECTOR") {
          return { type: "CMD_DUMP_SECTOR", sector: Number(sectorEl.value), keys: ks.length ? ks : ["FFFFFFFFFFFF"] };
        }
        const obj = { type: "CMD_DUMP_ALL" };
        if (ks.length) obj.keys = ks;
        return obj;
      }

      function syncJson() {
        jsonBoxEl.value = JSON.stringify(makePayload());
      }

      [cmdEl, sectorEl, keysTextEl].forEach((el) => {
        el.addEventListener("input", syncJson);
        el.addEventListener("change", syncJson);
      });
      syncJson();

      document.getElementById("btnConnect").addEventListener("click", () => {
        const url = wsUrlEl.value.trim();
        const code = codeEl.value.trim();
        if (!url || !code) return alert("请填写中继地址和 6 位会话码");
        if (ws) { try { ws.close(); } catch (_) {} ws = null; }

        addLog("正在连接 " + url);
        try {
          ws = new WebSocket(url);
        } catch (e) {
          addLog("WebSocket 创建失败：" + e.message);
          return;
        }

        ws.onopen = () => {
          setStat(true, "已连中继，正在加入会话...");
          const joinMsg = JSON.stringify({ type: "JOIN_MASTER", code });
          ws.send(joinMsg);
          addLog("已发送：" + joinMsg);
        };

        ws.onmessage = (e) => {
          addLog("收到：" + e.data);
          try {
            const d = JSON.parse(e.data);
            if (d.type === "JOIN_SUCCESS") setStat(true, "已加入会话 " + (d.code || code));
            if (d.type === "DUMP_ALL_RESULT" || d.type === "READ_RESULT") {
              handleDumpResult(d);
            }
          } catch (_) {}
        };

        ws.onerror = () => addLog("连接出错，请检查中继服务是否启动及地址/端口是否正确");
        ws.onclose = (e) => {
          if (timer) { clearTimeout(timer); timer = null; }
          setStat(false, "未连接");
          addLog("连接关闭 (code=" + e.code + ")");
        };
      });

      document.getElementById("btnClose").addEventListener("click", () => {
        if (timer) { clearTimeout(timer); timer = null; }
        if (ws) { ws.close(); ws = null; }
      });

      function sendStr(str) {
        if (!ws || ws.readyState !== WebSocket.OPEN) return alert("请先连接并加入会话");
        ws.send(str);
        addLog("已发送：" + str);
      }

      document.getElementById("btnSend").addEventListener("click", () => {
        const txt = jsonBoxEl.value.trim();
        if (txt) sendStr(txt);
      });

      document.getElementById("btnCrack16").addEventListener("click", () => {
        const ks = parseKeys(true);
        cmdEl.value = "CMD_DUMP_ALL";
        const payload = JSON.stringify({ type: "CMD_DUMP_ALL", keys: ks });
        jsonBoxEl.value = payload;
        cardAnswerEl.className = "data-ans";
        cardAnswerEl.textContent = `正在用 ${ks.length} 个内置/列表密钥扫描 16 个扇区...`;
        sendStr(payload);
      });

      function stepBatch() {
        if (idx >= batches.length) {
          timer = null;
          addLog("分批发送完成");
          return;
        }
        const payload = JSON.stringify(makePayload(batches[idx]));
        jsonBoxEl.value = payload;
        sendStr(payload);
        idx++;
        if (idx < batches.length) {
          timer = setTimeout(stepBatch, Math.max(300, Number(intervalEl.value || 2500)));
        } else {
          timer = null;
        }
      }

      document.getElementById("btnBatchStart").addEventListener("click", () => {
        if (!ws || ws.readyState !== WebSocket.OPEN) return alert("请先连接并加入会话");
        const ks = parseKeys(true);
        if (!ks.length) return alert("没有有效密钥");
        const size = Math.max(1, Number(batchSizeEl.value || 15));
        batches = [];
        for (let i = 0; i < ks.length; i += size) batches.push(ks.slice(i, i + size));
        idx = 0;
        if (timer) clearTimeout(timer);
        addLog(`开始分批发送：共 ${ks.length} 个密钥，每批 ${size} 个，共 ${batches.length} 批`);
        stepBatch();
      });

      document.getElementById("btnBatchStop").addEventListener("click", () => {
        if (timer) { clearTimeout(timer); timer = null; }
        addLog("已停止分批发送");
      });

      document.getElementById("btnClear").addEventListener("click", () => {
        logEl.textContent = "";
      });
    })();
  </script>
</body>
</html>
```[cite: 1, 7]

> 安全提示：中继服务暂无身份认证，测试期间注意及时关闭服务或端口暴露，所有 NFC 读写与密钥测试仅限本人合法持有或明确授权的卡片与设备。
