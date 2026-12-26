// Stand-in for the installer NawahAsr's companion names, so the recogniser links without Android.
package com.builder.htmlapp.share

import android.content.Context
import java.io.File

object AsrModelInstall {
    fun dir(ctx: Context): File = File("/downloads/asr-model")
}
