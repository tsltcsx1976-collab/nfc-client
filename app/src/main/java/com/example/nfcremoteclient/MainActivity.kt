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
tvStatus = TextView(this).apply { textSize = 18f; setPadding(40, 60, 40, 40) }
setContentView(tvStatus)
nfcAdapter = NfcAdapter.getDefaultAdapter(this)
if (nfcAdapter == null) { tvStatus.text = "No NFC"; return }
connectWebSocket()
} catch (e: Exception) { tvStatus = TextView(this).apply { text = "Error: " + e.message }; setContentView(tvStatus) }
}
private fun connectWebSocket() {
tvStatus.text = "Connecting: " + serverUrl
val client = OkHttpClient()
val request = Request.Builder().url(serverUrl).build()
webSocket = client.newWebSocket(request, object : WebSocketListener() {
override fun onOpen(ws: WebSocket, response: Response) { ws.send(JSONObject().put("type", "REGISTER_CLIENT").toString()) }
override fun onMessage(ws: WebSocket, text: String) {
val json = JSONObject(text)
val t = json.optString("type")
if (t == "SESSION_CREATED") {
val c = json.optString("code")
runOnUiThread { tvStatus.text = "Connected!\n\nCode: " + c + "\n\nPut IC Card on back..." }
} else if (t == "MASTER_CONNECTED") {
runOnUiThread { tvStatus.append("\n[*] Master Joined!") }
} else if (t == "CMD_READ_SECTOR") {
handleReadSector(ws, json.getInt("sector"), json.getString("key"))
} else if (t == "CMD_WRITE_BLOCK") {
handleWriteBlock(ws, json.getInt("block"), json.getString("key"), json.getString("data"))
}
}
override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) { runOnUiThread { tvStatus.text = "Failed: " + t.message } }
})
}
override fun onResume() {
super.onResume()
val intent = Intent(this, javaClass).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
val pendingIntent = PendingIntent.getActivity(this, 0, intent, flags)
nfcAdapter?.enableForegroundDispatch(this, pendingIntent, null, null)
}
override fun onPause() { super.onPause(); nfcAdapter?.disableForegroundDispatch(this) }
override fun onNewIntent(intent: Intent) {
super.onNewIntent(intent)
if (NfcAdapter.ACTION_TAG_DISCOVERED == intent.action || NfcAdapter.ACTION_TECH_DISCOVERED == intent.action) {
currentTag = intent.getParcelableExtra(NfcAdapter.EXTRA_TAG)
val uidHex = currentTag?.id?.joinToString("") { "%02X".format(it) } ?: "UNKNOWN"
tvStatus.append("\n[+] Card UID: " + uidHex)
webSocket?.send(JSONObject().put("type", "TAG_DETECTED").put("uid", uidHex).toString())
}
}
private fun handleReadSector(ws: WebSocket, sector: Int, keyHex: String) {
val mfc = MifareClassic.get(currentTag ?: return) ?: return
try {
if (!mfc.isConnected) mfc.connect()
val keyBytes = hexToBytes(keyHex)
val auth = mfc.authenticateSectorWithKeyA(sector, keyBytes) || mfc.authenticateSectorWithKeyB(sector, keyBytes)
val resp = JSONObject().put("type", "READ_RESULT").put("sector", sector)
if (auth) {
val arr = JSONArray()
val start = mfc.sectorToBlock(sector)
for (i in 0 until mfc.getBlockCountInSector(sector)) arr.put(mfc.readBlock(start + i).joinToString("") { "%02X".format(it) })
resp.put("status", "OK").put("blocks", arr)
} else resp.put("status", "AUTH_FAILED")
ws.send(resp.toString())
} catch (e: Exception) { ws.send(JSONObject().put("type", "ERROR").put("msg", e.message).toString()) }
}
private fun handleWriteBlock(ws: WebSocket, block: Int, keyHex: String, dataHex: String) {
val mfc = MifareClassic.get(currentTag ?: return) ?: return
try {
if (!mfc.isConnected) mfc.connect()
val sector = mfc.blockToSector(block)
val keyBytes = hexToBytes(keyHex)
val auth = mfc.authenticateSectorWithKeyA(sector, keyBytes) || mfc.authenticateSectorWithKeyB(sector, keyBytes)
if (auth) {
mfc.writeBlock(block, hexToBytes(dataHex))
ws.send(JSONObject().put("type", "WRITE_RESULT").put("block", block).put("status", "OK").toString())
} else ws.send(JSONObject().put("type", "WRITE_RESULT").put("block", block).put("status", "AUTH_FAILED").toString())
} catch (e: Exception) { ws.send(JSONObject().put("type", "ERROR").put("msg", e.message).toString()) }
}
private fun hexToBytes(hex: String) = ByteArray(hex.length / 2) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
}