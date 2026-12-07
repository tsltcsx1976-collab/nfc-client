package com.example.nfcremoteclient

import android.app.PendingIntent
import android.content.Intent
import android.graphics.Color
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.MifareClassic
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import okhttp3.*
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {
    private var nfcAdapter: NfcAdapter? = null
    private var currentTag: Tag? = null
    private var webSocket: WebSocket? = null
    private lateinit var tvStatus: TextView
    private lateinit var tvLogs: TextView
    private lateinit var logScroll: ScrollView

    // 替换为你的内网穿透地址（注意把 tcp:// 改成 ws://）或云服务器公网IP / 局域网IP
    private val serverUrl = "ws://100.119.185.42:8765"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

            val root = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(36, 48, 36, 36)
                setBackgroundColor(Color.parseColor("#10141C"))
            }

            tvStatus = TextView(this).apply {
                textSize = 17f
                setTextColor(Color.WHITE)
                setPadding(16, 16, 16, 20)
                text = "Initializing..."
            }

            tvLogs = TextView(this).apply {
                textSize = 13f
                setTextColor(Color.parseColor("#A5F3FC"))
                setPadding(12, 12, 12, 12)
            }

            logScroll = ScrollView(this).apply {
                setBackgroundColor(Color.parseColor("#090C10"))
                addView(tvLogs)
            }

            val lpStatus = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            val lpLogs = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )

            root.addView(tvStatus, lpStatus)
            root.addView(logScroll, lpLogs)
            setContentView(root)

            nfcAdapter = NfcAdapter.getDefaultAdapter(this)
            if (nfcAdapter == null) {
                setStatus("No NFC Adapter")
                appendLog("设备不支持 NFC")
                return
            }
            if (nfcAdapter?.isEnabled == false) {
                setStatus("NFC Disabled - Please turn on NFC")
                appendLog("系统 NFC 未开启")
            }

            connectWebSocket()
        } catch (e: Exception) {
            val errView = TextView(this).apply {
                textSize = 16f
                setPadding(32, 48, 32, 32)
                text = "Init Error: ${e.message}"
            }
            setContentView(errView)
        }
    }

    private fun nowStr(): String =
        SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())

    private fun setStatus(msg: String) {
        runOnUiThread { tvStatus.text = msg }
    }

    private fun appendLog(msg: String) {
        runOnUiThread {
            tvLogs.append("[${nowStr()}] $msg\n")
            logScroll.post { logScroll.fullScroll(ScrollView.FOCUS_DOWN) }
        }
    }

    private fun connectWebSocket() {
        setStatus("Connecting:\n$serverUrl")
        appendLog("正在连接 $serverUrl ...")

        val client = OkHttpClient()
        val request = Request.Builder().url(serverUrl).build()

        webSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                appendLog("WebSocket 已连接，发送 REGISTER_CLIENT")
                ws.send(JSONObject().put("type", "REGISTER_CLIENT").toString())
            }

            override fun onMessage(ws: WebSocket, text: String) {
                appendLog("收到: $text")
                try {
                    val json = JSONObject(text)
                    when (json.optString("type")) {
                        "SESSION_CREATED" -> {
                            val code = json.optString("code")
                            setStatus("Connected!\nServer: $serverUrl\nCode: $code\n\nPut IC Card on back...")
                        }
                        "MASTER_CONNECTED" -> {
                            appendLog("控制台已加入会话")
                        }
                        "CMD_DUMP_ALL" -> {
                            val keys = parseKeysArray(json.optJSONArray("keys"))
                            handleDumpAll(ws, keys)
                        }
                        "CMD_DUMP_SECTOR" -> {
                            val sector = json.optInt("sector", 0)
                            val keys = parseKeysArray(json.optJSONArray("keys"))
                            handleDumpSectorWithKeys(ws, sector, keys)
                        }
                        "CMD_READ_SECTOR" -> {
                            handleReadSector(ws, json.optInt("sector", 0), json.optString("key", "FFFFFFFFFFFF"))
                        }
                        "CMD_WRITE_BLOCK" -> {
                            handleWriteBlock(
                                ws,
                                json.optInt("block", 0),
                                json.optString("key", "FFFFFFFFFFFF"),
                                json.optString("data", "")
                            )
                        }
                    }
                } catch (e: Exception) {
                    appendLog("解析消息异常: ${e.message}")
                    ws.send(JSONObject().put("type", "ERROR").put("msg", e.message ?: "Parse error").toString())
                }
            }

            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                val codeInfo = response?.code?.let { " (HTTP $it)" } ?: ""
                setStatus("Connect Failed$codeInfo:\n${t.message}\nURL: $serverUrl")
                appendLog("连接失败$codeInfo: ${t.message}")
            }

            override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                appendLog("连接已关闭 ($code): $reason")
            }
        })
    }

    private fun parseKeysArray(arr: JSONArray?): List<String> {
        val list = mutableListOf<String>()
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val k = arr.optString(i).trim().uppercase()
                if (k.matches(Regex("^[0-9A-F]{12}$")) && !list.contains(k)) {
                    list.add(k)
                }
            }
        }
        if (list.isEmpty()) list.add("FFFFFFFFFFFF")
        return list
    }

    override fun onResume() {
        super.onResume()
        val intent = Intent(this, javaClass).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        val pendingIntent = PendingIntent.getActivity(this, 0, intent, flags)
        nfcAdapter?.enableForegroundDispatch(this, pendingIntent, null, null)
    }

    override fun onPause() {
        super.onPause()
        nfcAdapter?.disableForegroundDispatch(this)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (NfcAdapter.ACTION_TAG_DISCOVERED == intent.action ||
            NfcAdapter.ACTION_TECH_DISCOVERED == intent.action ||
            NfcAdapter.ACTION_NDEF_DISCOVERED == intent.action
        ) {
            currentTag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(NfcAdapter.EXTRA_TAG, Tag::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(NfcAdapter.EXTRA_TAG)
            }
            val uidHex = currentTag?.id?.joinToString("") { "%02X".format(it) } ?: "UNKNOWN"
            appendLog("检测到卡片 UID: $uidHex")
            webSocket?.send(JSONObject().put("type", "TAG_DETECTED").put("uid", uidHex).toString())
        }
    }

    private fun handleDumpAll(ws: WebSocket, keys: List<String>) {
        val tag = currentTag
        if (tag == null) {
            appendLog("未检测到卡片，无法执行 CMD_DUMP_ALL")
            ws.send(JSONObject().put("type", "ERROR").put("msg", "No tag present").toString())
            return
        }
        val mfc = MifareClassic.get(tag)
        if (mfc == null) {
            appendLog("当前卡片不是 MifareClassic")
            ws.send(JSONObject().put("type", "ERROR").put("msg", "Tag is not MifareClassic").toString())
            return
        }
        val uidHex = tag.id?.joinToString("") { "%02X".format(it) } ?: "UNKNOWN"
        try {
            if (!mfc.isConnected) mfc.connect()
            val sectorsTotal = mfc.sectorCount
            val sectorsArr = JSONArray()
            appendLog("开始全卡读取 UID=$uidHex，共 $sectorsTotal 扇区，密钥数=${keys.size}")

            for (sector in 0 until sectorsTotal) {
                var authedKey: String? = null
                var authOk = false
                for (keyHex in keys) {
                    val keyBytes = hexToBytes(keyHex)
                    if (mfc.authenticateSectorWithKeyA(sector, keyBytes) ||
                        mfc.authenticateSectorWithKeyB(sector, keyBytes)
                    ) {
                        authedKey = keyHex
                        authOk = true
                        break
                    }
                }

                val sectorObj = JSONObject().put("sector", sector)
                if (authOk) {
                    val blocksArr = JSONArray()
                    val start = mfc.sectorToBlock(sector)
                    val count = mfc.getBlockCountInSector(sector)
                    for (i in 0 until count) {
                        val raw = mfc.readBlock(start + i)
                        blocksArr.put(raw.joinToString("") { "%02X".format(it) })
                    }
                    sectorObj.put("status", "OK")
                        .put("key", authedKey)
                        .put("blocks", blocksArr)
                    appendLog("扇区 $sector 认证成功 (key=$authedKey)")
                } else {
                    sectorObj.put("status", "AUTH_FAILED")
                }
                sectorsArr.put(sectorObj)
            }

            val resp = JSONObject()
                .put("type", "DUMP_ALL_RESULT")
                .put("status", "OK")
                .put("uid", uidHex)
                .put("sectorsTotal", sectorsTotal)
                .put("sectors", sectorsArr)
            ws.send(resp.toString())
            appendLog("已回传 DUMP_ALL_RESULT")
        } catch (e: Exception) {
            appendLog("全卡读取异常: ${e.message}")
            ws.send(JSONObject().put("type", "ERROR").put("msg", e.message ?: "Dump failed").toString())
        }
    }

    private fun handleDumpSectorWithKeys(ws: WebSocket, sector: Int, keys: List<String>) {
        val mfc = MifareClassic.get(currentTag ?: run {
            ws.send(JSONObject().put("type", "ERROR").put("msg", "No tag present").toString())
            return
        }) ?: run {
            ws.send(JSONObject().put("type", "ERROR").put("msg", "Tag is not MifareClassic").toString())
            return
        }
        try {
            if (!mfc.isConnected) mfc.connect()
            var authedKey: String? = null
            var authOk = false
            for (keyHex in keys) {
                val keyBytes = hexToBytes(keyHex)
                if (mfc.authenticateSectorWithKeyA(sector, keyBytes) ||
                    mfc.authenticateSectorWithKeyB(sector, keyBytes)
                ) {
                    authedKey = keyHex
                    authOk = true
                    break
                }
            }
            val resp = JSONObject().put("type", "READ_RESULT").put("sector", sector)
            if (authOk) {
                val arr = JSONArray()
                val start = mfc.sectorToBlock(sector)
                for (i in 0 until mfc.getBlockCountInSector(sector)) {
                    arr.put(mfc.readBlock(start + i).joinToString("") { "%02X".format(it) })
                }
                resp.put("status", "OK").put("key", authedKey).put("blocks", arr)
            } else {
                resp.put("status", "AUTH_FAILED")
            }
            ws.send(resp.toString())
        } catch (e: Exception) {
            ws.send(JSONObject().put("type", "ERROR").put("msg", e.message ?: "Read failed").toString())
        }
    }

    private fun handleReadSector(ws: WebSocket, sector: Int, keyHex: String) {
        handleDumpSectorWithKeys(ws, sector, listOf(keyHex))
    }

    private fun handleWriteBlock(ws: WebSocket, block: Int, keyHex: String, dataHex: String) {
        val mfc = MifareClassic.get(currentTag ?: return) ?: return
        try {
            if (!mfc.isConnected) mfc.connect()
            val sector = mfc.blockToSector(block)
            val keyBytes = hexToBytes(keyHex)
            val auth = mfc.authenticateSectorWithKeyA(sector, keyBytes) ||
                mfc.authenticateSectorWithKeyB(sector, keyBytes)
            if (auth) {
                mfc.writeBlock(block, hexToBytes(dataHex))
                ws.send(
                    JSONObject().put("type", "WRITE_RESULT")
                        .put("block", block)
                        .put("status", "OK")
                        .toString()
                )
            } else {
                ws.send(
                    JSONObject().put("type", "WRITE_RESULT")
                        .put("block", block)
                        .put("status", "AUTH_FAILED")
                        .toString()
                )
            }
        } catch (e: Exception) {
            ws.send(JSONObject().put("type", "ERROR").put("msg", e.message).toString())
        }
    }

    private fun hexToBytes(hex: String): ByteArray {
        val clean = hex.trim()
        require(clean.length % 2 == 0) { "Invalid hex length: $clean" }
        return ByteArray(clean.length / 2) {
            clean.substring(it * 2, it * 2 + 2).toInt(16).toByte()
        }
    }
}
