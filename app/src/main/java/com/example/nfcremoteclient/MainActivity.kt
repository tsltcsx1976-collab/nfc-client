package com.example.nfcremoteclient

import android.app.PendingIntent
import android.content.Intent
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.MifareClassic
import android.os.Bundle
import android.view.WindowManager
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import okhttp3.*
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : AppCompatActivity() {

    private var nfcAdapter: NfcAdapter? = null
    private var currentTag: Tag? = null
    private var webSocket: WebSocket? = null
    private lateinit var tvStatus: TextView

    // ⚠️ 务必修改为你的 cpolar 地址（把 tcp:// 改成 ws://）
    private val serverUrl = "	ws://38.tcp.vip.cpolar.cn:13497"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        tvStatus = TextView(this).apply { textSize = 18f; setPadding(40, 60, 40, 40) }
        setContentView(tvStatus)

        nfcAdapter = NfcAdapter.getDefaultAdapter(this)
        if (nfcAdapter == null) {
            tvStatus.text = "当前手机不支持 NFC 功能！"
            return
        }
        connectWebSocket()
    }

    private fun connectWebSocket() {
        tvStatus.text = "正在连接服务器..."
        val client = OkHttpClient()
        val request = Request.Builder().url(serverUrl).build()
        webSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                ws.send(JSONObject().put("type", "REGISTER_CLIENT").toString())
            }

            override fun onMessage(ws: WebSocket, text: String) {
                val json = JSONObject(text)
                when (json.optString("type")) {
                    "SESSION_CREATED" -> {
                        val code = json.optString("code")
                        runOnUiThread { tvStatus.text = "✅ 已连接服务器\n\n会话码(报给师傅): $code\n\n请将门禁卡贴在手机背面不要移动..." }
                    }
                    "MASTER_CONNECTED" -> {
                        runOnUiThread { tvStatus.append("\n[*] 师傅操作端已连入！") }
                    }
                    "CMD_READ_SECTOR" -> {
                        handleReadSector(ws, json.getInt("sector"), json.getString("key"))
                    }
                    "CMD_WRITE_BLOCK" -> {
                        handleWriteBlock(ws, json.getInt("block"), json.getString("key"), json.getString("data"))
                    }
                }
            }

            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                runOnUiThread { tvStatus.text = "❌ 连接服务器失败: ${t.message}" }
            }
        })
    }

    override fun onResume() {
        super.onResume()
        val intent = Intent(this, javaClass).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pendingIntent = PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_MUTABLE)
        nfcAdapter?.enableForegroundDispatch(this, pendingIntent, null, null)
    }

    override fun onPause() {
        super.onPause()
        nfcAdapter?.disableForegroundDispatch(this)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (NfcAdapter.ACTION_TAG_DISCOVERED == intent.action ||
            NfcAdapter.ACTION_TECH_DISCOVERED == intent.action) {
            currentTag = intent.getParcelableExtra(NfcAdapter.EXTRA_TAG)
            val uidHex = currentTag?.id?.joinToString("") { "%02X".format(it) } ?: "UNKNOWN"
            tvStatus.append("\n[+] 检测到卡片 UID: $uidHex (请勿移动)")
            webSocket?.send(JSONObject().put("type", "TAG_DETECTED").put("uid", uidHex).toString())
        }
    }

    private fun handleReadSector(ws: WebSocket, sector: Int, keyHex: String) {
        val tag = currentTag ?: return
        val mfc = MifareClassic.get(tag) ?: return
        try {
            if (!mfc.isConnected) mfc.connect()
            val keyBytes = hexToBytes(keyHex)
            val auth = mfc.authenticateSectorWithKeyA(sector, keyBytes) || mfc.authenticateSectorWithKeyB(sector, keyBytes)
            val resp = JSONObject().put("type", "READ_RESULT").put("sector", sector)
            if (auth) {
                val blocksArray = JSONArray()
                val startBlock = mfc.sectorToBlock(sector)
                for (i in 0 until mfc.getBlockCountInSector(sector)) {
                    blocksArray.put(mfc.readBlock(startBlock + i).joinToString("") { "%02X".format(it) })
                }
                resp.put("status", "OK").put("blocks", blocksArray)
            } else {
                resp.put("status", "AUTH_FAILED")
            }
            ws.send(resp.toString())
        } catch (e: Exception) {
            ws.send(JSONObject().put("type", "ERROR").put("msg", e.message).toString())
        }
    }

    private fun handleWriteBlock(ws: WebSocket, block: Int, keyHex: String, dataHex: String) {
        val tag = currentTag ?: return
        val mfc = MifareClassic.get(tag) ?: return
        try {
            if (!mfc.isConnected) mfc.connect()
            val sector = mfc.blockToSector(block)
            val keyBytes = hexToBytes(keyHex)
            val auth = mfc.authenticateSectorWithKeyA(sector, keyBytes) || mfc.authenticateSectorWithKeyB(sector, keyBytes)
            if (auth) {
                mfc.writeBlock(block, hexToBytes(dataHex))
                ws.send(JSONObject().put("type", "WRITE_RESULT").put("block", block).put("status", "OK").toString())
            } else {
                ws.send(JSONObject().put("type", "WRITE_RESULT").put("block", block).put("status", "AUTH_FAILED").toString())
            }
        } catch (e: Exception) {
            ws.send(JSONObject().put("type", "ERROR").put("msg", e.message).toString())
        }
    }

    private fun hexToBytes(hex: String): ByteArray {
        return ByteArray(hex.length / 2) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }
}
