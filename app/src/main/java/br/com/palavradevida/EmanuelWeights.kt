
package br.com.palavradevida

import android.content.Context
import java.io.File
import java.io.FileOutputStream

object EmanuelWeights {

    private const val FILE_NAME = "Emanuel-Qwen.gguf"

    fun install(context: Context): File {
        val destination = File(context.filesDir, FILE_NAME)

        if (destination.exists() && destination.length() > 0L) {
            return destination
        }

        val temporary = File(
            context.filesDir,
            "$FILE_NAME.tmp"
        )

        try {
            context.assets.open(FILE_NAME).use { input ->
                FileOutputStream(temporary).use { output ->
                    input.copyTo(output)
                    output.fd.sync()
                }
            }

            if (!temporary.renameTo(destination)) {
                throw IllegalStateException(
                    "Não foi possível instalar o modelo Qwen."
                )
            }

            return destination

        } catch (e: Exception) {
            temporary.delete()
            throw e
        }
    }
}
