//
// Created by XiaoFeng on 2021/6/29.
//

#include <jni.h>
#include <js_native_api.h>
#include <cstdint>
#include <cstring>
#include <map>
#include <mutex>
#include <set>
#include <string>
#include "HummerJNI.h"
#include "JSUtils.h"
#include "JSException.h"
#include "JSRecycler.h"

static NAPIValue invoke(NAPIEnv globalEnv, NAPICallbackInfo info) {
    size_t argc;
    napi_get_cb_info(globalEnv, info, &argc, nullptr, nullptr, nullptr);
    NAPIValue argv[argc];
    void *data;
    napi_get_cb_info(globalEnv, info, &argc, argv, nullptr, &data);
    int32_t callbackId = (int32_t) (size_t) data;

    JNIEnv* env = JNI_GetEnv();
    jobjectArray params = nullptr;
    if (argc > 0) {
        params = env->NewObjectArray(argc, JSUtils::objectCls, nullptr);
        for (int i = 0; i < argc; i++) {
            jobject p = JSUtils::JsValueToJavaObject(globalEnv, argv[i]);
            env->SetObjectArrayElement(params, i, p);
            env->DeleteLocalRef(p);
        }
    }

    int64_t ctxPtr = JSUtils::toJsContextPtr(globalEnv);
    jobject ret = env->CallStaticObjectMethod(JSUtils::jsEngineCls, JSUtils::callJavaCallbackMethodID, ctxPtr, callbackId, params);

    env->DeleteLocalRef(params);
    JNI_DetachEnv();
    return JSUtils::JavaObjectToJsValue(globalEnv, ret);
}

// 单线程共用
thread_local NAPIRuntime runtime;
thread_local int ctxCount = 0;

// 当前仍然有效的 runtime 句柄集合。
//
// runtime 属于执行线程（thread_local），在最后一个上下文销毁（ctxCount 归零）时由
// NAPIFreeRuntime 释放，之后宿主手里的句柄就失效了。看门狗线程拿不到 thread_local
// 的 runtime，只能先由 JS 线程通过 runtimeHandle() 取到句柄；为避免它在 runtime 释放后
// 误用（跨线程访问已释放内存），requestInterrupt/clearInterrupt 都在锁内确认句柄仍在
// 集合里才调用，且释放时先从集合摘除再 free，调用期间持锁保证不会和释放并发。
static std::mutex runtimeHandlesMutex;
static std::set<NAPIRuntime> runtimeHandles;

// ---- 原生 ES 模块加载（ADR-0047 C2）----
//
// C 侧只认两个宿主回调：规范化模块名、按名取源码。这里把它们转给 Java 的
// JSEngine.ModuleResolver；模块表也可以由宿主用 setModuleSource 一次性预置，避免每次
// import 都过 JNI。回调都在 JS 线程的求值过程中同步调用，所以 lastSource 只保留一份，
// 加载器拿到 const char* 后立即编译，不会跨调用使用。
struct ModuleResolverEntry {
    jobject resolver; // JSEngine.ModuleResolver 的全局引用
    std::string lastSource; // 供 NAPIModuleLoadFunc 返回的缓冲区
};

static std::mutex moduleResolversMutex;
static std::map<jlong, ModuleResolverEntry *> moduleResolvers;

// 按 NAPIEnv 找到对应上下文的 resolver。返回的指针只在同一次求值内有效：
// 销毁上下文也在 JS 线程，二者不会并发。
static ModuleResolverEntry *findModuleResolver(NAPIEnv env) {
    if (env == nullptr) {
        return nullptr;
    }
    jlong key = JSUtils::toJsContextPtr(env);
    std::lock_guard<std::mutex> lock(moduleResolversMutex);
    auto iter = moduleResolvers.find(key);
    return iter == moduleResolvers.end() ? nullptr : iter->second;
}

static jmethodID resolveModuleMethod(JNIEnv *env, jobject resolver, const char *name,
                                     const char *signature) {
    jclass cls = env->GetObjectClass(resolver);
    jmethodID method = env->GetMethodID(cls, name, signature);
    env->DeleteLocalRef(cls);
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return nullptr;
    }
    return method;
}

extern "C" {
// 规范化：把 Java 返回的字符串复制到 C 侧缓冲区，生命周期问题留在 C 侧解决。
static NAPICommonStatus jniModuleNormalize(void *opaque, NAPIEnv env, const char *baseName,
                                           const char *moduleName, char *out, size_t outCapacity,
                                           size_t *outLength) {
    (void) opaque;
    ModuleResolverEntry *entry = findModuleResolver(env);
    if (entry == nullptr || out == nullptr || outCapacity == 0 || outLength == nullptr) {
        return NAPICommonInvalidArg;
    }
    JNIEnv *jenv = JNI_GetEnv();
    jmethodID method = resolveModuleMethod(
            jenv, entry->resolver, "normalize",
            "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;");
    if (method == nullptr) {
        JNI_DetachEnv();
        return NAPICommonInvalidArg;
    }
    jstring jBase = baseName ? jenv->NewStringUTF(baseName) : nullptr;
    jstring jName = moduleName ? jenv->NewStringUTF(moduleName) : nullptr;
    auto result = reinterpret_cast<jstring>(jenv->CallObjectMethod(entry->resolver, method, jBase, jName));
    NAPICommonStatus status = NAPICommonInvalidArg;
    if (!jenv->ExceptionCheck() && result != nullptr) {
        const char *utf = jenv->GetStringUTFChars(result, nullptr);
        if (utf != nullptr) {
            size_t len = strlen(utf);
            if (len < outCapacity) {
                memcpy(out, utf, len);
                out[len] = '\0';
                *outLength = len;
                status = NAPICommonOK;
            }
            jenv->ReleaseStringUTFChars(result, utf);
        }
    } else if (jenv->ExceptionCheck()) {
        // Java 回调抛异常：清掉，按“无法解析”失败，不把 JNI 异常带进 QuickJS。
        jenv->ExceptionClear();
    }
    if (jBase != nullptr) jenv->DeleteLocalRef(jBase);
    if (jName != nullptr) jenv->DeleteLocalRef(jName);
    if (result != nullptr) jenv->DeleteLocalRef(result);
    JNI_DetachEnv();
    return status;
}

// 取源码：Java 返回的 UTF-8 字符串复制进 entry->lastSource，
// 加载器会在本次回调返回后立即 JS_Eval，不会跨调用使用该指针。
static NAPICommonStatus jniModuleLoad(void *opaque, NAPIEnv env, const char *moduleName,
                                      const char **source, size_t *sourceLen) {
    (void) opaque;
    ModuleResolverEntry *entry = findModuleResolver(env);
    if (entry == nullptr || source == nullptr || sourceLen == nullptr) {
        return NAPICommonInvalidArg;
    }
    JNIEnv *jenv = JNI_GetEnv();
    jmethodID method = resolveModuleMethod(jenv, entry->resolver, "load", "(Ljava/lang/String;)Ljava/lang/String;");
    if (method == nullptr) {
        JNI_DetachEnv();
        return NAPICommonInvalidArg;
    }
    jstring jName = moduleName ? jenv->NewStringUTF(moduleName) : nullptr;
    auto result = reinterpret_cast<jstring>(jenv->CallObjectMethod(entry->resolver, method, jName));
    NAPICommonStatus status = NAPICommonInvalidArg;
    if (!jenv->ExceptionCheck() && result != nullptr) {
        const char *utf = jenv->GetStringUTFChars(result, nullptr);
        if (utf != nullptr) {
            entry->lastSource.assign(utf);
            jenv->ReleaseStringUTFChars(result, utf);
            *source = entry->lastSource.c_str();
            *sourceLen = entry->lastSource.size();
            status = NAPICommonOK;
        }
    } else if (jenv->ExceptionCheck()) {
        jenv->ExceptionClear();
    }
    if (jName != nullptr) jenv->DeleteLocalRef(jName);
    if (result != nullptr) jenv->DeleteLocalRef(result);
    JNI_DetachEnv();
    return status;
}
} // extern "C"

extern "C"
JNIEXPORT jlong JNICALL
Java_com_didi_hummer_core_engine_napi_jni_JSEngine_createJSContext(JNIEnv *env, jclass clazz) {
    if (ctxCount == 0) {
        if (NAPICreateRuntime(&runtime) == NAPIErrorOK) {
            std::lock_guard<std::mutex> lock(runtimeHandlesMutex);
            runtimeHandles.insert(runtime);
        }
    }
    NAPIEnv globalEnv;
    NAPICreateEnv(&globalEnv, runtime);

    NAPIHandleScope handleScope;
    napi_open_handle_scope(globalEnv, &handleScope);

    JSRecycler::registerClass(globalEnv);

    int64_t ctxPtr = JSUtils::toJsContextPtr(globalEnv);
    JSUtils::addHandleScope(ctxPtr, handleScope);

    ctxCount++;
    return ctxPtr;
}

extern "C"
JNIEXPORT void JNICALL
Java_com_didi_hummer_core_engine_napi_jni_JSEngine_destroyJSContext(JNIEnv *env, jclass clazz, jlong js_context) {
    // 先释放该上下文的模块 resolver 全局引用，避免销毁后泄漏。
    {
        std::lock_guard<std::mutex> lock(moduleResolversMutex);
        auto iter = moduleResolvers.find(js_context);
        if (iter != moduleResolvers.end()) {
            env->DeleteGlobalRef(iter->second->resolver);
            delete iter->second;
            moduleResolvers.erase(iter);
        }
    }

    auto globalEnv = JSUtils::toJsContext(js_context);
    JSUtils::removeJSContext(js_context);

    if (!globalEnv) {
        return;
    }

    NAPIHandleScope handleScope = JSUtils::getHandleScope(js_context);
    if (handleScope != nullptr) {
        napi_close_handle_scope(globalEnv, handleScope);
        JSUtils::removeHandleScope(js_context);
    }

    NAPIFreeEnv(globalEnv);

    if (ctxCount > 0) {
        ctxCount--;
        if (ctxCount == 0) {
            // 先摘除句柄再释放：并发的 requestInterrupt/clearInterrupt 要么在释放前
            // 完成调用，要么看到句柄已失效而直接返回。
            {
                std::lock_guard<std::mutex> lock(runtimeHandlesMutex);
                runtimeHandles.erase(runtime);
            }
            NAPIFreeRuntime(runtime);
            // 置空，runtimeHandle() 之后返回 0
            runtime = nullptr;
        }
    }
}

extern "C"
JNIEXPORT jobject JNICALL
Java_com_didi_hummer_core_engine_napi_jni_JSEngine_evaluateJavaScript(JNIEnv *env, jclass clazz, jlong js_context, jstring script, jstring scriptId) {
    auto globalEnv = JSUtils::toJsContext(js_context);
    const char *charScript = env->GetStringUTFChars(script, nullptr);
    const char *charScriptId = env->GetStringUTFChars(scriptId, nullptr);

    NAPIValue result;
    auto status = NAPIRunScript(globalEnv, charScript, charScriptId, &result);
    LOGD("eval status: %d", status);

    env->ReleaseStringUTFChars(script, charScript);
    env->ReleaseStringUTFChars(script, charScriptId);

    if (status == NAPIExceptionPendingException) {
        reportExceptionIfNeed(globalEnv);
        jstring msg = env->NewStringUTF("JavaScript evaluate exception");
        jobject obj = env->NewObject(JSUtils::jsExceptionCls, JSUtils::jsExceptionInitMethodID, msg);
        env->DeleteLocalRef(msg);
        return obj;
    }

    return JSUtils::JsValueToJavaObject(globalEnv, result, true);
}

extern "C"
JNIEXPORT jbyteArray JNICALL
Java_com_didi_hummer_core_engine_napi_jni_JSEngine_compileJavaScript(JNIEnv *env, jclass clazz, jlong js_context, jstring script, jstring scriptId) {
    auto globalEnv = JSUtils::toJsContext(js_context);
    const char *charScript = env->GetStringUTFChars(script, nullptr);
    const char *charScriptId = env->GetStringUTFChars(scriptId, nullptr);

    const uint8_t *byteBuffer;
    size_t bufferSize;
    auto status = NAPICompileToByteBuffer(globalEnv, charScript, charScriptId, &byteBuffer, &bufferSize);
    LOGD("compile bytecode status: %d", status);

    env->ReleaseStringUTFChars(script, charScript);
    env->ReleaseStringUTFChars(script, charScriptId);

    if (status == NAPIExceptionPendingException) {
        reportExceptionIfNeed(globalEnv);
        return nullptr;
    }

    jbyteArray ret = env->NewByteArray((jsize) bufferSize);
    env->SetByteArrayRegion(ret, 0, (jsize) bufferSize, reinterpret_cast<const jbyte*>(byteBuffer));
    NAPIFreeByteBuffer(globalEnv, byteBuffer);

    return ret;
}

extern "C"
JNIEXPORT jobject JNICALL
Java_com_didi_hummer_core_engine_napi_jni_JSEngine_evaluateBytecode(JNIEnv *env, jclass clazz, jlong js_context, jbyteArray bytecode) {
    auto globalEnv = JSUtils::toJsContext(js_context);

    jsize bufferSize = env->GetArrayLength(bytecode);
    auto *byteBuffer = (jbyte *) malloc(sizeof(jbyte) * bufferSize);
    memset(byteBuffer, 0, sizeof(jbyte) * bufferSize);

    env->GetByteArrayRegion(bytecode, 0, bufferSize, byteBuffer);

    NAPIValue result;
    auto status = NAPIRunByteBuffer(globalEnv, (uint8_t *) byteBuffer, bufferSize, &result);
    LOGD("run bytecode status: %d", status);

    free(byteBuffer);

    if (status == NAPIExceptionPendingException) {
        reportExceptionIfNeed(globalEnv);
        jstring msg = env->NewStringUTF("JavaScript evaluate exception");
        jobject obj = env->NewObject(JSUtils::jsExceptionCls, JSUtils::jsExceptionInitMethodID, msg);
        env->DeleteLocalRef(msg);
        return obj;
    }

    return JSUtils::JsValueToJavaObject(globalEnv, result, true);
}

// ---- 原生 ES 模块加载（ADR-0047 C2 / T53 下一轮）----

extern "C"
JNIEXPORT jobject JNICALL
Java_com_didi_hummer_core_engine_napi_jni_JSEngine_evaluateModule(JNIEnv *env, jclass clazz, jlong js_context,
                                                                  jstring script, jstring scriptId) {
    auto globalEnv = JSUtils::toJsContext(js_context);
    if (globalEnv == nullptr || script == nullptr) {
        return nullptr;
    }
    const char *charScript = env->GetStringUTFChars(script, nullptr);
    const char *charScriptId = scriptId ? env->GetStringUTFChars(scriptId, nullptr) : "";

    NAPIValue result;
    auto status = NAPIRunModule(globalEnv, charScript, charScriptId, &result);
    LOGD("eval module status: %d", status);

    env->ReleaseStringUTFChars(script, charScript);
    if (scriptId && charScriptId) {
        env->ReleaseStringUTFChars(scriptId, charScriptId);
    }

    if (status == NAPIExceptionPendingException) {
        reportExceptionIfNeed(globalEnv);
        jstring msg = env->NewStringUTF("JavaScript module evaluate exception");
        jobject obj = env->NewObject(JSUtils::jsExceptionCls, JSUtils::jsExceptionInitMethodID, msg);
        env->DeleteLocalRef(msg);
        return obj;
    }

    return JSUtils::JsValueToJavaObject(globalEnv, result, true);
}

extern "C"
JNIEXPORT void JNICALL
Java_com_didi_hummer_core_engine_napi_jni_JSEngine_setModuleSource(JNIEnv *env, jclass clazz, jlong js_context,
                                                                  jstring moduleName, jstring source) {
    auto globalEnv = JSUtils::toJsContext(js_context);
    if (globalEnv == nullptr || runtime == nullptr || moduleName == nullptr) {
        return;
    }
    const char *name = env->GetStringUTFChars(moduleName, nullptr);
    const char *text = source ? env->GetStringUTFChars(source, nullptr) : "";
    if (name != nullptr && text != nullptr) {
        NAPISetModuleSource(runtime, name, text, strlen(text));
    }
    if (name != nullptr) {
        env->ReleaseStringUTFChars(moduleName, name);
    }
    if (source && text != nullptr) {
        env->ReleaseStringUTFChars(source, text);
    }
}

extern "C"
JNIEXPORT void JNICALL
Java_com_didi_hummer_core_engine_napi_jni_JSEngine_clearModuleSources(JNIEnv *env, jclass clazz, jlong js_context) {
    if (JSUtils::toJsContext(js_context) == nullptr || runtime == nullptr) {
        return;
    }
    NAPIClearModuleSources(runtime);
}

extern "C"
JNIEXPORT void JNICALL
Java_com_didi_hummer_core_engine_napi_jni_JSEngine_setModuleResolver(JNIEnv *env, jclass clazz, jlong js_context,
                                                                     jobject resolver) {
    if (JSUtils::toJsContext(js_context) == nullptr || runtime == nullptr) {
        return;
    }
    {
        std::lock_guard<std::mutex> lock(moduleResolversMutex);
        auto iter = moduleResolvers.find(js_context);
        if (iter != moduleResolvers.end()) {
            env->DeleteGlobalRef(iter->second->resolver);
            delete iter->second;
            moduleResolvers.erase(iter);
        }
        if (resolver != nullptr) {
            auto *entry = new ModuleResolverEntry();
            entry->resolver = env->NewGlobalRef(resolver);
            moduleResolvers[js_context] = entry;
        }
    }
    // resolver 为空时只保留预置模块表（loader 仍会在表里查）。
    NAPISetModuleLoader(runtime, resolver ? jniModuleNormalize : nullptr,
                        resolver ? jniModuleLoad : nullptr, nullptr);
}

extern "C"
JNIEXPORT void JNICALL
Java_com_didi_hummer_core_engine_napi_jni_JSEngine_setProperty(JNIEnv *env, jclass clazz, jlong js_context, jlong js_object, jstring key, jobject value) {
    auto globalEnv = JSUtils::toJsContext(js_context);

    NAPIHandleScope handleScope;
    napi_open_handle_scope(globalEnv, &handleScope);

    auto object = JSUtils::toJsValue(globalEnv, js_object);
    // 如果object为空，说明是全局Context下的属性
    if (object == nullptr) {
        object = JSUtils::createJsGlobal(globalEnv);
    }

    const char *cKey = env->GetStringUTFChars(key, nullptr);
    LOGD("setProperty, key = %s", cKey);

    napi_set_named_property(globalEnv, object, cKey, JSUtils::JavaObjectToJsValue(globalEnv, value));

    env->ReleaseStringUTFChars(key, cKey);
    napi_close_handle_scope(globalEnv, handleScope);
}

extern "C"
JNIEXPORT jobject JNICALL
Java_com_didi_hummer_core_engine_napi_jni_JSEngine_getProperty(JNIEnv *env, jclass clazz, jlong js_context, jlong js_object, jstring key) {
    auto globalEnv = JSUtils::toJsContext(js_context);

    NAPIHandleScope handleScope;
    napi_open_handle_scope(globalEnv, &handleScope);

    auto object = JSUtils::toJsValue(globalEnv, js_object);
    // 如果object为空，说明是全局Context下的属性
    if (object == nullptr) {
        object = JSUtils::createJsGlobal(globalEnv);
    }

    const char *cKey = env->GetStringUTFChars(key, nullptr);
    LOGD("getProperty, key = %s", cKey);

    NAPIValue ret;
    auto status = napi_get_named_property(globalEnv, object, cKey, &ret);
    if (status != NAPIExceptionOK) {
        napi_close_handle_scope(globalEnv, handleScope);
        return nullptr;
    }

    env->ReleaseStringUTFChars(key, cKey);
    jobject r = JSUtils::JsValueToJavaObject(globalEnv, ret, true);

    napi_close_handle_scope(globalEnv, handleScope);
    return r;
}

extern "C"
JNIEXPORT jboolean JNICALL
Java_com_didi_hummer_core_engine_napi_jni_JSEngine_delProperty(JNIEnv *env, jclass clazz, jlong js_context, jlong js_object, jstring key) {
    auto globalEnv = JSUtils::toJsContext(js_context);

    NAPIHandleScope handleScope;
    napi_open_handle_scope(globalEnv, &handleScope);

    auto object = JSUtils::toJsValue(globalEnv, js_object);
    // 如果object为空，说明是全局Context下的属性
    if (object == nullptr) {
        object = JSUtils::createJsGlobal(globalEnv);
    }

    const char *cKey = env->GetStringUTFChars(key, nullptr);
    NAPIValue jsKey;
    auto status = napi_create_string_utf8(globalEnv, cKey, &jsKey);
    if (status != NAPIExceptionOK) {
        env->ReleaseStringUTFChars(key, cKey);
        napi_close_handle_scope(globalEnv, handleScope);
        return false;
    }

    bool ret;
    napi_delete_property(globalEnv, object, jsKey, &ret);

    env->ReleaseStringUTFChars(key, cKey);
    napi_close_handle_scope(globalEnv, handleScope);
    return ret;
}

extern "C"
JNIEXPORT void JNICALL
Java_com_didi_hummer_core_engine_napi_jni_JSEngine_registerFunction(JNIEnv *env, jclass clazz, jlong js_context, jlong js_object, jstring func_name, jint func_id) {
    auto globalEnv = JSUtils::toJsContext(js_context);

    NAPIHandleScope handleScope;
    napi_open_handle_scope(globalEnv, &handleScope);

    auto object = JSUtils::toJsValue(globalEnv, js_object);
    // 如果object为空，说明是全局Context下的属性
    if (object == nullptr) {
        object = JSUtils::createJsGlobal(globalEnv);
    }

    auto funcName = env->GetStringUTFChars(func_name, nullptr);
    NAPIValue func;
    napi_create_function(globalEnv, funcName, invoke, (void *) func_id, &func);
    napi_set_named_property(globalEnv, object, funcName, func);
    env->ReleaseStringUTFChars(func_name, funcName);
    napi_close_handle_scope(globalEnv, handleScope);
}

extern "C"
JNIEXPORT jobject JNICALL
Java_com_didi_hummer_core_engine_napi_jni_JSEngine_callFunction(JNIEnv *env, jclass clazz, jlong js_context, jlong thisObj, jlong funcObj, jobjectArray params) {
    auto globalEnv = JSUtils::toJsContext(js_context);

    NAPIHandleScope handleScope;
    napi_open_handle_scope(globalEnv, &handleScope);

    NAPIValue jsThisObj = JSUtils::toJsValue(globalEnv, thisObj);
    NAPIValue jsFuncObj = JSUtils::toJsValue(globalEnv, funcObj);
    auto paramsCount = static_cast<int>(env->GetArrayLength(params));
    LOGD("JSFunctionCall, paramsCount = %d", paramsCount);

    if (jsFuncObj == nullptr) {
        return nullptr;
    }

    auto values = new NAPIValue[paramsCount];
    for (int i = 0; i < paramsCount; i++) {
        jobject obj = env->GetObjectArrayElement(params, i);
        values[i] = JSUtils::JavaObjectToJsValue(globalEnv, obj);
        env->DeleteLocalRef(obj);
    }

    if (jsThisObj == nullptr) {
        jsThisObj = JSUtils::createJsUndefined(globalEnv);
    }

    LOGD("JSFunctionCall, >> before call function");
    NAPIValue result;
    auto status = napi_call_function(globalEnv, jsThisObj, jsFuncObj, paramsCount, values, &result);
    LOGD("JSFunctionCall, << after call function");
    if (status == NAPIExceptionPendingException) {
        reportExceptionIfNeed(globalEnv);
        napi_close_handle_scope(globalEnv, handleScope);
        return nullptr;
    }

    jobject r = JSUtils::JsValueToJavaObject(globalEnv, result, true);
    napi_close_handle_scope(globalEnv, handleScope);
    return r;
}

extern "C"
JNIEXPORT jboolean JNICALL
Java_com_didi_hummer_core_engine_napi_jni_JSEngine_isJSContextValid(JNIEnv *env, jclass clazz, jlong js_context) {
    auto globalEnv = JSUtils::toJsContext(js_context);
    return static_cast<jboolean>(globalEnv != nullptr);
}

extern "C"
JNIEXPORT jboolean JNICALL
Java_com_didi_hummer_core_engine_napi_jni_JSEngine_isJSValueValid(JNIEnv *env, jclass clazz, jlong js_context, jlong js_value) {
    auto globalEnv = JSUtils::toJsContext(js_context);
    if (globalEnv == nullptr) {
        return false;
    }
    auto valueRef = JSUtils::toJsValueRef(js_value);
    return JSUtils::isJSValueValid(globalEnv, valueRef);
}

extern "C"
JNIEXPORT jboolean JNICALL
Java_com_didi_hummer_core_engine_napi_jni_JSEngine_isJSValueEqual(JNIEnv *env, jclass clazz, jlong js_context, jlong js_value_l, jlong js_value_r) {
    auto globalEnv = JSUtils::toJsContext(js_context);
    if (globalEnv == nullptr) {
        return false;
    }
    auto valueRefLeft = JSUtils::toJsValueRef(js_value_l);
    auto valueRefRight = JSUtils::toJsValueRef(js_value_r);
    return JSUtils::isJSValueEqual(globalEnv, valueRefLeft, valueRefRight);
}

extern "C"
JNIEXPORT void JNICALL
Java_com_didi_hummer_core_engine_napi_jni_JSEngine_protect(JNIEnv *env, jclass clazz, jlong js_context, jlong js_value) {
    auto globalEnv = JSUtils::toJsContext(js_context);
    if (globalEnv == nullptr) {
        return;
    }
    auto valueRef = JSUtils::toJsValueRef(js_value);
    // 可能由 Java 在 Handler 等非 JS 调用栈里调用：自己开临时 handle scope，
    // 否则 napi_reference_ref 里 clearWeak/setWeak 的句柄会挂到上下文生命期的外层 scope 上。
    NAPIHandleScope handleScope;
    napi_open_handle_scope(globalEnv, &handleScope);
    napi_reference_ref(globalEnv, valueRef, nullptr);
    napi_close_handle_scope(globalEnv, handleScope);
}


extern "C"
JNIEXPORT void JNICALL
Java_com_didi_hummer_core_engine_napi_jni_JSEngine_unprotect(JNIEnv *env, jclass clazz, jlong js_context, jlong js_value) {
    auto globalEnv = JSUtils::toJsContext(js_context);
    if (globalEnv == nullptr) {
        return;
    }
    auto valueRef = JSUtils::toJsValueRef(js_value);
    // T60：定时器到期后由 Java Handler 调用 release/unprotect，不在 JS 调用栈里。
    // 不自己开临时 handle scope 时，napi_reference_unref 计数归零走到 setWeak 时
    // napi_get_property/napi_create_external 创建的句柄会挂到上下文外层 scope，
    // 每个触发过的定时器漏一个 External JS 对象直到页面销毁。这里用完立即关闭。
    NAPIHandleScope handleScope;
    napi_open_handle_scope(globalEnv, &handleScope);
    napi_reference_unref(globalEnv, valueRef, nullptr);
    napi_close_handle_scope(globalEnv, handleScope);
}

// 以下六个是 T58 新增的中断、内存上限与 GC 接口，用于宿主的看门狗：
// - runtimeHandle/setMemoryLimit/queryAndClearMemoryLimitExceeded/collectGarbage 必须在 JS 线程调用
//   （runtime 是 thread_local，且 QuickJS 的 runtime 不做跨线程同步）；
// - requestInterrupt/clearInterrupt 可从任意线程调用，句柄 0 或已失效时什么都不做。

extern "C"
JNIEXPORT jlong JNICALL
Java_com_didi_hummer_core_engine_napi_jni_JSEngine_runtimeHandle(JNIEnv *env, jclass clazz) {
    // 只能在 JS 线程调用；没有 runtime 时返回 0
    return reinterpret_cast<jlong>(runtime);
}

extern "C"
JNIEXPORT void JNICALL
Java_com_didi_hummer_core_engine_napi_jni_JSEngine_requestInterrupt(JNIEnv *env, jclass clazz, jlong handle) {
    if (handle == 0) {
        return;
    }
    auto target = reinterpret_cast<NAPIRuntime>(handle);
    // 持锁调用：保证 runtime 不会在调用中途被释放
    std::lock_guard<std::mutex> lock(runtimeHandlesMutex);
    if (runtimeHandles.find(target) == runtimeHandles.end()) {
        // runtime 已释放，句柄失效；宿主晚到的中断请求直接丢弃
        LOGD("requestInterrupt: stale runtime handle");
        return;
    }
    NAPIRequestInterrupt(target);
}

extern "C"
JNIEXPORT void JNICALL
Java_com_didi_hummer_core_engine_napi_jni_JSEngine_clearInterrupt(JNIEnv *env, jclass clazz, jlong handle) {
    if (handle == 0) {
        return;
    }
    auto target = reinterpret_cast<NAPIRuntime>(handle);
    std::lock_guard<std::mutex> lock(runtimeHandlesMutex);
    if (runtimeHandles.find(target) == runtimeHandles.end()) {
        LOGD("clearInterrupt: stale runtime handle");
        return;
    }
    NAPIClearInterrupt(target);
}

extern "C"
JNIEXPORT void JNICALL
Java_com_didi_hummer_core_engine_napi_jni_JSEngine_setMemoryLimit(JNIEnv *env, jclass clazz, jlong bytes) {
    // 只能在 JS 线程调用，作用于当前线程的 runtime（一个进程内所有上下文共用）
    if (runtime == nullptr) {
        return;
    }
    // 负数表示不限制。32 位 ABI 上 size_t 只有 32 位，bytes 超出 SIZE_MAX 时
    // 按 SIZE_MAX 处理（QuickJS 视作不限制），不截断成一个意外的小额度。
    size_t limit = static_cast<size_t>(-1);
    if (bytes >= 0) {
        unsigned long long requested = static_cast<unsigned long long>(bytes);
        limit = requested > static_cast<unsigned long long>(SIZE_MAX)
                        ? static_cast<size_t>(-1)
                        : static_cast<size_t>(requested);
    }
    NAPISetRuntimeMemoryLimit(runtime, limit);
}

extern "C"
JNIEXPORT jboolean JNICALL
Java_com_didi_hummer_core_engine_napi_jni_JSEngine_queryAndClearMemoryLimitExceeded(JNIEnv *env, jclass clazz) {
    // 只能在 JS 线程调用。返回 true 表示自上次查询以来触发过内存上限，并把标志清零。
    if (runtime == nullptr) {
        return JNI_FALSE;
    }
    bool exceeded = false;
    NAPIQueryAndClearMemoryLimitExceeded(runtime, &exceeded);
    return exceeded ? JNI_TRUE : JNI_FALSE;
}

extern "C"
JNIEXPORT void JNICALL
Java_com_didi_hummer_core_engine_napi_jni_JSEngine_collectGarbage(JNIEnv *env, jclass clazz, jlong handle) {
    // 只能在 JS 线程调用。持锁确认句柄仍有效，避免 runtime 已释放时访问野指针。
    if (handle == 0) {
        return;
    }
    auto target = reinterpret_cast<NAPIRuntime>(handle);
    std::lock_guard<std::mutex> lock(runtimeHandlesMutex);
    if (runtimeHandles.find(target) == runtimeHandles.end()) {
        LOGD("collectGarbage: stale runtime handle");
        return;
    }
    NAPICollectGarbage(target);
}

extern "C"
JNIEXPORT jlongArray JNICALL
Java_com_didi_hummer_core_engine_napi_jni_JSEngine_memoryUsage(JNIEnv *env, jclass clazz) {
    // 只能在 JS 线程调用（T60 r39 调试用）：返回 NAPI_MEMORY_* 顺序的 QuickJS 堆分项；没有 runtime 时返回 null。
    if (runtime == nullptr) {
        return nullptr;
    }
    int64_t values[NAPI_MEMORY_USAGE_COUNT] = {0};
    if (NAPIGetMemoryUsage(runtime, values, NAPI_MEMORY_USAGE_COUNT) != NAPICommonOK) {
        return nullptr;
    }
    jlongArray result = env->NewLongArray(NAPI_MEMORY_USAGE_COUNT);
    if (result == nullptr) {
        return nullptr;
    }
    jlong buffer[NAPI_MEMORY_USAGE_COUNT];
    for (int i = 0; i < NAPI_MEMORY_USAGE_COUNT; i++) {
        buffer[i] = static_cast<jlong>(values[i]);
    }
    env->SetLongArrayRegion(result, 0, NAPI_MEMORY_USAGE_COUNT, buffer);
    return result;
}
