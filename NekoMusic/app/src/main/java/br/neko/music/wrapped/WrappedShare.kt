package br.neko.music.wrapped

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import br.neko.music.R
import br.neko.music.media.CoverLoader
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Cores (ARGB) do tema ativo, passadas pela UI para a imagem seguir a identidade visual escolhida. */
class ShareColors(val bgTop: Int, val bgMid: Int, val bgBottom: Int, val accent: Int, val text: Int, val muted: Int, val panel: Int)

/** Gera a imagem 1080x1920 (formato de stories/redes sociais) da retrospectiva e abre o compartilhamento do Android. */
object WrappedShare {
    private const val W = 1080
    private const val H = 1920

    suspend fun render(ctx: Context, s: WrappedStats, c: ShareColors): Bitmap = withContext(Dispatchers.Default) {
        val cover = s.topSongs.firstOrNull()?.let { CoverLoader.load(ctx, it.toSong(), 512) }
        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        p.shader = LinearGradient(0f, 0f, 0f, H.toFloat(), intArrayOf(c.bgTop, c.bgMid, c.bgBottom), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        cv.drawRect(0f, 0f, W.toFloat(), H.toFloat(), p)
        p.shader = RadialGradient(W * 0.85f, H * 0.28f, 700f, (c.accent and 0x00FFFFFF) or 0x55000000, 0x00000000, Shader.TileMode.CLAMP)
        cv.drawRect(0f, 0f, W.toFloat(), H.toFloat(), p)
        p.shader = null

        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG)
        fun text(t: String, x: Float, y: Float, size: Float, color: Int, bold: Boolean = true, mono: Boolean = false) {
            tp.textSize = size; tp.color = color
            tp.typeface = Typeface.create(if (mono) Typeface.MONOSPACE else Typeface.DEFAULT, if (bold) Typeface.BOLD else Typeface.NORMAL)
            cv.drawText(t, x, y, tp)
        }
        fun fit(t: String, maxW: Float, size: Float, bold: Boolean = true): String {
            tp.textSize = size; tp.typeface = Typeface.create(Typeface.DEFAULT, if (bold) Typeface.BOLD else Typeface.NORMAL)
            return if (tp.measureText(t) <= maxW) t else tp.breakText(t, true, maxW - tp.measureText("…"), null).let { t.take(it) + "…" }
        }

        // topo: logo + nome
        BitmapFactory.decodeResource(ctx.resources, R.drawable.neko_logo)?.let { logo ->
            cv.drawBitmap(logo, null, RectF(64f, 64f, 184f, 184f), p)
        }
        text("NEKO MUSIC", 208f, 142f, 52f, c.text, mono = true)

        text("Minha retrospectiva", 64f, 330f, 60f, c.muted)
        text("${s.year}", 64f, 500f, 190f, c.accent)

        // mascote
        BitmapFactory.decodeResource(ctx.resources, R.drawable.neko_dance_3)?.let { neko ->
            val h = 640f; val w = h * neko.width / neko.height
            cv.drawBitmap(neko, null, RectF(W - w - 20f, 150f, W - 20f, 150f + h), p)
        }

        // painel de números
        val panel = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = c.panel }
        cv.drawRoundRect(RectF(48f, 860f, W - 48f, 1640f), 48f, 48f, panel)
        var y = 960f
        text("MÚSICA MAIS OUVIDA", 96f, y, 34f, c.muted, mono = true)
        val top = s.topSongs.firstOrNull()
        val hasCover = top != null
        if (hasCover) {
            val box = RectF(96f, y + 28f, 96f + 220f, y + 28f + 220f)
            if (cover != null) cv.drawBitmap(cover, null, box, p)
            else BitmapFactory.decodeResource(ctx.resources, R.drawable.neko_logo)?.let { cv.drawBitmap(it, null, box, p) }
            text(fit(top!!.title, W - 96f - 340f - 48f, 54f), 340f, y + 120f, 54f, c.text)
            text(fit(top.artist, W - 340f - 96f, 40f, false), 340f, y + 180f, 40f, c.muted, bold = false)
            text(WrappedFormat.plays(top.plays), 340f, y + 236f, 36f, c.accent, mono = true)
        } else text("Sem reproduções registradas", 96f, y + 80f, 44f, c.text)
        y += 340f
        text("ARTISTA FAVORITO", 96f, y, 34f, c.muted, mono = true)
        text(fit(s.topArtists.firstOrNull()?.name ?: "—", W - 192f, 66f), 96f, y + 82f, 66f, c.text)
        y += 190f
        text("TEMPO OUVINDO", 96f, y, 34f, c.muted, mono = true)
        text("REPRODUÇÕES", 580f, y, 34f, c.muted, mono = true)
        text(WrappedFormat.duration(s.totalListenedMs), 96f, y + 80f, 62f, c.accent)
        text("${s.totalPlays}", 580f, y + 80f, 62f, c.accent)

        // mensagem final
        val msg = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = c.text; textSize = 50f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
        val message = "Esse foi o seu ano em música. Obrigado por compartilhar tantos momentos com o NEKO MUSIC!"
        val sl = StaticLayout.Builder.obtain(message, 0, message.length, msg, W - 160)
            .setAlignment(Layout.Alignment.ALIGN_CENTER).setLineSpacing(0f, 1.15f).build()
        cv.save(); cv.translate(80f, 1700f); sl.draw(cv); cv.restore()
        bmp
    }

    /** Salva em cache e abre o seletor de compartilhamento (imagem PNG). */
    suspend fun share(ctx: Context, bmp: Bitmap, year: Int) {
        val f = withContext(Dispatchers.IO) {   // comprimir o PNG leva tempo: fora da thread da interface
            val dir = File(ctx.cacheDir, "share").apply { mkdirs() }
            File(dir, "neko_retrospectiva_$year.png").also { out -> out.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        }
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", f)
        val i = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"; putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, "Minha retrospectiva musical $year no NEKO MUSIC")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(Intent.createChooser(i, "Compartilhar retrospectiva").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
