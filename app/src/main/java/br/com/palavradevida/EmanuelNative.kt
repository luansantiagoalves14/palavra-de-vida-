
package br.com.palavradevida

import android.content.Context

class EmanuelNative {

    companion object {
        @Volatile
        private var libraryLoaded = false

        @Synchronized
        private fun ensureLibraryLoaded() {
            if (!libraryLoaded) {
                System.loadLibrary("emanuel")
                libraryLoaded = true
            }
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
            ensureLibraryLoaded()

            val modelFile = EmanuelWeights.install(
                context.applicationContext
            )

            if (!modelFile.exists() || modelFile.length() == 0L) {
                lastError = "Arquivo GGUF ausente ou vazio."
                return false
            }

            loaded = nativeLoadModel(
                modelFile.absolutePath
            )

            lastError = if (loaded) {
                ""
            } else {
                "O JNI não conseguiu carregar o modelo GGUF."
            }

            loaded

        } catch (e: UnsatisfiedLinkError) {
            loaded = false
            lastError = "Biblioteca nativa indisponível: ${e.message}"
            false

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
        maxTokens: Int = 96
    ): String {
        if (!loaded) {
            return "ERRO_NATIVE: O modelo não está carregado."
        }

        if (prompt.isBlank()) {
            return "ERRO_NATIVE: O prompt está vazio."
        }

        return try {
            val response = nativeGenerate(
                prompt,
                maxTokens.coerceIn(1, 96)
            )

            if (response.isBlank()) {
                "ERRO_NATIVE: O modelo retornou uma resposta vazia."
            } else {
                response
            }

        } catch (e: UnsatisfiedLinkError) {
            "ERRO_NATIVE: Biblioteca JNI indisponível: ${e.message}"

        } catch (e: Exception) {
            "ERRO_NATIVE: ${e.message ?: "Falha na geração."}"
        }
    }

    @Synchronized
    fun unload() {
        if (!loaded) return

        try {
            nativeUnloadModel()
        } catch (e: UnsatisfiedLinkError) {
            lastError = "Erro ao acessar a biblioteca nativa: ${e.message}"
        } catch (e: Exception) {
            lastError = e.message
                ?: "Erro ao descarregar o modelo."
        } finally {
            loaded = false
        }
    }
}
