#include <jni.h>
#include <android/bitmap.h>
#include <android/log.h>
#include <dlfcn.h>

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <chrono>
#include <string>
#include <vector>

#include "QnnInterface.h"
#include "QnnTypes.h"
#include "QnnTensor.h"
#include "QnnGraph.h"
#include "QnnContext.h"
#include "QnnBackend.h"
#include "QnnDevice.h"
#include "QnnLog.h"
#include "System/QnnSystemInterface.h"
#include "HTP/QnnHtpDevice.h"

#define LOG_TAG "FloatPickQnn"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

constexpr int DET_SIZE = 960;
constexpr int REC_HEIGHT = 48;
constexpr int REC_CLASSES = 18710;
constexpr int REC_WIDTHS[4] = {160, 320, 640, 960};

struct OcrHandle {
    void* htpLib = nullptr;
    void* sysLib = nullptr;
    const QnnInterface_t* qnn = nullptr;
    const QnnSystemInterface_t* sys = nullptr;
    Qnn_LogHandle_t log = nullptr;
    Qnn_BackendHandle_t backend = nullptr;
    Qnn_DeviceHandle_t device = nullptr;
    Qnn_ContextHandle_t context = nullptr;
    Qnn_GraphHandle_t det = nullptr;
    Qnn_GraphHandle_t rec[4] = {nullptr, nullptr, nullptr, nullptr};
};

struct RgbaImage {
    int w = 0;
    int h = 0;
    std::vector<uint8_t> px;
};

void logCallback(const char* fmt, QnnLog_Level_t level, uint64_t timestamp, va_list args) {
    int prio = ANDROID_LOG_INFO;
    if (level == QNN_LOG_LEVEL_ERROR) prio = ANDROID_LOG_ERROR;
    else if (level == QNN_LOG_LEVEL_WARN) prio = ANDROID_LOG_WARN;
    __android_log_vprint(prio, LOG_TAG, fmt, args);
}

uint16_t f2h(float f) {
    uint32_t x;
    std::memcpy(&x, &f, sizeof(x));
    uint32_t sign = (x >> 16) & 0x8000u;
    int32_t exp = static_cast<int32_t>((x >> 23) & 0xff) - 127 + 15;
    uint32_t mant = x & 0x7fffffu;
    if (exp <= 0) {
        if (exp < -10) return static_cast<uint16_t>(sign);
        mant |= 0x800000u;
        uint32_t shift = static_cast<uint32_t>(14 - exp);
        uint32_t halfMant = mant >> shift;
        if ((mant >> (shift - 1)) & 1u) halfMant++;
        return static_cast<uint16_t>(sign | halfMant);
    }
    if (exp >= 31) {
        if (((x >> 23) & 0xff) == 0xff && mant != 0) return static_cast<uint16_t>(sign | 0x7e00u);
        return static_cast<uint16_t>(sign | 0x7c00u);
    }
    uint16_t half = static_cast<uint16_t>(sign | (static_cast<uint32_t>(exp) << 10) | (mant >> 13));
    if (mant & 0x1000u) half++;
    return half;
}

float h2f(uint16_t h) {
    uint32_t sign = (static_cast<uint32_t>(h) & 0x8000u) << 16;
    uint32_t exp = (h >> 10) & 0x1fu;
    uint32_t mant = h & 0x3ffu;
    uint32_t out;
    if (exp == 0) {
        if (mant == 0) {
            out = sign;
        } else {
            exp = 1;
            while ((mant & 0x400u) == 0) {
                mant <<= 1;
                exp--;
            }
            mant &= 0x3ffu;
            out = sign | ((exp + 127 - 15) << 23) | (mant << 13);
        }
    } else if (exp == 31) {
        out = sign | 0x7f800000u | (mant << 13);
    } else {
        out = sign | ((exp + 127 - 15) << 23) | (mant << 13);
    }
    float f;
    std::memcpy(&f, &out, sizeof(f));
    return f;
}

bool lockBitmap(JNIEnv* env, jobject bitmap, RgbaImage* out) {
    AndroidBitmapInfo info;
    if (AndroidBitmap_getInfo(env, bitmap, &info) != ANDROID_BITMAP_RESULT_SUCCESS) return false;
    if (info.format != ANDROID_BITMAP_FORMAT_RGBA_8888) return false;
    void* pixels = nullptr;
    if (AndroidBitmap_lockPixels(env, bitmap, &pixels) != ANDROID_BITMAP_RESULT_SUCCESS) return false;
    out->w = static_cast<int>(info.width);
    out->h = static_cast<int>(info.height);
    out->px.resize(static_cast<size_t>(out->w) * out->h * 4);
    std::memcpy(out->px.data(), pixels, out->px.size());
    AndroidBitmap_unlockPixels(env, bitmap);
    return true;
}

inline void sampleBilinear(const RgbaImage& img, float sx, float sy, float* r, float* g, float* b) {
    if (sx < 0) sx = 0;
    if (sy < 0) sy = 0;
    if (sx > img.w - 1) sx = static_cast<float>(img.w - 1);
    if (sy > img.h - 1) sy = static_cast<float>(img.h - 1);
    int x0 = static_cast<int>(std::floor(sx));
    int y0 = static_cast<int>(std::floor(sy));
    int x1 = std::min(x0 + 1, img.w - 1);
    int y1 = std::min(y0 + 1, img.h - 1);
    float fx = sx - x0, fy = sy - y0;
    auto px = [&](int x, int y, int c) -> float {
        return static_cast<float>(img.px[(static_cast<size_t>(y) * img.w + x) * 4 + c]);
    };
    float r00 = px(x0, y0, 0), g00 = px(x0, y0, 1), b00 = px(x0, y0, 2);
    float r10 = px(x1, y0, 0), g10 = px(x1, y0, 1), b10 = px(x1, y0, 2);
    float r01 = px(x0, y1, 0), g01 = px(x0, y1, 1), b01 = px(x0, y1, 2);
    float r11 = px(x1, y1, 0), g11 = px(x1, y1, 1), b11 = px(x1, y1, 2);
    *r = (r00 * (1 - fx) + r10 * fx) * (1 - fy) + (r01 * (1 - fx) + r11 * fx) * fy;
    *g = (g00 * (1 - fx) + g10 * fx) * (1 - fy) + (g01 * (1 - fx) + g11 * fx) * fy;
    *b = (b00 * (1 - fx) + b10 * fx) * (1 - fy) + (b01 * (1 - fx) + b11 * fx) * fy;
}

void fillDetInput(const RgbaImage& img, std::vector<uint16_t>* input) {
    input->assign(static_cast<size_t>(DET_SIZE) * DET_SIZE * 3, 0);
    float scale = std::min(static_cast<float>(DET_SIZE) / img.w,
                           static_cast<float>(DET_SIZE) / img.h);
    int newW = std::max(1, static_cast<int>(std::round(img.w * scale)));
    int newH = std::max(1, static_cast<int>(std::round(img.h * scale)));
    int padX = (DET_SIZE - newW) / 2;
    int padY = (DET_SIZE - newH) / 2;
    float invScale = 1.0f / scale;
    const float mean[3] = {0.485f, 0.456f, 0.406f};
    const float stdv[3] = {0.229f, 0.224f, 0.225f};
    for (int y = 0; y < newH; ++y) {
        for (int x = 0; x < newW; ++x) {
            float r, g, b;
            sampleBilinear(img, (x + 0.5f) * invScale - 0.5f, (y + 0.5f) * invScale - 0.5f, &r, &g, &b);
            // PP-OCR reference preprocessing: BGR channel order, RGB mean/std.
            float vals[3] = {b / 255.0f, g / 255.0f, r / 255.0f};
            size_t base = (static_cast<size_t>(y + padY) * DET_SIZE + (x + padX)) * 3;
            for (int c = 0; c < 3; ++c) {
                (*input)[base + c] = f2h((vals[c] - mean[c]) / stdv[c]);
            }
        }
    }
}

void fillRecInput(const RgbaImage& img, int bucket, std::vector<uint16_t>* input) {
    input->assign(static_cast<size_t>(REC_HEIGHT) * bucket * 3, 0);
    int newW = std::min(bucket, std::max(1, static_cast<int>(std::round(static_cast<float>(img.w) * REC_HEIGHT / img.h))));
    float scaleX = static_cast<float>(img.w) / newW;
    float scaleY = static_cast<float>(img.h) / REC_HEIGHT;
    for (int y = 0; y < REC_HEIGHT; ++y) {
        for (int x = 0; x < newW; ++x) {
            float r, g, b;
            sampleBilinear(img, (x + 0.5f) * scaleX - 0.5f, (y + 0.5f) * scaleY - 0.5f, &r, &g, &b);
            float vals[3] = {b / 255.0f, g / 255.0f, r / 255.0f};
            size_t base = (static_cast<size_t>(y) * bucket + x) * 3;
            for (int c = 0; c < 3; ++c) {
                (*input)[base + c] = f2h((vals[c] - 0.5f) / 0.5f);
            }
        }
    }
}

Qnn_Tensor_t makeTensor(uint32_t id, const char* name, Qnn_TensorType_t type, const uint32_t* dims, uint32_t rank, void* data, uint64_t size) {
    Qnn_Tensor_t t = QNN_TENSOR_INIT;
    Qnn_TensorV2_t v2 = QNN_TENSOR_V2_INIT;
    v2.id = id;
    v2.name = name;
    v2.type = type;
    v2.dataFormat = QNN_TENSOR_DATA_FORMAT_FLAT_BUFFER;
    v2.dataType = QNN_DATATYPE_FLOAT_16;
    v2.rank = rank;
    v2.dimensions = const_cast<uint32_t*>(dims);
    v2.memType = QNN_TENSORMEMTYPE_RAW;
    v2.clientBuf.data = data;
    v2.clientBuf.dataSize = size;
    t.version = QNN_TENSOR_VERSION_2;
    t.v2 = v2;
    return t;
}

bool executeGraph(OcrHandle* h, Qnn_GraphHandle_t graph, uint32_t inId, const char* inName, const uint32_t* inDims, uint32_t inRank,
                  std::vector<uint16_t>& in, uint32_t outId, const char* outName, const uint32_t* outDims, uint32_t outRank,
                  std::vector<uint16_t>& out) {
    Qnn_Tensor_t input = makeTensor(inId, inName, QNN_TENSOR_TYPE_APP_WRITE, inDims, inRank, in.data(), in.size() * sizeof(uint16_t));
    Qnn_Tensor_t output = makeTensor(outId, outName, QNN_TENSOR_TYPE_APP_READ, outDims, outRank, out.data(), out.size() * sizeof(uint16_t));
    Qnn_ErrorHandle_t err = h->qnn->QNN_INTERFACE_VER_NAME.graphExecute(graph, &input, 1, &output, 1, nullptr, nullptr);
    if (err != QNN_SUCCESS) {
        LOGE("graphExecute failed: %lld", static_cast<long long>(err));
        return false;
    }
    return true;
}

bool initInterface(OcrHandle* h) {
    // Qualcomm recommends dlopen'ing the backend explicitly instead of linking it
    // as a load-time dependency. libQnnHtp.so itself locates the arch-specific
    // libQnnHtpVxxStub.so from its own directory (the app's nativeLibraryDir).
    h->htpLib = dlopen("libQnnHtp.so", RTLD_NOW | RTLD_LOCAL);
    if (h->htpLib == nullptr) {
        LOGE("dlopen libQnnHtp.so failed: %s", dlerror());
        return false;
    }
    auto getProviders = reinterpret_cast<Qnn_ErrorHandle_t (*)(const QnnInterface_t***, uint32_t*)>(
            dlsym(h->htpLib, "QnnInterface_getProviders"));
    if (getProviders == nullptr) {
        LOGE("dlsym QnnInterface_getProviders failed: %s", dlerror());
        return false;
    }

    h->sysLib = dlopen("libQnnSystem.so", RTLD_NOW | RTLD_LOCAL);
    if (h->sysLib == nullptr) {
        LOGE("dlopen libQnnSystem.so failed: %s", dlerror());
        return false;
    }
    auto getSysProviders = reinterpret_cast<Qnn_ErrorHandle_t (*)(const QnnSystemInterface_t***, uint32_t*)>(
            dlsym(h->sysLib, "QnnSystemInterface_getProviders"));
    if (getSysProviders == nullptr) {
        LOGE("dlsym QnnSystemInterface_getProviders failed: %s", dlerror());
        return false;
    }

    const QnnInterface_t** providers = nullptr;
    uint32_t count = 0;
    if (getProviders(&providers, &count) != QNN_SUCCESS || count == 0 || providers == nullptr) {
        LOGE("QnnInterface_getProviders failed");
        return false;
    }
    h->qnn = providers[0];

    const QnnSystemInterface_t** sysProviders = nullptr;
    uint32_t sysCount = 0;
    if (getSysProviders(&sysProviders, &sysCount) != QNN_SUCCESS || sysCount == 0 || sysProviders == nullptr) {
        LOGE("QnnSystemInterface_getProviders failed");
        return false;
    }
    h->sys = sysProviders[0];

    if (h->qnn->QNN_INTERFACE_VER_NAME.logCreate) {
        h->qnn->QNN_INTERFACE_VER_NAME.logCreate(logCallback, QNN_LOG_LEVEL_WARN, &h->log);
    }
    if (h->qnn->QNN_INTERFACE_VER_NAME.backendCreate(h->log, nullptr, &h->backend) != QNN_SUCCESS) {
        LOGE("backendCreate failed");
        return false;
    }
    if (h->qnn->QNN_INTERFACE_VER_NAME.deviceCreate) {
        Qnn_ErrorHandle_t err = h->qnn->QNN_INTERFACE_VER_NAME.deviceCreate(h->log, nullptr, &h->device);
        if (err != QNN_SUCCESS && err != QNN_DEVICE_ERROR_UNSUPPORTED_FEATURE) {
            LOGE("deviceCreate failed: %lld", static_cast<long long>(err));
            return false;
        }
    }
    return true;
}

void releaseHandle(OcrHandle* h) {
    if (!h) return;
    if (h->qnn && h->context) h->qnn->QNN_INTERFACE_VER_NAME.contextFree(h->context, nullptr);
    if (h->qnn && h->device) h->qnn->QNN_INTERFACE_VER_NAME.deviceFree(h->device);
    if (h->qnn && h->backend) h->qnn->QNN_INTERFACE_VER_NAME.backendFree(h->backend);
    if (h->qnn && h->log) h->qnn->QNN_INTERFACE_VER_NAME.logFree(h->log);
    if (h->sysLib) dlclose(h->sysLib);
    if (h->htpLib) dlclose(h->htpLib);
    delete h;
}

} // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_io_github_minortex_floatpick_ocr_QnnOcrNative_nativeInit(JNIEnv* env, jclass, jbyteArray contextBytes, jstring nativeLibDirJ) {
    if (contextBytes == nullptr) return 0;
    if (nativeLibDirJ != nullptr) {
        const char* nativeLibDir = env->GetStringUTFChars(nativeLibDirJ, nullptr);
        if (nativeLibDir != nullptr) {
            setenv("ADSP_LIBRARY_PATH", nativeLibDir, 1);
            LOGI("ADSP_LIBRARY_PATH=%s", nativeLibDir);
            env->ReleaseStringUTFChars(nativeLibDirJ, nativeLibDir);
        }
    }
    jsize len = env->GetArrayLength(contextBytes);
    if (len <= 0) return 0;
    std::vector<uint8_t> buffer(static_cast<size_t>(len));
    env->GetByteArrayRegion(contextBytes, 0, len, reinterpret_cast<jbyte*>(buffer.data()));
    auto* h = new OcrHandle();
    if (!initInterface(h)) {
        releaseHandle(h);
        return 0;
    }
    if (h->qnn->QNN_INTERFACE_VER_NAME.contextCreateFromBinary(
            h->backend, h->device, nullptr, buffer.data(), buffer.size(), &h->context, nullptr) != QNN_SUCCESS) {
        LOGE("contextCreateFromBinary failed");
        releaseHandle(h);
        return 0;
    }
    if (h->qnn->QNN_INTERFACE_VER_NAME.graphRetrieve(h->context, "det_960", &h->det) != QNN_SUCCESS) {
        LOGE("retrieve det_960 failed");
        releaseHandle(h);
        return 0;
    }
    for (int i = 0; i < 4; ++i) {
        char name[32];
        std::snprintf(name, sizeof(name), "rec_%d", REC_WIDTHS[i]);
        if (h->qnn->QNN_INTERFACE_VER_NAME.graphRetrieve(h->context, name, &h->rec[i]) != QNN_SUCCESS) {
            LOGE("retrieve %s failed", name);
            releaseHandle(h);
            return 0;
        }
    }
    return reinterpret_cast<jlong>(h);
}

extern "C" JNIEXPORT void JNICALL
Java_io_github_minortex_floatpick_ocr_QnnOcrNative_nativeRelease(JNIEnv*, jclass, jlong handle) {
    releaseHandle(reinterpret_cast<OcrHandle*>(handle));
}

extern "C" JNIEXPORT jfloatArray JNICALL
Java_io_github_minortex_floatpick_ocr_QnnOcrNative_nativeDetect(JNIEnv* env, jclass, jlong handle, jobject bitmap) {
    auto* h = reinterpret_cast<OcrHandle*>(handle);
    if (!h || !h->det) return nullptr;
    RgbaImage img;
    if (!lockBitmap(env, bitmap, &img)) return nullptr;
    auto t0 = std::chrono::steady_clock::now();
    LOGI("detect start %dx%d", img.w, img.h);
    std::vector<uint16_t> in, out(static_cast<size_t>(DET_SIZE) * DET_SIZE);
    fillDetInput(img, &in);
    const uint32_t inDims[4] = {1, DET_SIZE, DET_SIZE, 3};
    const uint32_t outDims[4] = {1, DET_SIZE, DET_SIZE, 1};
    if (!executeGraph(h, h->det, 1, "x", inDims, 4, in, 646, "fetch_name_0", outDims, 4, out)) return nullptr;
    auto t1 = std::chrono::steady_clock::now();
    LOGI("detect done %lld ms", static_cast<long long>(std::chrono::duration_cast<std::chrono::milliseconds>(t1 - t0).count()));
    jfloatArray result = env->NewFloatArray(DET_SIZE * DET_SIZE);
    if (!result) return nullptr;
    std::vector<float> floats(DET_SIZE * DET_SIZE);
    for (size_t i = 0; i < floats.size(); ++i) floats[i] = h2f(out[i]);
    env->SetFloatArrayRegion(result, 0, static_cast<jsize>(floats.size()), floats.data());
    return result;
}

extern "C" JNIEXPORT jfloatArray JNICALL
Java_io_github_minortex_floatpick_ocr_QnnOcrNative_nativeRecognize(JNIEnv* env, jclass, jlong handle, jobject bitmap, jint bucket) {
    auto* h = reinterpret_cast<OcrHandle*>(handle);
    if (!h) return nullptr;
    int idx = -1;
    for (int i = 0; i < 4; ++i) if (REC_WIDTHS[i] == bucket) idx = i;
    if (idx < 0 || !h->rec[idx]) return nullptr;
    RgbaImage img;
    if (!lockBitmap(env, bitmap, &img)) return nullptr;
    auto t0 = std::chrono::steady_clock::now();
    LOGI("rec start bucket=%d %dx%d", bucket, img.w, img.h);
    int T = bucket / 8;
    std::vector<uint16_t> in, out(static_cast<size_t>(T) * REC_CLASSES);
    fillRecInput(img, bucket, &in);
    const uint32_t inDims[4] = {1, REC_HEIGHT, static_cast<uint32_t>(bucket), 3};
    const uint32_t outDims[3] = {1, static_cast<uint32_t>(T), REC_CLASSES};
    const uint32_t recInIds[4] = {647, 1185, 1723, 2261};
    const uint32_t recOutIds[4] = {1184, 1722, 2260, 2798};
    if (!executeGraph(h, h->rec[idx], recInIds[idx], "x", inDims, 4, in, recOutIds[idx], "fetch_name_0", outDims, 3, out)) return nullptr;
    auto t1 = std::chrono::steady_clock::now();
    LOGI("rec done bucket=%d %lld ms", bucket, static_cast<long long>(std::chrono::duration_cast<std::chrono::milliseconds>(t1 - t0).count()));
    jfloatArray result = env->NewFloatArray(T * 2);
    if (!result) return nullptr;
    std::vector<float> vals(T * 2);
    for (int t = 0; t < T; ++t) {
        const uint16_t* row = out.data() + static_cast<size_t>(t) * REC_CLASSES;
        int best = 0;
        float bestP = h2f(row[0]);
        for (int c = 1; c < REC_CLASSES; ++c) {
            float p = h2f(row[c]);
            if (p > bestP) { bestP = p; best = c; }
        }
        vals[t * 2] = static_cast<float>(best);
        vals[t * 2 + 1] = bestP;
    }
    env->SetFloatArrayRegion(result, 0, static_cast<jsize>(vals.size()), vals.data());
    return result;
}

// 直接向 QNN 查询本机 HTP 架构。只需要架构无关的 libQnnHtp.so，
// 不需要 flavor 专属的 Stub/Skel，所以查询本身不会因为装错版本而崩。
// 返回 {arch, socModel}；查不到返回 null。
extern "C" JNIEXPORT jintArray JNICALL
Java_io_github_minortex_floatpick_ocr_QnnOcrNative_nativeHtpInfo(JNIEnv* env, jclass) {
    void* htpLib = dlopen("libQnnHtp.so", RTLD_NOW | RTLD_LOCAL);
    if (htpLib == nullptr) {
        LOGE("nativeHtpInfo: dlopen libQnnHtp.so failed: %s", dlerror());
        return nullptr;
    }
    auto getProviders = reinterpret_cast<Qnn_ErrorHandle_t (*)(const QnnInterface_t***, uint32_t*)>(
            dlsym(htpLib, "QnnInterface_getProviders"));
    if (getProviders == nullptr) {
        LOGE("nativeHtpInfo: dlsym QnnInterface_getProviders failed: %s", dlerror());
        dlclose(htpLib);
        return nullptr;
    }

    const QnnInterface_t** providers = nullptr;
    uint32_t count = 0;
    if (getProviders(&providers, &count) != QNN_SUCCESS || count == 0 || providers == nullptr) {
        LOGE("nativeHtpInfo: QnnInterface_getProviders failed");
        dlclose(htpLib);
        return nullptr;
    }
    const QnnInterface_t* qnn = providers[0];
    if (qnn->QNN_INTERFACE_VER_NAME.deviceGetPlatformInfo == nullptr) {
        LOGE("nativeHtpInfo: deviceGetPlatformInfo not available");
        dlclose(htpLib);
        return nullptr;
    }

    const QnnDevice_PlatformInfo_t* info = nullptr;
    Qnn_ErrorHandle_t err = qnn->QNN_INTERFACE_VER_NAME.deviceGetPlatformInfo(nullptr, &info);
    if (err != QNN_SUCCESS || info == nullptr) {
        LOGE("nativeHtpInfo: deviceGetPlatformInfo failed: %lld", static_cast<long long>(err));
        dlclose(htpLib);
        return nullptr;
    }

    int arch = -1;
    int socModel = -1;
    if (info->version == QNN_DEVICE_PLATFORM_INFO_VERSION_1) {
        auto& v1 = info->v1;
        for (uint32_t i = 0; i < v1.numHwDevices; ++i) {
            auto& hw = v1.hwDevices[i];
            if (hw.version != QNN_DEVICE_HARDWARE_DEVICE_INFO_VERSION_1) continue;
            auto* ext = reinterpret_cast<QnnHtpDevice_DeviceInfoExtension_t*>(hw.v1.deviceInfoExtension);
            if (ext == nullptr || ext->devType != QNN_HTP_DEVICE_TYPE_ON_CHIP) continue;
            arch = static_cast<int>(ext->onChipDevice.arch);
            socModel = static_cast<int>(ext->onChipDevice.socModel);
            break;
        }
    }

    if (qnn->QNN_INTERFACE_VER_NAME.deviceFreePlatformInfo != nullptr) {
        qnn->QNN_INTERFACE_VER_NAME.deviceFreePlatformInfo(nullptr, info);
    }
    dlclose(htpLib);

    LOGI("nativeHtpInfo: arch=%d socModel=%d", arch, socModel);
    jintArray out = env->NewIntArray(2);
    if (out == nullptr) return nullptr;
    const jint vals[2] = {arch, socModel};
    env->SetIntArrayRegion(out, 0, 2, vals);
    return out;
}
