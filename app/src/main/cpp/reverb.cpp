#include <jni.h>
#include <algorithm>
#include <vector>

namespace {

struct Comb {
    std::vector<float> buf;
    size_t i = 0;
    float store = 0.0f;

    float tick(float x, float fb, float damp) {
        const float o = buf[i];
        store = o * (1.0f - damp) + store * damp;
        buf[i] = x + store * fb;
        if (++i >= buf.size()) i = 0;
        return o;
    }
};

struct AllPass {
    std::vector<float> buf;
    size_t i = 0;

    float tick(float x) {
        const float b = buf[i];
        const float o = -x + b;
        buf[i] = x + b * 0.5f;
        if (++i >= buf.size()) i = 0;
        return o;
    }
};

struct Reverb {
    Comb combL[8], combR[8];
    AllPass allL[4], allR[4];
    std::vector<float> pd;
    int pdi = 0;
    float dcX = 0, dcY = 0;
    float lpL = 0, lpR = 0, hpL = 0, hpR = 0;

    void clear() {
        for (auto *set : {combL, combR})
            for (int k = 0; k < 8; k++) {
                std::fill(set[k].buf.begin(), set[k].buf.end(), 0.0f);
                set[k].i = 0;
                set[k].store = 0;
            }
        for (auto *set : {allL, allR})
            for (int k = 0; k < 4; k++) {
                std::fill(set[k].buf.begin(), set[k].buf.end(), 0.0f);
                set[k].i = 0;
            }
        std::fill(pd.begin(), pd.end(), 0.0f);
        pdi = 0;
        lpL = lpR = hpL = hpR = 0;
        dcX = dcY = 0;
    }
};

Reverb *at(jlong handle) { return reinterpret_cast<Reverb *>(handle); }

}

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_concerto_app_NativeReverb_create(JNIEnv *env, jobject, jintArray sizes, jint preDelaySize) {
    jint s[24];
    env->GetIntArrayRegion(sizes, 0, 24, s);
    auto *r = new Reverb();
    for (int k = 0; k < 8; k++) {
        r->combL[k].buf.assign(s[k], 0.0f);
        r->combR[k].buf.assign(s[8 + k], 0.0f);
    }
    for (int k = 0; k < 4; k++) {
        r->allL[k].buf.assign(s[16 + k], 0.0f);
        r->allR[k].buf.assign(s[20 + k], 0.0f);
    }
    r->pd.assign(preDelaySize, 0.0f);
    return reinterpret_cast<jlong>(r);
}

JNIEXPORT void JNICALL
Java_com_concerto_app_NativeReverb_clear(JNIEnv *, jobject, jlong handle) {
    at(handle)->clear();
}

JNIEXPORT void JNICALL
Java_com_concerto_app_NativeReverb_destroy(JNIEnv *, jobject, jlong handle) {
    delete at(handle);
}

JNIEXPORT void JNICALL
Java_com_concerto_app_NativeReverb_process(JNIEnv *env, jobject, jlong handle, jfloatArray data, jint frames,
                                           jfloat fb, jfloat damp, jfloat w1, jfloat w2, jint delay,
                                           jfloat wetG, jfloat dryG, jboolean useLp, jboolean useHp,
                                           jfloat lpA, jfloat hpA) {
    Reverb &v = *at(handle);
    auto *buf = static_cast<float *>(env->GetPrimitiveArrayCritical(data, nullptr));
    if (!buf) return;
    const int pdN = static_cast<int>(v.pd.size());
    for (int i = 0; i < frames; i++) {
        const float l = buf[i * 2];
        const float r = buf[i * 2 + 1];
        // Offset and rumble are removed before the combs, which would otherwise boost them until the output clips.
        const float in = (l + r) * 0.015f;
        v.dcY = in - v.dcX + 0.99f * v.dcY;
        v.dcX = in;
        v.pd[v.pdi] = v.dcY;
        int ri = v.pdi - delay;
        if (ri < 0) ri += pdN;
        const float x = v.pd[ri];
        if (++v.pdi >= pdN) v.pdi = 0;
        float oL = 0, oR = 0;
        for (int k = 0; k < 8; k++) {
            oL += v.combL[k].tick(x, fb, damp);
            oR += v.combR[k].tick(x, fb, damp);
        }
        for (int k = 0; k < 4; k++) {
            oL = v.allL[k].tick(oL);
            oR = v.allR[k].tick(oR);
        }
        if (useLp) {
            v.lpL += lpA * (oL - v.lpL);
            v.lpR += lpA * (oR - v.lpR);
            oL = v.lpL;
            oR = v.lpR;
        }
        if (useHp) {
            v.hpL += hpA * (oL - v.hpL);
            v.hpR += hpA * (oR - v.hpR);
            oL -= v.hpL;
            oR -= v.hpR;
        }
        buf[i * 2] = l * dryG + (oL * w1 + oR * w2) * wetG;
        buf[i * 2 + 1] = r * dryG + (oR * w1 + oL * w2) * wetG;
    }
    env->ReleasePrimitiveArrayCritical(data, buf, 0);
}

}
