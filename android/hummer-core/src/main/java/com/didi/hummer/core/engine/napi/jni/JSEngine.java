package com.didi.hummer.core.engine.napi.jni;

import com.didi.hummer.core.engine.base.ICallback;
import com.didi.hummer.core.engine.base.IRecycler;
import com.didi.hummer.core.util.HMGsonUtil;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Created by XiaoFeng on 2021/6/29.
 */
public class JSEngine {

    /**
     * 按每个ICallback的hashCode作为Map的key，所以一个上下文中可以注册多个ICallback
     */
    private static final Map<Long, Map<Integer, ICallback>> callbackMaps = new ConcurrentHashMap<>();
    /**
     * 按context作为Map的key，所以一个上下文中只能有一个IRecycler
     */
    private static final Map<Long, IRecycler> recyclerMap = new ConcurrentHashMap<>();

    public static String toJsonString(Object object) {
        return HMGsonUtil.toJson(object);
    }

    private static Object callJavaCallback(long context, int callbackId, Object... params) {
        Map<Integer, ICallback> map = callbackMaps.get(context);
        if (map == null) {
            return null;
        }
        ICallback callback = map.get(callbackId);
        if (callback == null) {
            return null;
        }
        return callback.call(params);
    }

    private static void callJavaRecycler(long context, long objId) {
        IRecycler recycler = recyclerMap.get(context);
        if (recycler == null) {
            return;
        }
        recycler.onRecycle(objId);
    }

    public static void registerJSCallback(long context, long object, String funcName, ICallback callback) {
        int callbackId = callback.hashCode();
        registerFunction(context, object, funcName, callbackId);

        Map<Integer, ICallback> map = callbackMaps.get(context);
        if (map == null) {
            map = new HashMap<>();
            callbackMaps.put(context, map);
        }
        map.put(callbackId, callback);
    }

    public static void unregisterJSCallback(long context) {
        Map<Integer, ICallback> map = callbackMaps.remove(context);
        if (map != null) {
            map.clear();
        }
    }

    public static void unregisterJSCallback(long context, ICallback callback) {
        Map<Integer, ICallback> map = callbackMaps.get(context);
        if (map != null) {
            int callbackId = callback.hashCode();
            map.remove(callbackId);
        }
    }

    public static void registerJSRecycler(long context, IRecycler recycler) {
        recyclerMap.put(context, recycler);
    }

    public static void unregisterJSRecycler(long context) {
        recyclerMap.remove(context);
    }

    public static native long createJSContext();
    public static native void destroyJSContext(long jsContext);
    public static native Object evaluateJavaScript(long jsContext, String script, String scriptId);
    public static native byte[] compileJavaScript(long jsContext, String script, String scriptId);
    public static native Object evaluateBytecode(long jsContext, byte[] bytecode);

    /**
     * 以 ES 模块语义求值入口源码，返回入口模块的命名空间对象（{@code default} 即入口表）。
     * <p>
     * 与 {@link #evaluateJavaScript(long, String, String)} 不同，静态 import/export、动态 import()
     * 与 import.meta.url 由 QuickJS 原生处理，宿主只需先用 {@link #setModuleSource} 预置模块，
     * 或通过 {@link #setModuleResolver} 提供按名取源码的回调。现有脚本模式接口不变。
     *
     * @param scriptId 入口模块名，同时作为 import.meta.url 与错误堆栈里的模块名
     */
    public static native Object evaluateModule(long jsContext, String script, String scriptId);

    /**
     * 预置一条“模块名 → 源码”。模块名必须已是规范化名；native 会复制源码，调用后可释放。
     * 宿主可一次性注入整张模块图，避免每次 import 都过 JNI。
     */
    public static native void setModuleSource(long jsContext, String moduleName, String source);

    /** 清空预置模块表；已求值的模块不受影响。 */
    public static native void clearModuleSources(long jsContext);

    /**
     * 设置模块名规范化与按名取源码的宿主回调。未设置时只查预置模块表。
     * 必须在 JS 线程调用，并在 {@link #evaluateModule} 之前设置。
     */
    public static native void setModuleResolver(long jsContext, ModuleResolver resolver);

    /**
     * 模块加载回调。两个方法都在 JS 线程同步调用，不能阻塞、不能回调进同一次求值。
     * 返回值只需在调用返回前有效；native 会立即复制或编译。
     */
    public interface ModuleResolver {
        /**
         * 规范化模块名。baseName 是引用方模块名，moduleName 是 import 原始说明符。
         * 返回 null 表示无法解析（本次加载失败）。
         */
        String normalize(String baseName, String moduleName);

        /** 按规范化模块名取 UTF-8 源码；返回 null 表示找不到。 */
        String load(String moduleName);
    }

    public static native void setProperty(long jsContext, long object, String key, Object value);
    public static native Object getProperty(long jsContext, long object, String key);
    public static native boolean delProperty(long jsContext, long object, String key);
    public static native void registerFunction(long jsContext, long object, String funcName, int funcId);
    public static native Object callFunction(long jsContext, long thisObj, long funcObj, Object... params);
    public static native boolean isJSContextValid(long jsContext);
    public static native boolean isJSValueValid(long jsContext, long jsValue);
    public static native boolean isJSValueEqual(long jsContext, long jsValueLeft, long jsValueRight);
    public static native void protect(long jsContext, long jsValue);
    public static native void unprotect(long jsContext, long jsValue);

    /**
     * 返回当前线程 runtime 的句柄，没有 runtime 时返回 0。
     * <p>
     * runtime 是线程私有的，必须在 JS 线程上调用。看门狗等其他线程应先在 JS 线程取句柄，
     * 再把句柄交给看门狗线程使用。runtime 在最后一个上下文销毁时释放，释放后句柄失效，
     * 宿主不得继续使用；失效句柄传给 {@link #requestInterrupt(long)} 等接口会被忽略。
     */
    public static native long runtimeHandle();

    /**
     * 请求中断该 runtime 上当前正在执行的那一次 JS 执行。可从任意线程调用；
     * 句柄为 0 或 runtime 已释放时什么都不做。
     */
    public static native void requestInterrupt(long handle);

    /**
     * 清除尚未被消费的中断请求。可从任意线程调用；句柄为 0 或 runtime 已释放时什么都不做。
     * 宿主应在每次执行开始前调用，避免两次执行之间遗留的请求打断这一次无关的执行。
     */
    public static native void clearInterrupt(long handle);

    /**
     * 设置当前线程 runtime 的内存上限（字节）。负数表示不限制。必须在 JS 线程调用。
     * 一个进程内所有上下文共用一个 runtime，额度按进程统计。
     */
    public static native void setMemoryLimit(long bytes);

    /**
     * 查询并清除“自上次查询以来是否触发过内存上限”的标志。必须在 JS 线程调用。
     * out of memory 可能被作者 try/catch 接住，宿主应以此标志判断是否真的触发过上限。
     */
    public static native boolean queryAndClearMemoryLimitExceeded();

    /**
     * 立即跑一次 QuickJS 的完整 GC（JS_RunGC）。必须在 JS 线程调用；句柄为 0 或 runtime
     * 已释放时什么都不做。
     * <p>
     * 用途：Hummer 移除的视图树要等 JS 包装对象回收后才从 ObjectPool 释放。JS 堆很小、
     * 原生视图很多时 QuickJS 不会很快触发 GC，进程 RSS 会先到看门狗上限。宿主在 RSS
     * 越过软水位、或准备按超限杀进程之前主动调用。Hummer 的 onDestroy 会逐层 post
     * 解保护，通常要隔一会儿再调用一次（多轮）才能收完整棵旧树。
     */
    public static native void collectGarbage(long handle);

    /**
     * 当前线程 runtime 的 QuickJS 堆分项（JS_ComputeMemoryUsage），必须在 JS 线程调用；
     * 没有 runtime 时返回 null。下标顺序同引擎头文件的 NAPI_MEMORY_*：
     * 0 malloc_size, 1 malloc_limit, 2 malloc_count, 3 atom_count, 4 atom_size,
     * 5 str_count, 6 str_size, 7 obj_count, 8 obj_size, 9 prop_count, 10 prop_size,
     * 11 shape_count, 12 shape_size, 13 js_func_count, 14 js_func_size, 15 c_func_count,
     * 16 array_count, 17 fast_array_count, 18 fast_array_elements,
     * 19 binary_object_count, 20 binary_object_size。
     * <p>
     * 会遍历整个堆，堆大时要几十毫秒，只用于调试（T60 r39）。
     */
    public static native long[] memoryUsage();
}
