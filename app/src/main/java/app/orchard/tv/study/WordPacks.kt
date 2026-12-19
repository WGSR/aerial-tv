package app.orchard.tv.study

import android.content.Context
import android.net.Uri
import app.orchard.tv.R
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipInputStream

/**
 * Word banks for Memory Flip (fork addition). One built-in pack ships in assets/study/memory
 * (words + English word/sentence clips); parents may upload custom ZIP word packs from the study
 * settings. Custom packs are validated, unpacked into filesDir/memory_packs/<id>/ and handed to the
 * game as file:// URLs for pictures and file: media paths for the bundled audio.
 */
object WordPacks {
    private const val DIR = "memory_packs"
    private const val ASSET_ROOT = "study/memory"
    private const val MAX_ZIP_BYTES = 40 * 1024 * 1024
    private const val MAX_ENTRY_BYTES = 6 * 1024 * 1024
    private const val MAX_ENTRIES = 220
    private val ID_RE = Regex("^[a-z0-9_]{3,24}$")
    private val IMG_EXT = listOf(".png", ".jpg", ".jpeg", ".webp", ".gif")
    private val AUDIO_EXT = listOf(".ogg", ".mp3", ".wav", ".m4a")

    class Pack(val id: String, val name: String, val dir: File, val json: JSONObject, val custom: Boolean)

    /** One card word, already resolved to media paths the WebView can load. */
    class Word(
        val id: String,
        val emoji: String,
        val img: String,
        val word: String,
        val zh: String,
        val sentence: String,
        val sentenceZh: String,
        /** "asset:<relative>" or "file:<absolute>" (empty when the entry has no clip). */
        val wordAudio: String,
        val sentenceAudio: String,
    )

    private fun root(context: Context): File = File(context.filesDir, DIR).apply { mkdirs() }

    private fun parsePack(dir: File): Pack? {
        val jf = File(dir, "wordpack.json")
        if (!jf.isFile) return null
        return runCatching {
            val o = JSONObject(jf.readText(Charsets.UTF_8))
            val id = o.getString("id")
            val name = o.optString("name", id)
            if (!ID_RE.matches(id)) return null
            Pack(id, name, dir, o, true)
        }.getOrNull()
    }

    /** Installed custom packs, newest install order independent (sorted by id). */
    fun list(context: Context): List<Pack> =
        (root(context).listFiles() ?: emptyArray())
            .filter { it.isDirectory && !it.name.startsWith(".") }
            .mapNotNull { parsePack(it) }
            .sortedBy { it.id }

    private fun readBuiltin(context: Context): Pack? = runCatching {
        val text = context.assets.open("$ASSET_ROOT/wordpack.json").bufferedReader().use { it.readText() }
        val o = JSONObject(text)
        Pack("builtin", o.optString("name", "内置词库"), File(""), o, false)
    }.getOrNull()

    private fun wordFrom(context: Context, pack: Pack, o: JSONObject, index: Int): Word? {
        val word = o.optString("word", "").trim()
        val zh = o.optString("zh", "").trim()
        if (word.isEmpty() || zh.isEmpty()) return null
        val id = o.optString("id", pack.id + "_" + (index + 1)).ifEmpty { pack.id + "_" + (index + 1) }
        val emoji = o.optString("emoji", "").trim()
        val imgRaw = o.optString("image", "").trim().replace('\\', '/')
        val img = if (imgRaw.isEmpty()) "" else if (pack.custom) {
            val f = File(pack.dir, imgRaw)
            if (f.isFile) "file://" + f.absolutePath else ""
        } else ""
        fun audio(name: String): String {
            val raw = o.optString(name, "").trim().replace('\\', '/')
            if (raw.isEmpty()) return ""
            return if (pack.custom) {
                val f = File(pack.dir, raw)
                if (f.isFile) "file:" + f.absolutePath else ""
            } else "asset:$ASSET_ROOT/$raw"
        }
        val sentence = o.optString("sentence", "").trim()
        val sentenceZh = o.optString("sentenceZh", "").trim()
        return Word(
            id = id,
            emoji = emoji.ifEmpty { "🔤" },
            img = img,
            word = word,
            zh = zh,
            sentence = sentence.ifEmpty { "This word is $word." },
            sentenceZh = sentenceZh.ifEmpty { "这个词是$zh。" },
            wordAudio = audio("wordAudio"),
            sentenceAudio = audio("sentenceAudio"),
        )
    }

    /** Built-in words plus every installed custom pack, each word tagged with its pack. */
    fun allWords(context: Context): List<Pair<Word, String>> {
        val out = ArrayList<Pair<Word, String>>()
        readBuiltin(context)?.let { pack ->
            val arr = pack.json.optJSONArray("words") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                wordFrom(context, pack, o, i)?.let { out.add(it to pack.id) }
            }
        }
        for (pack in list(context)) {
            val arr = pack.json.optJSONArray("words") ?: continue
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                wordFrom(context, pack, o, i)?.let { out.add(it to pack.id) }
            }
        }
        return out
    }

    /** Packs for the settings page: [id, name, custom, count]. */
    fun manifest(context: Context): JSONArray {
        val arr = JSONArray()
        readBuiltin(context)?.let { p ->
            val o = JSONObject()
            o.put("id", p.id); o.put("name", p.name); o.put("custom", false)
            o.put("count", p.json.optJSONArray("words")?.length() ?: 0)
            arr.put(o)
        }
        for (p in list(context)) {
            val o = JSONObject()
            o.put("id", p.id); o.put("name", p.name); o.put("custom", true)
            o.put("count", p.json.optJSONArray("words")?.length() ?: 0)
            arr.put(o)
        }
        return arr
    }

    @Synchronized
    fun delete(context: Context, id: String): Boolean {
        if (!ID_RE.matches(id)) return false
        return runCatching { File(root(context), id).deleteRecursively() }.getOrDefault(false)
    }

    /**
     * Installs a ZIP word pack picked by a parent. All-or-nothing: validate every word and every
     * referenced file first, unpack into a temp dir, then replace any pack with the same id.
     */
    @Synchronized
    fun install(context: Context, uri: Uri): String {
        val res = context.resources
        val entries = LinkedHashMap<String, ByteArray>()
        var total = 0L
        try {
            val ins = context.contentResolver.openInputStream(uri) ?: return res.getString(R.string.memory_pack_err_file)
            ins.use { stream ->
                val zin = ZipInputStream(stream)
                var count = 0
                while (true) {
                    val e = zin.nextEntry ?: break
                    count++
                    if (count > MAX_ENTRIES) return res.getString(R.string.memory_pack_err_zip)
                    val rawName = e.name.replace('\\', '/')
                    if (e.isDirectory) continue
                    if (rawName.startsWith("/") || rawName.contains("..")) return res.getString(R.string.memory_pack_err_zip)
                    if (rawName.contains("__MACOSX") || rawName.substringAfterLast('/').startsWith(".")) continue
                    val buf = ByteArrayOutputStream()
                    val tmp = ByteArray(16 * 1024)
                    while (true) {
                        val n = zin.read(tmp)
                        if (n <= 0) break
                        buf.write(tmp, 0, n)
                        total += n
                        if (total > MAX_ZIP_BYTES || buf.size() > MAX_ENTRY_BYTES) return res.getString(R.string.memory_pack_err_size)
                    }
                    entries[rawName] = buf.toByteArray()
                }
            }
        } catch (t: Throwable) {
            return res.getString(R.string.memory_pack_err_zip)
        }

        var prefix = ""
        var manifestName = entries.keys.firstOrNull { it == "wordpack.json" }
        if (manifestName == null) {
            val nested = entries.keys.filter { Regex("^[^/]+/wordpack\\.json$").matches(it) }
            if (nested.size == 1) {
                manifestName = nested[0]
                prefix = manifestName.substringBeforeLast('/') + "/"
            }
        }
        if (manifestName == null) return res.getString(R.string.memory_pack_err_json)

        val obj = try {
            JSONObject(String(entries[manifestName]!!, Charsets.UTF_8))
        } catch (t: Throwable) {
            return res.getString(R.string.memory_pack_err_json)
        }
        val id = obj.optString("id", "")
        if (!ID_RE.matches(id) || id == "builtin") return res.getString(R.string.memory_pack_err_id)
        if (obj.optString("format", "aerial-word-pack") != "aerial-word-pack") return res.getString(R.string.memory_pack_err_json)
        val name = obj.optString("name", "").trim()
        if (name.isEmpty() || name.length > 16) return res.getString(R.string.memory_pack_err_name)
        val words = obj.optJSONArray("words") ?: return res.getString(R.string.memory_pack_err_count)
        if (words.length() < 4 || words.length() > 80) return res.getString(R.string.memory_pack_err_count)

        val cleaned = JSONArray()
        val needed = ArrayList<String>()
        val seen = HashSet<String>()
        for (i in 0 until words.length()) {
            val w = words.optJSONObject(i) ?: return res.getString(R.string.memory_pack_err_json)
            val word = w.optString("word", "").trim()
            val zh = w.optString("zh", "").trim()
            if (word.isEmpty() || zh.isEmpty() || word.length > 16 || zh.length > 16) return res.getString(R.string.memory_pack_err_word)
            val wid = w.optString("id", "").trim().ifEmpty { "w" + (i + 1) }
            if (!Regex("^[a-zA-Z0-9_\\-]{1,24}$").matches(wid) || !seen.add(wid.lowercase())) return res.getString(R.string.memory_pack_err_word)
            val sentence = w.optString("sentence", "").trim().take(120)
            val sentenceZh = w.optString("sentenceZh", "").trim().take(80)
            val emoji = w.optString("emoji", "").trim().take(8)
            val img = w.optString("image", "").replace('\\', '/').trim()
            if (img.isNotEmpty()) {
                if (img.startsWith("/") || img.contains("..")) return res.getString(R.string.memory_pack_err_word)
                val low = img.lowercase()
                if (IMG_EXT.none { low.endsWith(it) }) return res.getString(R.string.memory_pack_err_word)
                if (entries[prefix + img] == null) return res.getString(R.string.memory_pack_err_word)
                needed.add(img)
            }
            val wa = w.optString("wordAudio", "").replace('\\', '/').trim()
            val sa = w.optString("sentenceAudio", "").replace('\\', '/').trim()
            for ((a, label) in listOf(wa to "wordAudio", sa to "sentenceAudio")) {
                if (a.isEmpty()) continue
                if (a.startsWith("/") || a.contains("..")) return res.getString(R.string.memory_pack_err_audio)
                val low = a.lowercase()
                if (AUDIO_EXT.none { low.endsWith(it) }) return res.getString(R.string.memory_pack_err_audio)
                if (entries[prefix + a] == null) return res.getString(R.string.memory_pack_err_audio)
                needed.add(a)
            }
            val c = JSONObject()
            c.put("id", wid)
            c.put("emoji", emoji.ifEmpty { "🔤" })
            c.put("image", img)
            c.put("word", word)
            c.put("zh", zh)
            c.put("sentence", sentence)
            c.put("sentenceZh", sentenceZh)
            c.put("wordAudio", wa)
            c.put("sentenceAudio", sa)
            cleaned.put(c)
        }

        val root = root(context)
        val existing = list(context).filter { it.id != id }
        if (existing.size >= 8) return res.getString(R.string.memory_pack_err_limit)

        val tmpDir = File(root, ".tmp_$id")
        tmpDir.deleteRecursively()
        if (!tmpDir.mkdirs()) return res.getString(R.string.memory_pack_err_file)
        try {
            for (rel in needed.distinct()) {
                val dst = File(tmpDir, rel)
                if (!dst.canonicalPath.startsWith(tmpDir.canonicalPath + File.separator)) {
                    tmpDir.deleteRecursively(); return res.getString(R.string.memory_pack_err_zip)
                }
                dst.parentFile?.mkdirs()
                dst.writeBytes(entries[prefix + rel]!!)
            }
            val clean = JSONObject()
            clean.put("format", "aerial-word-pack")
            clean.put("version", 1)
            clean.put("id", id)
            clean.put("name", name)
            clean.put("words", cleaned)
            File(tmpDir, "wordpack.json").writeText(clean.toString(), Charsets.UTF_8)
            val target = File(root, id)
            val old = File(root, ".old_$id")
            old.deleteRecursively()
            if (target.exists() && !target.renameTo(old)) { tmpDir.deleteRecursively(); return res.getString(R.string.memory_pack_err_file) }
            if (!tmpDir.renameTo(target)) {
                old.renameTo(target); tmpDir.deleteRecursively()
                return res.getString(R.string.memory_pack_err_file)
            }
            old.deleteRecursively()
        } catch (t: Throwable) {
            tmpDir.deleteRecursively()
            return res.getString(R.string.memory_pack_err_file)
        }
        return res.getString(R.string.memory_pack_ok, name)
    }
}