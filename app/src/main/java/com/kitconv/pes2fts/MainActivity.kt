package com.kitconv.pes2fts

import android.app.Activity
import android.app.AlertDialog
import android.content.ContentValues
import android.content.Intent
import android.graphics.*
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.text.InputType
import android.view.Gravity
import android.widget.*

class MainActivity : Activity() {
    private var pieces: List<KitConverter.Piece>? = null
    private var template: Bitmap? = null
    private var base512: Bitmap? = null
    private var autoShirt = Color.BLACK
    private var autoShorts = Color.WHITE
    private var shirtColor: Int? = null     // null = automatic
    private var shortsColor: Int? = null

    private lateinit var preview: ImageView
    private lateinit var save: Button
    private lateinit var status: TextView
    private lateinit var shirtBtn: Button
    private lateinit var shortsBtn: Button

    private val palette = linkedMapOf(
        "Blanco" to Color.WHITE, "Negro" to Color.BLACK, "Rojo" to Color.rgb(220, 0, 0),
        "Azul" to Color.rgb(0, 40, 200), "Celeste" to Color.rgb(100, 180, 240),
        "Amarillo" to Color.rgb(255, 220, 0), "Verde" to Color.rgb(0, 150, 60), "Naranja" to Color.rgb(255, 130, 0)
    )

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 48, 32, 32); gravity = Gravity.CENTER_HORIZONTAL }
        val pick = Button(this).apply {
            text = "Elegir kit PES 2021 (PNG)"
            setOnClickListener { startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*"), 1) }
        }
        shirtBtn = Button(this).apply { setOnClickListener { pickColor(true) } }
        shortsBtn = Button(this).apply { setOnClickListener { pickColor(false) } }
        save = Button(this).apply { text = "Guardar 512, 1024 y 2048 px"; isEnabled = false; setOnClickListener { saveAll() } }
        status = TextView(this).apply { text = "Elegí un kit de PES 2021 para convertir." }
        preview = ImageView(this).apply {
            // checkerboard so the transparent background is visible
            val cb = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888).apply {
                setPixel(0, 0, 0xFFFFFFFF.toInt()); setPixel(1, 1, 0xFFFFFFFF.toInt())
                setPixel(1, 0, 0xFFCCCCCC.toInt()); setPixel(0, 1, 0xFFCCCCCC.toInt())
            }
            background = BitmapDrawable(resources, Bitmap.createScaledBitmap(cb, 32, 32, false)).apply { setTileModeXY(Shader.TileMode.REPEAT, Shader.TileMode.REPEAT) }
            adjustViewBounds = true
        }
        root.addView(pick); root.addView(shirtBtn); root.addView(shortsBtn); root.addView(save); root.addView(status)
        root.addView(preview, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        refreshButtons()
    }

    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        val uri: Uri = data?.data ?: return
        if (req != 1 || res != RESULT_OK) return
        status.text = "Convirtiendo…"
        save.isEnabled = false
        Thread {
            try {
                val raw = contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it) }
                    ?: throw IllegalStateException("No se pudo leer la imagen")
                val tpl = assets.open("fts_template.png").use { BitmapFactory.decodeStream(it) }
                val pes = KitConverter.loadPes(raw)
                val auto = KitConverter.autoNumberColors(pes)
                val pcs = KitConverter.buildPieces(pes)
                val base = KitConverter.compose(pcs, tpl, 512)
                runOnUiThread {
                    pieces = pcs; template = tpl; base512 = base
                    autoShirt = auto.first; autoShorts = auto.second
                    refreshButtons(); updatePreview()
                    save.isEnabled = true
                    status.text = "Listo. Se guardan 3 imágenes: 512, 1024 y 2048 px."
                }
            } catch (e: Throwable) { runOnUiThread { status.text = "Error: ${e.message}" } }
        }.start()
    }

    private fun shirt() = shirtColor ?: autoShirt
    private fun shorts() = shortsColor ?: autoShorts

    private fun updatePreview() {
        val b = base512 ?: return
        preview.setImageBitmap(KitConverter.withNumbers(b, shirt(), shorts()))
    }

    private fun hex(c: Int) = String.format("#%06X", c and 0xFFFFFF)

    private fun styleButton(btn: Button, label: String, c: Int, auto: Boolean) {
        btn.text = label + ": " + hex(c) + if (auto) " (auto)" else ""
        btn.setBackgroundColor(c or 0xFF000000.toInt())
        val luma = 0.2126 * Color.red(c) + 0.7152 * Color.green(c) + 0.0722 * Color.blue(c)
        btn.setTextColor(if (luma > 128) Color.BLACK else Color.WHITE)
    }

    private fun refreshButtons() {
        styleButton(shirtBtn, "Número camiseta (9)", shirt(), shirtColor == null)
        styleButton(shortsBtn, "Número pantalón (10)", shorts(), shortsColor == null)
    }

    private fun setColor(forShirt: Boolean, c: Int?) {
        if (forShirt) shirtColor = c else shortsColor = c
        refreshButtons(); updatePreview()
    }

    private fun pickColor(forShirt: Boolean) {
        val names = arrayOf("Automático") + palette.keys + arrayOf("Otro (hex)…")
        AlertDialog.Builder(this)
            .setTitle(if (forShirt) "Número de la camiseta (9)" else "Número del pantalón (10)")
            .setItems(names) { _, which ->
                when {
                    which == 0 -> setColor(forShirt, null)
                    which == names.size - 1 -> askHex(forShirt)
                    else -> setColor(forShirt, palette.values.elementAt(which - 1))
                }
            }.show()
    }

    private fun askHex(forShirt: Boolean) {
        val input = EditText(this).apply { hint = "RRGGBB (ej: 1E3A8A)"; inputType = InputType.TYPE_CLASS_TEXT }
        AlertDialog.Builder(this).setTitle("Color hexadecimal").setView(input)
            .setPositiveButton("OK") { _, _ ->
                try {
                    setColor(forShirt, Color.parseColor("#" + input.text.toString().trim().removePrefix("#")))
                } catch (e: IllegalArgumentException) { status.text = "Color inválido" }
            }
            .setNegativeButton("Cancelar", null).show()
    }

    /** Builds and saves the three images (512, 1024, 2048) one after another, so only one is in memory at a time. */
    private fun saveAll() {
        val pcs = pieces ?: return
        val tpl = template ?: return
        val shirtC = shirt(); val shortsC = shorts()
        save.isEnabled = false
        Thread {
            try {
                val stamp = System.currentTimeMillis()
                for (s in KitConverter.SIZES) {
                    runOnUiThread { status.text = "Generando ${s}x$s…" }
                    val base = KitConverter.compose(pcs, tpl, s)
                    val out = KitConverter.withNumbers(base, shirtC, shortsC)
                    base.recycle()
                    writePng(out, "fts15_kit_${stamp}_$s.png")
                    out.recycle()
                }
                runOnUiThread { status.text = "Guardadas 3 imágenes (512, 1024 y 2048) en Pictures/FTS15Kits"; save.isEnabled = true }
            } catch (e: Throwable) { runOnUiThread { status.text = "Error: ${e.message}"; save.isEnabled = true } }
        }.start()
    }

    private fun writePng(bmp: Bitmap, name: String) {
        val v = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/FTS15Kits")
        }
        val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v)
            ?: throw IllegalStateException("No se pudo guardar $name")
        contentResolver.openOutputStream(uri)!!.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
