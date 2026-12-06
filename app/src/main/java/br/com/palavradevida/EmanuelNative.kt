
package br.com.palavradevida

import android.content.Context

class EmanuelNative {

    companion object {
        init {
            System.loadLibrary("emanuel")
        }
    }

    // Carrega o modelo GGUF na memória
    external fun nativeLoadModel(modelPath: String): Boolean

    // Gera uma resposta usando o modelo carregado
    external fun nativeGenerate(
        prompt: String,
        maxTokens: Int
    ): String

    // Libera a memória utilizada pelo modelo
    external fun nativeUnloadModel()

    // Instala e carrega os pesos do Emanuel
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

    // Interface Kotlin para gerar respostas
    fun generate(
        prompt: String,
        maxTokens: Int = 128
    ): String {
        return try {
            nativeGenerate(prompt, maxTokens)
        } catch (e: Exception) {
            "Não foi possível gerar uma resposta."
        }
    }

    // Interface Kotlin para descarregar o modelo
    fun unload() {
        try {
            nativeUnloadModel()
        } catch (e: Exception) {
            // Evita falha no encerramento
        }
    }
}
