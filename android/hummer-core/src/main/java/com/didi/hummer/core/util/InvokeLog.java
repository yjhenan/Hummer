package com.didi.hummer.core.util;

/**
 * 原生调用的调试日志格式。
 *
 * 只输出类名、方法名、objectID 与参数个数，不输出参数值：debug 包也会把原生调用打成
 * logcat，而参数里可能带 Input 的文本、请求地址或作品的鉴权 token。
 */
public final class InvokeLog {

    private InvokeLog() {
    }

    /**
     * JS 调用原生方法（JSC 与 NAPI 两条链路共用）。
     */
    public static String javaInvoked(long objectID, String className, String methodName, int paramCount) {
        return String.format("[Java invoked][objectID=%d][className=%s][method=%s][params=%d]",
                objectID, className, methodName, paramCount);
    }

    /**
     * 原生调用 JS 函数（NAPIValue.callFunction）。
     */
    public static String callFunction(String funcName, int paramCount) {
        return "NAPIValue.callFunction, " + funcName + ": params=" + paramCount;
    }

    /**
     * JS 回调进入原生（HummerContext.onJsFunctionCall）。
     */
    public static String jsFunctionCall(String funcName, int paramCount) {
        return String.format("onJsFunctionCall: <%s> params=%d", funcName, paramCount);
    }

    /**
     * 埋点事件（EventTracer），只记事件名与参数个数。
     */
    public static String event(String eventName, int paramCount) {
        return "event: " + eventName + ", params=" + paramCount;
    }
}
