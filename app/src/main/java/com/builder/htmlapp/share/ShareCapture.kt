package com.builder.htmlapp.share

import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import com.builder.htmlapp.NovaAccessibilityService
import com.builder.htmlapp.share.core.CaptureGuard
import com.builder.htmlapp.share.core.CaptureMap
import com.builder.htmlapp.share.core.Excerpt
import com.builder.htmlapp.share.core.LinkPicker
import com.builder.htmlapp.share.core.OutboxKind
import java.io.File
import java.io.FileOutputStream

/** What one tap produced. */
sealed class CaptureResult {
    data class QueuedLink(val url: String) : CaptureResult()
    data class QueuedImage(val file: String) : CaptureResult()
    data class Blocked(val reason: String) : CaptureResult()
    data class Failed(val reason: String) : CaptureResult()
}

/**
 * Path A: the post's link from the accessibility tree. Path B: a screenshot when the tree
 * has no link. Both write the capture to the outbox before any network call, so a tap is
 * never lost when Telegram is unreachable.
 */
object ShareCapture {

    fun capture(ctx: Context): CaptureResult {
        val service = NovaAccessibilityService.instance
            ?: return CaptureResult.Failed(ShareStrings.NO_ACCESSIBILITY)
        val pkg = service.captureForegroundPackage().orEmpty()
        when (val d = CaptureGuard.decide(pkg, ctx.packageName)) {
            is CaptureGuard.Decision.Block -> return CaptureResult.Blocked(d.reason)
            else -> Unit
        }
        val store = OutboxStore(ctx)
        val now = System.currentTimeMillis()
        // Nova's service speaks engine.CapturedNode; the share module maps it here, once.
        val captured = CaptureMap.capture(pkg, service.readCaptureNodes())
        val pkgName = captured.sourcePackage
        val nodes = captured.nodes
        val pick = LinkPicker.pick(nodes)
        if (pick != null) {
            val excerpt = Excerpt.build(nodes, pick.nodeIndex)
            val item = store.newItem(now, OutboxKind.LINK, pick.url, excerpt, "", pkgName)
            store.save(item)
            return CaptureResult.QueuedLink(pick.url)
        }
        val shot = service.captureScreenshotBitmap()
            ?: return CaptureResult.Failed(
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) ShareStrings.SHOT_NEEDS_11
                else ShareStrings.FAILED
            )
        val name = "shot-%013d.jpg".format(now)
        val file = store.payloadFile(name)
        val ok = try {
            FileOutputStream(file).use { out -> shot.compress(Bitmap.CompressFormat.JPEG, 80, out) }
            true
        } catch (_: Exception) {
            false
        } finally {
            shot.recycle()
        }
        if (!ok) return CaptureResult.Failed(ShareStrings.FAILED)
        val excerpt = if (nodes.isEmpty()) "" else Excerpt.build(nodes, nodes.size - 1)
        val item = store.newItem(now, OutboxKind.IMAGE, "", excerpt, name, pkgName)
        store.save(item)
        return CaptureResult.QueuedImage(file.absolutePath)
    }

    fun payloadSize(ctx: Context, name: String): Long {
        val f = OutboxStore(ctx).payloadFile(name)
        return if (f.isFile) f.length() else 0L
    }

    fun payload(ctx: Context, name: String): File = OutboxStore(ctx).payloadFile(name)
}
