package com.didi.hummer.core.engine.jsc.jni;

import com.didi.hummer.core.engine.jsc.JSCContext;
import com.didi.hummer.core.engine.jsc.JSCUtils;
import com.didi.hummer.core.util.DebugUtil;
import com.didi.hummer.core.util.ExceptionUtil;
import com.didi.hummer.core.util.HMLog;
import com.didi.hummer.core.util.InvokeLog;

public class HummerBridge {

    private long jsContext;
    private InvokeCallback mCallback;

    public HummerBridge(long jsContext, InvokeCallback callback) {
        this.jsContext = jsContext;
        this.mCallback = callback;
        initHummerBridge(jsContext);
        HMLog.d("HummerNative", "HummerBridge.init");
    }

    public void onDestroy() {
        HMLog.d("HummerNative", "HummerBridge.onDestroy");
        releaseHummerBridge(jsContext);
        mCallback = null;
    }

    private long invoke(String className, long objectID, String methodName, long... params) {
        if (DebugUtil.isDebuggable()) {
            HMLog.d("HummerNative", InvokeLog.javaInvoked(objectID, className, methodName, params.length));
        }

        if (mCallback == null) {
            return JSCUtils.POINTER_NULL;
        }

        long result = JSCUtils.POINTER_NULL;
        Object[] parameters = null;

        try {
            // 把long型的JS对象指针参数转换为Object或JSValue对象参数
            parameters = JSCUtils.jsValuesToObjects(jsContext, params);

            // 执行具体的invoke方法，并得到Object类型的返回值
            Object ret = mCallback.onInvoke(className, objectID, methodName, parameters);

            // 把Object类型的返回值转换成long型的JS对象指针
            result = JSCUtils.objectToJsValue(jsContext, ret);
        } catch (Exception e) {
            String jsStack = ExceptionUtil.getJSErrorStack(JSCContext.wrapper(jsContext));
            ExceptionUtil.addStackTrace(e, new StackTraceElement("<<JS_Stack>>", "", "\n" + jsStack, -1));
            // 堆栈的“文件名”也不放参数值；异常栈会被 debug 包 console.error 打到 logcat。
            int paramCount = parameters == null ? 0 : parameters.length;
            ExceptionUtil.addStackTrace(e, new StackTraceElement(String.format("<<Bridge>> (%d) %s", objectID, className), methodName, "params:" + paramCount, -1));
            HummerException.nativeException(jsContext, e);
        }

        return result;
    }

    private native void initHummerBridge(long jsContext);

    private native void releaseHummerBridge(long jsContext);

    public interface InvokeCallback {

        Object onInvoke(String className, long objectID, String methodName, Object... params);
    }
}