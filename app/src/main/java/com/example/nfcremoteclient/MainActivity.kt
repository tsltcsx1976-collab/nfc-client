<!DOCTYPE html>
<html lang="zh-CN">
<head>
  <meta charset="UTF-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
  <title>NFC 远程读写 · 参数手动控制端</title>
  <style>
    body { font-family: Arial, sans-serif; max-width: 820px; margin: 28px auto; padding: 0 16px; background: #12161f; color: #e6edf3; }
    .card { background: #1b2230; border: 1px solid #2d3748; border-radius: 10px; padding: 16px; margin-bottom: 16px; }
    label { display: block; margin-bottom: 6px; font-size: 14px; color: #9fb0c7; }
    input, select, textarea { width: 100%; box-sizing: border-box; padding: 10px; border-radius: 6px; border: 1px solid #3b475e; background: #0f131b; color: #fff; margin-bottom: 12px; }
    .row { display: flex; gap: 12px; flex-wrap: wrap; }
    .col { flex: 1; min-width: 180px; }
    .key-list { display: flex; flex-wrap: wrap; gap: 8px 14px; margin-bottom: 12px; }
    .key-item { display: inline-flex; align-items: center; gap: 6px; font-size: 13px; color: #dbeafe; background: #111827; padding: 6px 10px; border-radius: 6px; border: 1px solid #2b3548; cursor: pointer; }
    .key-item input { width: auto; margin: 0; }
    button { padding: 10px 16px; border: none; border-radius: 6px; background: #2563eb; color: #fff; cursor: pointer; margin-right: 8px; margin-bottom: 6px; }
    button.secondary { background: #374151; }
    button.warn { background: #b45309; }
    button:hover { opacity: 0.92; }
    #log { background: #0b0e14; border: 1px solid #263042; border-radius: 8px; padding: 12px; height: 260px; overflow-y: auto; font-family: Consolas, monospace; font-size: 13px; white-space: pre-wrap; }
    .status-ok { color: #34d399; font-weight: bold; }
    .status-err { color: #f87171; font-weight: bold; }
    .hint { font-size: 12px; color: #94a3b8; margin-top: -6px; margin-bottom: 12px; }
  </style>
</head>
<body>
  <h2>NFC 远程读写 · 电脑端控制台</h2>

  <div class="card">
    <label for="wsUrl">本地中继地址</label>
    <input id="wsUrl" type="text" value="ws://127.0.0.1:8765" />

    <label for="sessionCode">手机端会话码（6 位数字）</label>
    <input id="sessionCode" type="text" placeholder="例如：735944" />

    <button id="btnConnect">连接并加入会话 (JOIN_MASTER)</button>
    <button id="btnDisconnect" class="secondary">断开连接</button>
    <p>连接状态：<span id="statusText" class="status-err">未连接</span></p>
  </div>

  <div class="card">
    <div class="row">
      <div class="col">
        <label for="cmdType">选择指令类型</label>
        <select id="cmdType">
          <option value="CMD_DUMP_ALL">全卡读取 (CMD_DUMP_ALL)</option>
          <option value="CMD_DUMP_SECTOR">单扇区读取 (CMD_DUMP_SECTOR)</option>
          <option value="CMD_WRITE_SECTOR">单扇区写入 (CMD_WRITE_SECTOR)</option>
          <option value="MASTER_MSG">发送普通消息 (MASTER_MSG)</option>
        </select>
      </div>
      <div class="col" id="sectorBox">
        <label for="sectorSelect">选择扇区（0 - 15）</label>
        <select id="sectorSelect"></select>
      </div>
      <div class="col" id="writeBlock0Box" style="display:none;">
        <label for="writeBlock0Select">是否允许写入 0 块 (write_block0)</label>
        <select id="writeBlock0Select">
          <option value="true">true（允许）</option>
          <option value="false">false（跳过第 0 块）</option>
        </select>
      </div>
    </div>

    <div id="keysBox">
      <label>选择扇区密钥（可多选，留空则手机端自动走内置默认密钥）</label>
      <div class="key-list" id="presetKeys">
        <label class="key-item"><input type="checkbox" value="FFFFFFFFFFFF" checked /> FFFFFFFFFFFF</label>
        <label class="key-item"><input type="checkbox" value="A0A1A2A3A4A5" checked /> A0A1A2A3A4A5</label>
        <label class="key-item"><input type="checkbox" value="D3F7D3F7D3F7" checked /> D3F7D3F7D3F7</label>
        <label class="key-item"><input type="checkbox" value="000000000000" checked /> 000000000000</label>
        <label class="key-item"><input type="checkbox" value="4D3A99C351DD" /> 4D3A99C351DD</label>
        <label class="key-item"><input type="checkbox" value="1A982C7E459A" /> 1A982C7E459A</label>
      </div>
      <label for="extraKeys">补充自定义密钥（多个用逗号、空格或换行分隔，每组 12 位十六进制）</label>
      <input id="extraKeys" type="text" placeholder="例如：112233445566, AABBCCDDEEFF" />
    </div>

    <div id="writeBlocksBox" style="display:none;">
      <label for="blocksInput">写入块数据数组（JSON 数组，每块 32 位十六进制）</label>
      <textarea id="blocksInput" rows="3">["00000000000000000000000000000000","00000000000000000000000000000000","00000000000000000000000000000000","FF078069FFFFFFFFFFFF"]</textarea>
      <div class="hint">单扇区写入仅用于已获授权的自有卡片或兼容测试卡，请核对块内容与扇区尾控制位后再发送。</div>
    </div>

    <label for="msgInput">生成的 JSON / 自定义发送内容（可直接微调后发送）</label>
    <textarea id="msgInput" rows="3"></textarea>

    <button id="btnBuildJson" class="secondary">按上方选项刷新 JSON</button>
    <button id="btnSend">发送当前内容</button>
    <button id="btnQuickDumpAll" class="warn">一键全卡读取</button>
    <button id="btnCopyLog" class="secondary">复制全部日志</button>
    <button id="btnClearLog" class="secondary">清空日志</button>
  </div>

  <div class="card">
    <label>运行日志</label>
    <div id="log"></div>
  </div>

  <script>
    let ws = null;
    const logEl = document.getElementById("log");
    const statusEl = document.getElementById("statusText");
    const cmdTypeEl = document.getElementById("cmdType");
    const sectorSelectEl = document.getElementById("sectorSelect");
    const sectorBoxEl = document.getElementById("sectorBox");
    const keysBoxEl = document.getElementById("keysBox");
    const writeBlock0BoxEl = document.getElementById("writeBlock0Box");
    const writeBlocksBoxEl = document.getElementById("writeBlocksBox");
    const msgInputEl = document.getElementById("msgInput");

    for (let i = 0; i < 16; i++) {
      const opt = document.createElement("option");
      opt.value = String(i);
      opt.textContent = `扇区 ${i}`;
      sectorSelectEl.appendChild(opt);
    }

    function appendLog(text) {
      const time = new Date().toLocaleTimeString();
      logEl.textContent += `[${time}] ${text}\n`;
      logEl.scrollTop = logEl.scrollHeight;
    }

    function setStatus(connected, text) {
      statusEl.textContent = text;
      statusEl.className = connected ? "status-ok" : "status-err";
    }

    function getSelectedKeys() {
      const keys = [];
      document.querySelectorAll('#presetKeys input[type="checkbox"]:checked').forEach(cb => {
        keys.push(cb.value.trim().toUpperCase());
      });
      const extra = document.getElementById("extraKeys").value;
      extra.split(/[\s,;，；]+/).forEach(item => {
        const clean = item.trim().toUpperCase();
        if (/^[0-9A-F]{12}$/.test(clean) && !keys.includes(clean)) {
          keys.push(clean);
        }
      });
      return keys;
    }

    function refreshUiVisibility() {
      const type = cmdTypeEl.value;
      sectorBoxEl.style.display = (type === "CMD_DUMP_SECTOR" || type === "CMD_WRITE_SECTOR") ? "block" : "none";
      keysBoxEl.style.display = (type === "CMD_DUMP_ALL" || type === "CMD_DUMP_SECTOR" || type === "CMD_WRITE_SECTOR") ? "block" : "none";
      writeBlock0BoxEl.style.display = (type === "CMD_WRITE_SECTOR") ? "block" : "none";
      writeBlocksBoxEl.style.display = (type === "CMD_WRITE_SECTOR") ? "block" : "none";
    }

    function buildJsonFromControls() {
      refreshUiVisibility();
      const type = cmdTypeEl.value;
      const keys = getSelectedKeys();
      const sector = Number(sectorSelectEl.value);

      if (type === "CMD_DUMP_ALL") {
        const payload = { type: "CMD_DUMP_ALL" };
        if (keys.length > 0) payload.keys = keys;
        msgInputEl.value = JSON.stringify(payload);
      } else if (type === "CMD_DUMP_SECTOR") {
        const payload = {
          type: "CMD_DUMP_SECTOR",
          sector: sector,
          keys: keys.length > 0 ? keys : ["FFFFFFFFFFFF"]
        };
        msgInputEl.value = JSON.stringify(payload);
      } else if (type === "CMD_WRITE_SECTOR") {
        let blocksArr = [];
        try {
          const parsed = JSON.parse(document.getElementById("blocksInput").value);
          if (Array.isArray(parsed)) blocksArr = parsed;
        } catch (_) {}
        const payload = {
          type: "CMD_WRITE_SECTOR",
          sector: sector,
          keys: keys.length > 0 ? keys : ["FFFFFFFFFFFF"],
          write_block0: document.getElementById("writeBlock0Select").value === "true",
          blocks: blocksArr
        };
        msgInputEl.value = JSON.stringify(payload);
      } else {
        msgInputEl.value = JSON.stringify({ type: "MASTER_MSG", text: "请保持贴卡不要移动" });
      }
    }

    [cmdTypeEl, sectorSelectEl, document.getElementById("extraKeys"), document.getElementById("writeBlock0Select"), document.getElementById("blocksInput")].forEach(el => {
      el.addEventListener("change", buildJsonFromControls);
      el.addEventListener("input", buildJsonFromControls);
    });
    document.querySelectorAll('#presetKeys input[type="checkbox"]').forEach(cb => {
      cb.addEventListener("change", buildJsonFromControls);
    });

    document.getElementById("btnBuildJson").addEventListener("click", buildJsonFromControls);

    document.getElementById("btnConnect").addEventListener("click", () => {
      const url = document.getElementById("wsUrl").value.trim();
      const code = document.getElementById("sessionCode").value.trim();
      if (!url) return alert("请填写中继地址");
      if (!code) return alert("请先填写手机端当前显示的 6 位会话码");
      if (ws) ws.close();

      appendLog(`正在连接 ${url} ...`);
      ws = new WebSocket(url);

      ws.onopen = () => {
        setStatus(true, "已连接中继（等待 JOIN_SUCCESS）");
        appendLog("已连接到本地中继服务器");
        const joinPayload = JSON.stringify({ type: "JOIN_MASTER", code: code });
        ws.send(joinPayload);
        appendLog(`已发送加入会话请求：${joinPayload}`);
      };

      ws.onmessage = (event) => {
        appendLog(`收到消息：${event.data}`);
        try {
          const msg = JSON.parse(event.data);
          if (msg.type === "JOIN_SUCCESS") {
            setStatus(true, `已加入会话 ${msg.code || code}`);
          }
        } catch (_) {}
      };

      ws.onerror = () => {
        appendLog("WebSocket 连接出错，请确认 relay_server.py 已启动且端口 8765 未被占用");
      };

      ws.onclose = () => {
        setStatus(false, "已断开");
        appendLog("连接已关闭");
      };
    });

    document.getElementById("btnDisconnect").addEventListener("click", () => {
      if (ws) ws.close();
    });

    function sendPayload(content) {
      if (!ws || ws.readyState !== WebSocket.OPEN) {
        return alert("请先连接并加入会话");
      }
      let payload = content;
      try {
        JSON.parse(content);
      } catch (_) {
        payload = JSON.stringify({ type: "MASTER_MSG", text: content });
      }
      ws.send(payload);
      appendLog(`已发送：${payload}`);
    }

    document.getElementById("btnSend").addEventListener("click", () => {
      const val = msgInputEl.value.trim();
      if (!val) return alert("请输入或生成要发送的内容");
      sendPayload(val);
    });

    document.getElementById("btnQuickDumpAll").addEventListener("click", () => {
      const keys = getSelectedKeys();
      const payload = { type: "CMD_DUMP_ALL" };
      if (keys.length > 0) payload.keys = keys;
      sendPayload(JSON.stringify(payload));
    });

    document.getElementById("btnCopyLog").addEventListener("click", () => {
      navigator.clipboard?.writeText(logEl.textContent).then(() => {
        appendLog("已复制全部日志到剪贴板");
      }).catch(() => {
        alert("复制失败，请手动框选日志复制");
      });
    });

    document.getElementById("btnClearLog").addEventListener("click", () => {
      logEl.textContent = "";
    });

    buildJsonFromControls();
  </script>
</body>
</html>
