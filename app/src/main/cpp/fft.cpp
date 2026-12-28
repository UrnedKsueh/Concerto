#include <jni.h>
#include <utility>

extern "C" JNIEXPORT void JNICALL
Java_com_concerto_app_NativeFft_run(JNIEnv *env, jobject, jfloatArray reA, jfloatArray imA,
                                    jfloatArray cosA, jfloatArray sinA, jintArray revA) {
    const jsize n = env->GetArrayLength(reA);
    auto *re = static_cast<float *>(env->GetPrimitiveArrayCritical(reA, nullptr));
    auto *im = static_cast<float *>(env->GetPrimitiveArrayCritical(imA, nullptr));
    auto *cosT = static_cast<float *>(env->GetPrimitiveArrayCritical(cosA, nullptr));
    auto *sinT = static_cast<float *>(env->GetPrimitiveArrayCritical(sinA, nullptr));
    auto *rev = static_cast<jint *>(env->GetPrimitiveArrayCritical(revA, nullptr));
    if (re && im && cosT && sinT && rev) {
        for (int i = 0; i < n; i++) {
            const int j = rev[i];
            if (j > i) {
                std::swap(re[i], re[j]);
                std::swap(im[i], im[j]);
            }
        }
        for (int len = 2; len <= n; len *= 2) {
            const int half = len / 2;
            const int step = n / len;
            for (int i = 0; i < n; i += len) {
                for (int j = i, k = 0; j < i + half; j++, k += step) {
                    const float xr = re[j + half] * cosT[k] - im[j + half] * sinT[k];
                    const float xi = re[j + half] * sinT[k] + im[j + half] * cosT[k];
                    re[j + half] = re[j] - xr;
                    im[j + half] = im[j] - xi;
                    re[j] += xr;
                    im[j] += xi;
                }
            }
        }
    }
    if (rev) env->ReleasePrimitiveArrayCritical(revA, rev, JNI_ABORT);
    if (sinT) env->ReleasePrimitiveArrayCritical(sinA, sinT, JNI_ABORT);
    if (cosT) env->ReleasePrimitiveArrayCritical(cosA, cosT, JNI_ABORT);
    if (im) env->ReleasePrimitiveArrayCritical(imA, im, 0);
    if (re) env->ReleasePrimitiveArrayCritical(reA, re, 0);
}
