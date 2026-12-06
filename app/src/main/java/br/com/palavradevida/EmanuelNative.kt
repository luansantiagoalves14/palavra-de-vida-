
package br.com.palavradevida

import android.content.Context
import java.io.File

class EmanuelNative {

    companion object {
        init {
            System.loadLibrary("emanuel")
        }
    }

    external fun nativeLoadModel(modelPath: String): Boolean

    fun load(context: Context): Boolean {
        return try {
            val modelFile = EmanuelWeights.install(context)

            if (!modelFile.exists() || modelFile.length() == 0L) {
                return false
            }

            nativeLoadModel(modelFile.absolutePath)
        } catch (e: Exception) {
            false
        }
    }
}
