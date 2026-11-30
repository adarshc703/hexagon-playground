#include <jni.h>
// JNI placeholder: llama.cpp is not linked in this starter build.
extern "C" JNIEXPORT jstring JNICALL
Java_com_adarsh_hexagonplayground_MainActivity_nativeEngineStatus(JNIEnv* env, jobject) {
    return env->NewStringUTF("Inference engine not integrated yet");
}
