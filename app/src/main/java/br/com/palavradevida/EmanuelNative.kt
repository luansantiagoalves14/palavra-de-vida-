
package br.com.palavradevida

import android.content.Context

class EmanuelNative {

    companion object {
        init {
            System.loadLibrary("emanuel")
        }
    }

    @Volatile
    var lastError: String = "Nenhum erro informado."
        private set

    @Volatile
    private var loaded = false

    private external fun nativeLoadModel(
        modelPath: String
    ): Boolean

    private external fun nativeGenerate(
        prompt: String,
        maxTokens: Int
    ): String

    private external fun nativeUnloadModel()

    @Synchronized
    fun load(context: Context): Boolean {
        if (loaded) return true

        return try {
            val modelFile = EmanuelWeights.install(
                context.applicationContext
            )

            if (!modelFile.exists()) {
                lastError = "Arquivo GGUF não encontrado: ${modelFile.absolutePath}"
                return false
            }

            if (modelFile.length() == 0L) {
                lastError = "O arquivo GGUF está vazio."
                return false
            }

            loaded = nativeLoadModel(modelFile.absolutePath)

            if (!loaded) {
                lastError = "O JNI não conseguiu carregar o modelo GGUF."
            } else {
                lastError = ""
            }

            loaded

        } catch (e: Exception) {
            loaded = false
            lastError = e.message
                ?: "Erro desconhecido ao carregar o modelo."
            false
        }
    }

    @Synchronized
    fun generate(
        prompt: String,
        maxTokens: Int = 256
    ): String {
        if (!loaded) {
            return "ERRO_NATIVE: O modelo não está carregado."
        }

        if (prompt.isBlank()) {
            return "ERRO_NATIVE: O prompt está vazio."
        }

        return try {
            nativeGenerate(
                prompt,
                maxTokens.coerceIn(1, 2048)
            ) ?: "ERRO_NATIVE: O modelo retornou nulo."

        } catch (e: Exception) {
            "ERRO_NATIVE: ${e.message ?: "Falha na geração."}"
        }
    }

    @Synchronized
    fun unload() {
        if (!loaded) return

        try {
            nativeUnloadModel()
        } catch (e: Exception) {
            lastError = e.message ?: "Erro ao descarregar o modelo."
        } finally {
            loaded = false
        }
    }
}
