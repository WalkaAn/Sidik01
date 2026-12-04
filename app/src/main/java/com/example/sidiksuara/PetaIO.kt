package com.example.sidiksuara

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Peta = pola tangkapan + pita-pitanya, disimpan sebagai berkas JSON di folder "Peta" milik aplikasi. */
class PetaData(
    val name: String,
    val fs: Float,
    val pattern: FloatArray,
    val bands: List<Band>,
    val tol: Float,
    val smoothOct: Float,
    val loHz: Float,
    val hiHz: Float,
    val dbCenter: Float,
    val dbSpan: Float
)

object PetaIO {
    fun dir(ctx: Context): File {
        val base = ctx.getExternalFilesDir(null) ?: ctx.filesDir
        return File(base, "Peta").also { it.mkdirs() }
    }

    private fun safe(n: String) = n.trim().replace(Regex("[^A-Za-z0-9 _.\\-]"), "_").ifEmpty { "peta" }

    fun list(ctx: Context): List<File> =
        (dir(ctx).listFiles { f -> f.name.endsWith(".peta.json") } ?: emptyArray()).sortedBy { it.name.lowercase() }

    fun save(ctx: Context, p: PetaData): File {
        val o = JSONObject()
        o.put("v", 1)
        o.put("name", p.name)
        o.put("fs", p.fs.toDouble())
        o.put("tol", p.tol.toDouble())
        o.put("smooth", p.smoothOct.toDouble())
        o.put("win", JSONArray(listOf(p.loHz.toDouble(), p.hiHz.toDouble(), p.dbCenter.toDouble(), p.dbSpan.toDouble())))
        val pat = JSONArray()
        for (v in p.pattern) pat.put(Math.round(v * 100f) / 100.0)
        o.put("pattern", pat)
        val bs = JSONArray()
        for (b in p.bands) {
            val x = JSONObject()
            x.put("f", b.f.toDouble()); x.put("q", b.q.toDouble()); x.put("g", b.g.toDouble())
            x.put("f0", b.f0.toDouble()); x.put("q0", b.q0.toDouble()); x.put("g0", b.g0.toDouble())
            bs.put(x)
        }
        o.put("bands", bs)
        val f = File(dir(ctx), safe(p.name) + ".peta.json")
        f.writeText(o.toString())
        return f
    }

    fun load(f: File): PetaData {
        val o = JSONObject(f.readText())
        val pa = o.getJSONArray("pattern")
        require(pa.length() == Grid.N) { "Ukuran pola tidak cocok" }
        val pat = FloatArray(Grid.N) { pa.getDouble(it).toFloat() }
        val bs = o.getJSONArray("bands")
        val bands = ArrayList<Band>()
        for (i in 0 until bs.length()) {
            val x = bs.getJSONObject(i)
            bands.add(
                Band(
                    x.getDouble("f").toFloat(), x.getDouble("q").toFloat(), x.getDouble("g").toFloat(),
                    x.getDouble("f0").toFloat(), x.getDouble("q0").toFloat(), x.getDouble("g0").toFloat()
                )
            )
        }
        val w = o.optJSONArray("win")
        return PetaData(
            o.optString("name", f.name.removeSuffix(".peta.json")),
            o.optDouble("fs", 48000.0).toFloat(), pat, bands,
            o.optDouble("tol", 2.0).toFloat(), o.optDouble("smooth", 1.0 / 3.0).toFloat(),
            w?.optDouble(0, 300.0)?.toFloat() ?: 300f, w?.optDouble(1, 3500.0)?.toFloat() ?: 3500f,
            w?.optDouble(2, 0.0)?.toFloat() ?: 0f, w?.optDouble(3, 24.0)?.toFloat() ?: 24f
        )
    }
}
