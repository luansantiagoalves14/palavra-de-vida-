
#include <jni.h>
#include <string>
#include "llama.h"

extern "C"
JNIEXPORT jboolean JNICALL
Java_br_com_palavradevida_EmanuelNative_nativeLoadModel(
        JNIEnv* env,
        jobject /* thiz */,
        jstring modelPath) {

    if (modelPath == nullptr) {
        return JNI_FALSE;
    }

    const char* path = env->GetStringUTFChars(modelPath, nullptr);

    if (path == nullptr) {
        return JNI_FALSE;
    }

    llama_backend_init();

    llama_model_params params = llama_model_default_params();

    params.n_gpu_layers = 0;

    llama_model* model =
        llama_model_load_from_file(path, params);

    env->ReleaseStringUTFChars(modelPath, path);

    if (model == nullptr) {
        llama_backend_free();
        return JNI_FALSE;
    }

    llama_model_free(model);
    llama_backend_free();

    return JNI_TRUE;
}
