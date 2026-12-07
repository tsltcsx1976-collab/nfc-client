package com.example.nfcremoteclient

import android.app.PendingIntent
import android.content.Intent
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.MifareClassic
import android.os.Build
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
    private val serverUrl = "ws://100.119.185.42:8765"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            tvStatus = TextView(this).apply {
                textSize = 18f
                setPadding(40, 60, 40, 40)
            }
            setContentView(tvStatus)
            nfcAdapter = NfcAdapter.getDefaultAdapter(this)
            if (nfcAdapter == null) {
                tvStatus.text = "No NFC"
                return
            }
            connectWebSocket()
        } catch (e: Exception) {
            tvStatus = TextView(this).apply { text = "Error: " + e.message }
            setContentView(tvStatus)
        }
    }

    private fun connectWebSocket() {
        runOnUiThread { tvStatus.text = "Connecting: $serverUrl" }
        val client = OkHttpClient()
        val request = Request.Builder().url(serverUrl).build()
        webSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                ws.send(JSONObject().put("type", "REGISTER_CLIENT").toString())
            }

            override fun onMessage(ws: WebSocket, text: String) {
                try {
                    val json = JSONObject(text)
                    when (json.optString("type")) {
                        "SESSION_CREATED" -> {
                            val c = json.optString("code")
                            runOnUiThread {
                                tvStatus.text = "Connected!\n\nCode: $c\n\nPut IC Card on back..."
                            }
                        }
                        "MASTER_CONNECTED" -> {
                            runOnUiThread { tvStatus.append("\n[*] Master Joined!") }
                        }
                        "CMD_DUMP_ALL" -> {
                            val keys = parseKeysArray(json.optJSONArray("keys"))
                            handleDumpAll(ws, keys)
                        }
                        "CMD_READ_SECTOR" -> {
                            handleReadSector(ws, json.getInt("sector"), json.getString("key"))
                        }
                        "CMD_WRITE_BLOCK" -> {
                            handleWriteBlock(
                                ws,
                                json.getInt("block"),
                                json.getString("key"),
                                json.getString("data")
                            )
                        }
                    }
                } catch (e: Exception) {
                    ws.send(JSONObject().put("type", "ERROR").put("msg", e.message ?: "Parse error").toString())
                }
            }

            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                runOnUiThread { tvStatus.text = "Failed: " + t.message }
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
            runOnUiThread { tvStatus.append("\n[+] Card UID: $uidHex") }
            webSocket?.send(JSONObject().put("type", "TAG_DETECTED").put("uid", uidHex).toString())
        }
    }

    private fun handleDumpAll(ws: WebSocket, keys: List<String>) {
        val tag = currentTag
        if (tag == null) {
            ws.send(JSONObject().put("type", "ERROR").put("msg", "No tag present").toString())
            return
        }
        val mfc = MifareClassic.get(tag)
        if (mfc == null) {
            ws.send(JSONObject().put("type", "ERROR").put("msg", "Tag is not MifareClassic").toString())
            return
        }
        val uidHex = tag.id?.joinToString("") { "%02X".format(it) } ?: "UNKNOWN"
        try {
            if (!mfc.isConnected) mfc.connect()
            val sectorsTotal = mfc.sectorCount
            val sectorsArr = JSONArray()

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
        } catch (e: Exception) {
            ws.send(JSONObject().put("type", "ERROR").put("msg", e.message ?: "Dump failed").toString())
        }
    }

    private fun handleReadSector(ws: WebSocket, sector: Int, keyHex: String) {
        val mfc = MifareClassic.get(currentTag ?: return) ?: return
        try {
            if (!mfc.isConnected) mfc.connect()
            val keyBytes = hexToBytes(keyHex)
            val auth = mfc.authenticateSectorWithKeyA(sector, keyBytes) ||
                mfc.authenticateSectorWithKeyB(sector, keyBytes)
            val resp = JSONObject().put("type", "READ_RESULT").put("sector", sector)
            if (auth) {
                val arr = JSONArray()
                val start = mfc.sectorToBlock(sector)
                for (i in 0 until mfc.getBlockCountInSector(sector)) {
                    arr.put(mfc.readBlock(start + i).joinToString("") { "%02X".format(it) })
                }
                resp.put("status", "OK").put("blocks", arr)
            } else {
                resp.put("status", "AUTH_FAILED")
            }
            ws.send(resp.toString())
        } catch (e: Exception) {
            ws.send(JSONObject().put("type", "ERROR").put("msg", e.message).toString())
        }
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
