package app.orchard.tv.study

import android.content.Context
import android.net.Uri
import app.orchard.tv.R
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.zip.ZipInputStream

/**
 * Custom card packs for Card Legend (fork addition). A parent uploads a ZIP from the settings page;
 * it is validated, unpacked into filesDir/card_packs/<id>/ and handed to the game page as a JSON
 * manifest (file:// image URLs). Built-in series are never touched; a pack with the same id replaces
 * the previous upload. See docs/card-pack-guide.md for the pack format.
 */
object CardPacks {
    private const val DIR = "card_packs"
    private const val MAX_ZIP_BYTES = 40 * 1024 * 1024
    private const val MAX_ENTRY_BYTES = 6 * 1024 * 1024
    private const val MAX_ENTRIES = 80
    private val BUILTIN_IDS = setOf("xianxia", "magic", "mecha", "cyber", "martial", "idol")
    private val ID_RE = Regex("^[a-z0-9_]{3,24}$")
    private val IMG_EXT = listOf(".jpg", ".jpeg", ".png", ".webp")

    class Pack(val id: String, val name: String, val nameEn: String, val dir: File, val json: JSONObject)

    private fun root(context: Context): File = File(context.filesDir, DIR).apply { mkdirs() }

    private fun parsePack(dir: File): Pack? {
        val jf = File(dir, "pack.json")
        if (!jf.isFile) return null
        return runCatching {
            val o = JSONObject(jf.readText(Charsets.UTF_8))
            val id = o.getString("id")
            val name = o.optString("name", id)
            val nameEn = o.optString("nameEn", id.uppercase())
            if (!ID_RE.matches(id)) return null
            Pack(id, name, nameEn, dir, o)
        }.getOrNull()
    }

    /** All installed custom packs, newest id sorted for stable ordering. */
    fun list(context: Context): List<Pack> =
        (root(context).listFiles() ?: emptyArray())
            .filter { it.isDirectory && !it.name.startsWith(".") }
            .mapNotNull { parsePack(it) }
            .sortedBy { it.id }

    /** JSON array passed to the page: [{id, zh, en, cards:[{zh,en,rarity,img}]}]. */
    fun manifest(context: Context): JSONArray {
        val arr = JSONArray()
        for (p in list(context)) {
            runCatching {
                val cards = p.json.getJSONArray("cards")
                val po = JSONObject()
                po.put("id", p.id)
                po.put("zh", p.name)
                po.put("en", p.nameEn)
                val ca = JSONArray()
                for (i in 0 until cards.length()) {
                    val c = cards.getJSONObject(i)
                    val img = c.getString("image")
                    val co = JSONObject()
                    co.put("zh", c.getString("name"))
                    co.put("en", c.optString("nameEn", c.getString("name")))
                    co.put("rarity", c.getString("rarity"))
                    co.put("img", "file://" + File(p.dir, img).absolutePath)
                    ca.put(co)
                }
                po.put("cards", ca)
                arr.put(po)
            }
        }
        return arr
    }

    @Synchronized
    fun delete(context: Context, id: String): Boolean {
        if (!ID_RE.matches(id)) return false
        return runCatching { File(root(context), id).deleteRecursively() }.getOrDefault(false)
    }

    /**
     * Installs a ZIP picked by a parent. Returns a message shown under the settings row.
     * All-or-nothing: the pack is validated and unpacked into a temp dir before it replaces
     * any existing pack with the same id.
     */
    @Synchronized
    fun install(context: Context, uri: Uri): String {
        val res = context.resources
        val entries = LinkedHashMap<String, ByteArray>()
        var total = 0L
        try {
            val ins = context.contentResolver.openInputStream(uri) ?: return res.getString(R.string.card_pack_err_file)
            ins.use { stream ->
                val zin = ZipInputStream(stream)
                var count = 0
                while (true) {
                    val e = zin.nextEntry ?: break
                    count++
                    if (count > MAX_ENTRIES) return res.getString(R.string.card_pack_err_zip)
                    val rawName = e.name.replace('\\', '/')
                    if (e.isDirectory) continue
                    if (rawName.startsWith("/") || rawName.contains("..")) return res.getString(R.string.card_pack_err_zip)
                    // Only plain ASCII-safe relative paths, no hidden __MACOSX junk.
                    if (rawName.contains("__MACOSX") || rawName.substringAfterLast('/').startsWith(".")) continue
                    val buf = java.io.ByteArrayOutputStream()
                    val tmp = ByteArray(16 * 1024)
                    while (true) {
                        val n = zin.read(tmp)
                        if (n <= 0) break
                        buf.write(tmp, 0, n)
                        total += n
                        if (total > MAX_ZIP_BYTES || buf.size() > MAX_ENTRY_BYTES) return res.getString(R.string.card_pack_err_size)
                    }
                    entries[rawName] = buf.toByteArray()
                }
            }
        } catch (t: Throwable) {
            return res.getString(R.string.card_pack_err_zip)
        }

        // Locate pack.json at the zip root or inside one top-level folder.
        var prefix = ""
        var manifestName = entries.keys.firstOrNull { it == "pack.json" }
        if (manifestName == null) {
            val nested = entries.keys.filter { Regex("^[^/]+/pack\\.json$").matches(it) }
            if (nested.size == 1) {
                manifestName = nested[0]
                prefix = manifestName.substringBeforeLast('/') + "/"
            }
        }
        if (manifestName == null) return res.getString(R.string.card_pack_err_json)

        val obj = try {
            JSONObject(String(entries[manifestName]!!, Charsets.UTF_8))
        } catch (t: Throwable) {
            return res.getString(R.string.card_pack_err_json)
        }
        val id = obj.optString("id", "")
        if (!ID_RE.matches(id) || id in BUILTIN_IDS) return res.getString(R.string.card_pack_err_id)
        if (obj.optString("format", "aerial-card-pack") != "aerial-card-pack") return res.getString(R.string.card_pack_err_json)
        val name = obj.optString("name", "").trim()
        if (name.isEmpty() || name.length > 12) return res.getString(R.string.card_pack_err_name)
        val nameEn = obj.optString("nameEn", "").trim().ifEmpty { id.uppercase().replace('_', ' ') }.take(20)
        val cards = obj.optJSONArray("cards") ?: return res.getString(R.string.card_pack_err_count)
        if (cards.length() != 10) return res.getString(R.string.card_pack_err_count)

        var ssr = 0; var sr = 0; var r = 0
        val cleanedCards = JSONArray()
        val needed = ArrayList<String>()
        for (i in 0 until cards.length()) {
            val c = cards.optJSONObject(i) ?: return res.getString(R.string.card_pack_err_json)
            val cn = c.optString("name", "").trim()
            if (cn.isEmpty() || cn.length > 10) return res.getString(R.string.card_pack_err_name)
            val en = c.optString("nameEn", "").trim().ifEmpty { cn }.take(28)
            val rar = c.optString("rarity", "").trim().uppercase()
            when (rar) { "SSR" -> ssr++; "SR" -> sr++; "R" -> r++; else -> return res.getString(R.string.card_pack_err_rarity) }
            val img = c.optString("image", "").replace('\\', '/').trim()
            if (img.isEmpty() || img.startsWith("/") || img.contains("..")) return res.getString(R.string.card_pack_err_image)
            val low = img.lowercase()
            if (IMG_EXT.none { low.endsWith(it) }) return res.getString(R.string.card_pack_err_image)
            if (entries[prefix + img] == null) return res.getString(R.string.card_pack_err_image)
            needed.add(img)
            val cc = JSONObject()
            cc.put("id", c.optString("id", id + "_" + (i + 1)))
            cc.put("name", cn)
            cc.put("nameEn", en)
            cc.put("rarity", rar)
            cc.put("image", img)
            cleanedCards.put(cc)
        }
        if (ssr != 1 || sr != 3 || r != 6) return res.getString(R.string.card_pack_err_rarity)

        val root = root(context)
        // limit: at most 8 custom packs
        val existing = list(context).filter { it.id != id }
        if (existing.size >= 8) return res.getString(R.string.card_pack_err_limit)

        val tmpDir = File(root, ".tmp_$id")
        tmpDir.deleteRecursively()
        if (!tmpDir.mkdirs()) return res.getString(R.string.card_pack_err_file)
        try {
            for (img in needed) {
                val dst = File(tmpDir, img)
                dst.parentFile?.mkdirs()
                dst.writeBytes(entries[prefix + img]!!)
            }
            val clean = JSONObject()
            clean.put("format", "aerial-card-pack")
            clean.put("version", 1)
            clean.put("id", id)
            clean.put("name", name)
            clean.put("nameEn", nameEn)
            clean.put("cards", cleanedCards)
            File(tmpDir, "pack.json").writeText(clean.toString(), Charsets.UTF_8)
            val target = File(root, id)
            val old = File(root, ".old_$id")
            old.deleteRecursively()
            if (target.exists() && !target.renameTo(old)) { tmpDir.deleteRecursively(); return res.getString(R.string.card_pack_err_file) }
            if (!tmpDir.renameTo(target)) {
                old.renameTo(target); tmpDir.deleteRecursively()
                return res.getString(R.string.card_pack_err_file)
            }
            old.deleteRecursively()
        } catch (t: Throwable) {
            tmpDir.deleteRecursively()
            return res.getString(R.string.card_pack_err_file)
        }
        return res.getString(R.string.card_pack_ok, name)
    }
}
